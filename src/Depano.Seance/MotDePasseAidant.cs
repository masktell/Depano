using System.Security.Cryptography;
using System.Text;
using Org.BouncyCastle.Crypto.Generators;
using Org.BouncyCastle.Crypto.Parameters;

namespace Depano.Seance;

/// <summary>Ce que le PC conserve du mot de passe d'aidant : un sel et une clé dérivée.</summary>
public sealed record MotDePasseAidant(byte[] Sel, byte[] Cle)
{
    public const int LongueurMinimum = 10;
    private const int TailleSel = 16;
    private const int TailleCle = 32;
    private const int MemoireKio = 64 * 1024;
    private const int Passes = 3;
    private const int Voies = 4;

    public static MotDePasseAidant Creer(string motDePasse)
    {
        if (motDePasse.Normalize(NormalizationForm.FormC).Length < LongueurMinimum)
            throw new ArgumentException($"{LongueurMinimum} caractères au minimum", nameof(motDePasse));
        var sel = RandomNumberGenerator.GetBytes(TailleSel);
        return new MotDePasseAidant(sel, Deriver(motDePasse, sel));
    }

    public static byte[] Deriver(string motDePasse, byte[] sel)
    {
        var argon2 = new Argon2BytesGenerator();
        argon2.Init(new Argon2Parameters.Builder(Argon2Parameters.Argon2id)
            .WithVersion(Argon2Parameters.Version13)
            .WithSalt(sel)
            .WithMemoryAsKB(MemoireKio)
            .WithIterations(Passes)
            .WithParallelism(Voies)
            .Build());
        var cle = new byte[TailleCle];
        argon2.GenerateBytes(Encoding.UTF8.GetBytes(motDePasse.Normalize(NormalizationForm.FormC)), cle);
        return cle;
    }

    /// <summary>Secret de la vérification mutuelle, propre à ce code.</summary>
    public string Secret(string code) =>
        Convert.ToHexStringLower(HMACSHA256.HashData(Cle, Encoding.UTF8.GetBytes($"depano-v1|{code}")));
}
