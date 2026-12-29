# Dépano C pour Android

## But

Aider un proche sur son téléphone Android comme sur son PC : l'aidant voit l'écran et le touche depuis Dépano S. L'application du proche fait la même chose que l'exe pour Windows, avec les mêmes étapes et les mêmes mots.

## Déroulement

1. À la première ouverture, l'aidant donne l'adresse de son serveur et choisit un mot de passe. Une alerte met en garde contre les arnaques, et une case confirme que l'aidant a été reconnu.
2. Le proche appelle l'aidant, puis appuie sur **Mon aidant est au téléphone**. Si l'accès à l'écran est coupé, le réglage à faire s'affiche d'abord. Il dicte ensuite le code. Le code dure 5 minutes et trois essais erronés l'annulent.
3. L'aidant est vérifié, puis le proche voit la question « Est-ce bien votre aidant au téléphone ? » et l'alerte. **Non, refuser** est au premier plan ; **Oui, accepter** reste bloqué 5 secondes, le temps de lire. Sans réponse au bout de 3 minutes, la demande est annulée.
4. S'il accepte, Android demande à son tour de confirmer le partage de l'écran.
5. Pendant l'aide, un bandeau **Aide en cours — Arrêter** reste au-dessus de toutes les applications. Une notification ramène aussi à Dépano C.

## Autorisations

| Autorisation | Quand | Sans elle |
|---|---|---|
| Partage de l'écran | À chaque séance | Pas de séance |
| Accessibilité, pour toucher et écrire | Avant chaque aide | L'aidant voit, mais ne touche pas ; il en est prévenu |

Une application installée hors du Play Store n'a pas accès à l'accessibilité tant que ses « paramètres restreints » ne sont pas autorisés dans sa fiche. Dépano C n'explique pas les gestes : chaque bouton porte le nom du réglage et ouvre la bonne page des Paramètres. Les paramètres restreints n'y figurent qu'à partir d'Android 13. Dès que l'autorisation est donnée, Dépano C revient d'elle-même au premier plan. L'écran reste allumé pendant que le proche est dans les Paramètres, 3 minutes au plus.

Sur un Samsung avant Android 17, la fiche ouverte directement n'a pas les trois petits points du menu « Autoriser les paramètres restreints » : Dépano C ouvre la liste des applications, d'où la fiche les affiche (vérifié sous Android 14). Le menu n'apparaît aussi qu'après un premier appui sur la ligne grisée.

Dépano C retire elle-même l'accès à l'écran à la fin de chaque aide, ou après 15 minutes sans aide. Si la connexion est perdue, ce délai laisse le temps de reprendre.

Après la première aide qui suit une installation, **Réactivation des protections** mène à Play Protect, au Bloqueur automatique sur Samsung depuis Android 14, et à la liste des applications inconnues.

Les trois étapes, Appeler, Dicter et Accepter, restent affichées en haut. Si l'accès n'a pas été donné, Dépano C demande si la ligne « Dépano C » était grise : si oui, elle propose l'activation des paramètres restreints.

Dans Dépano S, l'image du téléphone aidé occupe tout l'écran, sans bouton en dessous : son clavier et l'arrêt de l'aide se touchent dans l'image. S'il se commande par gestes, Récents, Accueil et Retour sont posés en bas.

Quand une version plus récente est publiée, un bandeau orange l'annonce en haut de l'écran, hors d'une aide. Il ouvre une page pour télécharger. Un second bouton, **L'installation a été refusée**, mène à Play Protect et, sur Samsung depuis Android 14, au Bloqueur automatique, puis au nouveau téléchargement. Sous Android 14, une mise à jour remet le blocage des paramètres restreints ; sous Android 17, elle garde l'autorisation. À la première ouverture de la nouvelle version, Dépano C propose de remettre ces protections.

Pendant l'aide, le bandeau « Aide en cours » reste au-dessus des autres applications. Il se déplace au doigt, même en partant du bouton **Arrêter**, sans sortir de l'écran.

Le service d'accessibilité n'agit que sur les actions reçues pendant une séance acceptée. Il ne lit le contenu que du champ où l'aidant écrit.

## Protocole

Le code, la vérification mutuelle, le chiffrement et la reprise après une coupure sont ceux de Dépano C pour Windows, sans changement du serveur : l'appareil aidé y tient le rôle `pc`.

S'y ajoutent :

- `telephone`, message chiffré envoyé dès que l'aidant est vérifié. Dépano S fait alors passer la salle au smartphone tenu en main ; sans ce message, l'appareil est un PC et la salle revient à l'ordinateur.
- `toucher`, sur le canal direct : dit si l'accessibilité est active, et si le téléphone se commande par gestes. Dans ce cas seulement, Dépano S affiche Récents, Accueil et Retour.
- `systeme`, de l'aidant : `retour`, `accueil` ou `recents`.

Les actions de souris sont conservées. `bouton` enfoncé, `deplacer`, puis `bouton` relâché décrivent le doigt, et leur horodatage en donne le rythme : un appui bref touche, un appui tenu reste tenu. Le geste est joué sur le téléphone aidé quand l'aidant lève le doigt.

## Image

L'écran est copié à 1920 points au plus dans sa longueur, puis encodé en H.264 par le circuit du téléphone. La résolution est conservée avant la fluidité. Un écran immobile est répété chaque seconde, pour qu'une connexion rétablie retrouve une image. La taille suit la rotation du téléphone.

## Découpage

| Module | Contenu |
|---|---|
| `verification` | Attente de l'aidant, séance et reprise, traduction des actions en gestes. Sans Android, donc testé sur PC |
| `commun` | Couleurs, logo et champ de mot de passe des deux applications |
| `proche` | Écrans, partage de l'écran, connexion directe, accessibilité |
| `application` | Dépano S |

## Limites

- Les écrans protégés, comme ceux des banques, restent noirs.
- Verrouiller le téléphone arrête l'aide : Android coupe alors le partage.
- Dépano C s'installe à partir d'Android 10.
