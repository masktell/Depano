using System.ComponentModel;
using Depano.Conduite;

namespace Depano.Interface;

/// <summary>Ce que voit le parent, d'après l'état de l'aide. Ne dépend pas des fenêtres.</summary>
public sealed class Modele(TimeProvider horloge) : INotifyPropertyChanged
{
    private EtatInterface? _etat;
    private bool _vpn;
    private ModeleMotDePasse? _motDePasse;
    private MiseAJour? _miseAJour;
    private long _recuA;
    private long _demandeA;

    /// <summary>Le temps de lire l'avertissement, en secondes.</summary>
    private const int Lecture = 5;

    public event PropertyChangedEventHandler? PropertyChanged;

    /// <summary>Ce que le parent demande.</summary>
    public event Action<DemandeInterface>? Demande;

    public bool VoirCode => _motDePasse is null && _etat?.Etape == Etape.Code;
    public bool VoirDemande => _motDePasse is null && _etat?.Etape == Etape.Demande;
    public bool VoirMessage => _motDePasse is null && !VoirCode && !VoirDemande;
    public bool VoirEtapes => VoirCode || VoirDemande;
    public bool EnSeance => _etat?.Etape is Etape.EnCours or Etape.Reconnexion;

    public string Code => _etat?.Code is { Length: 6 } c ? $"{c[..3]} {c[3..]}" : "";

    /// <summary>Pour qu'un lecteur d'écran dise les chiffres un à un.</summary>
    public string CodeEpele => string.Join(' ', (_etat?.Code ?? "").AsEnumerable());

    public string Decompte
    {
        get
        {
            var reste = Math.Max(0, (_etat?.Reste ?? 0) - (int)horloge.GetElapsedTime(_recuA).TotalSeconds);
            return reste >= 60 ? $"Encore valable {reste / 60} min {reste % 60:00}" : $"Encore valable {reste} s";
        }
    }

    private int ResteLecture => Math.Max(0, Lecture - (int)horloge.GetElapsedTime(_demandeA).TotalSeconds);
    public bool PeutAccepter => ResteLecture == 0;
    public string BoutonAccepter => ResteLecture is > 0 and var reste ? $"Oui, accepter ({reste})" : "Oui, accepter";

    public string Bandeau => _etat?.Etape == Etape.Reconnexion ? "Reconnexion…" : "Aide en cours";

    /// <summary>Bouton placé sous le message. Null s'il n'y a rien à faire.</summary>
    public string? Bouton => _etat switch
    {
        null or { Etape: Etape.Preparation } => null,
        { Etape: Etape.EnCours or Etape.Reconnexion } => "Arrêter",
        { Motif: MotifArret.PasDeConnexion or MotifArret.ServeurRefuse } => "Réessayer",
        _ => "Nouveau code",
    };

    public string Texte => _etat switch
    {
        null or { Etape: Etape.Preparation } => "Un instant…",
        { Etape: Etape.EnCours or Etape.Reconnexion } => "Votre aidant voit cet ordinateur et peut s'en servir.",
        { Etape: Etape.Fin } e => e.Motif switch
        {
            MotifArret.PasDeConnexion => "Pas de connexion Internet. Vérifiez que la box est allumée, puis appuyez sur Réessayer.",
            MotifArret.CodeExpire => "Ce code n'est plus valable. Appuyez sur Nouveau code, puis dictez-le au téléphone.",
            MotifArret.TropDErreurs => "Trois essais erronés : ce code est annulé. Appuyez sur Nouveau code, puis dictez-le lentement.",
            MotifArret.AidantParti => "Votre aidant s'est déconnecté. Appuyez sur Nouveau code pour recommencer.",
            MotifArret.ServeurRefuse => "L'adresse du serveur de l'aidant n'est pas la bonne. Demandez-lui de la vérifier dans Réglages de l'aidant.",
            MotifArret.ArreteeSurLePc => "Vous avez arrêté l'aide. Pour la reprendre, appuyez sur Nouveau code.",
            MotifArret.ArreteeParLAidant => "Votre aidant a terminé. Pour une nouvelle aide, appuyez sur Nouveau code.",
            MotifArret.ConnexionPerdue => "La connexion avec votre aidant est perdue. Appuyez sur Nouveau code pour recommencer.",
            MotifArret.ConnexionImpossible => "Cet ordinateur et le téléphone n'arrivent pas à se relier. Appuyez sur Nouveau code pour réessayer.",
            MotifArret.SessionChangee => "L'aide s'est arrêtée parce que l'utilisateur de l'ordinateur a changé. Appuyez sur Nouveau code pour recommencer.",
            _ => "L'aide s'est arrêtée à cause d'un problème. Appuyez sur Nouveau code pour recommencer.",
        },
        _ => "Pour vous faire aider, appuyez sur Nouveau code, puis dictez-le au téléphone.",
    };

