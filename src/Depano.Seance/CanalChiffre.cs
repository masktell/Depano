using System.Buffers.Binary;
using System.Security.Cryptography;

namespace Depano.Seance;

/// <summary>
/// Messages chiffrés entre les deux appareils, reçus dans l'ordre d'envoi. Un message refusé
/// ferme le canal.
/// </summary>
public sealed class CanalChiffre : IDisposable
{
    private const int TailleCle = 32;
    private const int TailleEtiquette = 16;
    private static readonly byte[] Contexte = "depano-v1"u8.ToArray();

    private readonly Lock _verrou = new();
    private readonly AesGcm _envoi;
    private readonly AesGcm _reception;
    private ulong _envoyes;
    private ulong _recus;
    private bool _ferme;

    public CanalChiffre(byte[] cleCommune, bool cotePc)
    {
        var duPc = Cle(cleCommune, "depano-v1 pc>aidant"u8);
        var delAidant = Cle(cleCommune, "depano-v1 aidant>pc"u8);
        (_envoi, _reception) = cotePc ? (duPc, delAidant) : (delAidant, duPc);
    }

    /// <summary>Canal neuf après une coupure. Chaque appareil fournit un aléa : la clé n'a jamais servi.</summary>
    public static CanalChiffre Renouveler(byte[] cleCommune, byte[] aleaPc, byte[] aleaAidant, bool cotePc)
    {
        var cle = HKDF.DeriveKey(HashAlgorithmName.SHA256, cleCommune, TailleCle, [.. aleaPc, .. aleaAidant],
            "depano-v1 reprise"u8.ToArray());
        return new CanalChiffre(cle, cotePc);
    }

    public string Chiffrer(byte[] clair)
    {
        lock (_verrou)
        {
            if (_ferme) throw new VerificationException("Canal fermé");
            var message = new byte[clair.Length + TailleEtiquette];
            _envoi.Encrypt(Nonce(_envoyes++), clair, message.AsSpan(0, clair.Length),
                message.AsSpan(clair.Length), Contexte);
            return Convert.ToBase64String(message);
        }
    }

    public byte[] Dechiffrer(string base64)
    {
        lock (_verrou)
        {
            if (_ferme) throw new VerificationException("Canal fermé");
            try
            {
                var message = Convert.FromBase64String(base64).AsSpan();
                var clair = new byte[message.Length - TailleEtiquette];
                _reception.Decrypt(Nonce(_recus), message[..clair.Length], message[clair.Length..], clair, Contexte);
                _recus++;
                return clair;
            }
            catch (Exception e) when (e is FormatException or OverflowException or CryptographicException)
            {
                _ferme = true;
                throw new VerificationException("Message refusé", e);
            }
        }
    }

    public void Dispose()
    {
        lock (_verrou)
        {
            _ferme = true;
            _envoi.Dispose();
            _reception.Dispose();
        }
    }

    private static AesGcm Cle(byte[] cleCommune, ReadOnlySpan<byte> usage)
    {
        var cle = new byte[TailleCle];
        HKDF.DeriveKey(HashAlgorithmName.SHA256, cleCommune, cle, salt: [], info: usage);
        return new AesGcm(cle, TailleEtiquette);
    }

    private static byte[] Nonce(ulong numero)
    {
        var nonce = new byte[12];
        BinaryPrimitives.WriteUInt64BigEndian(nonce.AsSpan(4), numero);
        return nonce;
    }
}