    /// <summary>Écran des réglages de l'aidant, à la place des autres. Null s'il n'est pas ouvert.</summary>
    public ModeleMotDePasse? MotDePasse
    {
        get => _motDePasse;
        set
        {
            _motDePasse = value;
            if (value is not null)
            {
                value.Termine += () =>
                {
                    MotDePasse = null;
                    DemanderCode();
                };
                // Un code affiché vaut pour les anciens réglages.
                Arreter();
            }
            ToutChange();
        }
    }

    public bool PeutChangerMotDePasse => _motDePasse is null && _etat is { Etape: Etape.Code or Etape.Accueil or Etape.Fin };

    /// <summary>Version plus récente à proposer. Null s'il n'y en a pas.</summary>
    public MiseAJour? MiseAJour
    {
        get => _miseAJour;
        set
        {
            _miseAJour = value;
            Change(nameof(MiseAJour));
            Change(nameof(VoirMiseAJour));
        }
    }

    /// <summary>Jamais pendant une demande ou une séance.</summary>
    public bool VoirMiseAJour => _miseAJour is not null && PeutChangerMotDePasse;

    /// <summary>Internet passe par un VPN.</summary>
    public bool Vpn
    {
        get => _vpn;
        set
        {
            if (_vpn == value) return;
            _vpn = value;
            Change(nameof(Avertissement));
        }
    }

    /// <summary>Un VPN empêche parfois la liaison. Null s'il n'y a rien à dire.</summary>
    public string? Avertissement => _vpn && _etat is { Etape: Etape.Code or Etape.Reconnexion }
        or { Motif: MotifArret.ConnexionImpossible or MotifArret.ConnexionPerdue }
        ? "Un VPN est actif sur ce PC. Coupez-le si la connexion ne se fait pas." : null;

    public void Recevoir(EtatInterface etat)
    {
        if (etat.Etape == Etape.Demande && (_etat?.Etape != Etape.Demande || _etat.Demande != etat.Demande)) _demandeA = horloge.GetTimestamp();
        (_etat, _recuA) = (etat, horloge.GetTimestamp());
        ToutChange();
    }

    /// <summary>À appeler chaque seconde.</summary>
    public void Battre()
    {
        if (VoirCode) Change(nameof(Decompte));
        if (!VoirDemande) return;
        Change(nameof(PeutAccepter));
        Change(nameof(BoutonAccepter));
    }

    public void DemanderCode() => Demande?.Invoke(new DemanderCode());

    public void Accepter()
    {
        if (PeutAccepter && _etat is { Etape: Etape.Demande, Demande: { } numero }) Demande?.Invoke(new Accepter(numero));
    }

    public void Refuser()
    {
        if (_etat is { Etape: Etape.Demande, Demande: { } numero }) Demande?.Invoke(new Refuser(numero));
    }

    public void Arreter() => Demande?.Invoke(new Arreter());

    private void ToutChange()
    {
        foreach (var nom in new[]
        {
            nameof(Code), nameof(CodeEpele), nameof(Decompte), nameof(Texte), nameof(Bouton), nameof(Bandeau),
            nameof(VoirCode), nameof(VoirDemande), nameof(VoirMessage), nameof(EnSeance), nameof(Avertissement), nameof(MotDePasse),
            nameof(PeutChangerMotDePasse), nameof(VoirMiseAJour),
            nameof(VoirEtapes), nameof(PeutAccepter), nameof(BoutonAccepter),
        }) Change(nom);
    }

    private void Change(string nom) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nom));
}
