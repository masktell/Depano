# Dépano C pour Android

## But

Aider un proche sur son téléphone Android comme sur son PC : l'aidant voit l'écran et le touche depuis Dépano S. L'application du proche fait la même chose que l'exe pour Windows, avec les mêmes étapes et les mêmes mots.

## Déroulement

1. À la première ouverture, l'aidant donne l'adresse de son serveur et choisit un mot de passe. Une alerte met en garde contre les arnaques, et une case confirme que l'aidant a été reconnu.
2. Le proche appelle l'aidant, puis appuie sur **Mon aidant est au téléphone**. Si l'accès à l'écran est coupé, le guide s'ouvre d'abord. Il dicte ensuite le code. Le code dure 5 minutes et trois essais erronés l'annulent.
3. L'aidant est vérifié, puis le proche voit la question « Est-ce bien votre aidant au téléphone ? » et l'alerte. **Non, refuser** est au premier plan ; **Oui, accepter** reste bloqué 5 secondes, le temps de lire. Sans réponse au bout de 3 minutes, la demande est annulée.
4. S'il accepte, Android demande à son tour de confirmer le partage de l'écran.
5. Pendant l'aide, un bandeau **Aide en cours — Arrêter** reste au-dessus de toutes les applications. Une notification ramène aussi à Dépano C.

## Autorisations

| Autorisation | Quand | Sans elle |
|---|---|---|
| Partage de l'écran | À chaque séance | Pas de séance |
| Accessibilité, pour toucher et écrire | Avant chaque aide | L'aidant voit, mais ne touche pas ; il en est prévenu |

Une application installée hors du Play Store n'a pas accès à l'accessibilité tant que ses « paramètres restreints » ne sont pas autorisés dans sa fiche. Un guide montre chaque geste, avec le dessin de ce qu'il faut toucher, et ouvre la page des Paramètres la plus proche. Ses mots sont lus dans le téléphone lui-même ; à défaut, ce sont ceux d'Android pour cette version, ou de Samsung. Les paramètres restreints n'y figurent qu'à partir d'Android 13. Dès que l'autorisation est donnée, Dépano C revient d'elle-même au premier plan.

Dépano C retire elle-même l'accès à l'écran à la fin de chaque aide, ou après 15 minutes sans aide. Si la connexion est perdue, ce délai laisse le temps de reprendre.

Après la première aide qui suit une installation, **Remettre ces protections** guide pour interdire de nouveau les applications inconnues et, sur Samsung depuis Android 14, réactiver le Bloqueur automatique.

Les trois étapes, Appeler, Dicter et Accepter, restent affichées en haut. Le guide lit ses gestes à voix haute si le proche le demande, et continue plus lentement pendant qu'il est dans les Paramètres. Si l'accès n'a pas été donné, il montre une capture de la ligne « Dépano C » grisée par Android : quand le proche la reconnaît, il explique comment la débloquer.

Dans Dépano S, l'image du téléphone aidé occupe tout l'écran, sans bouton en dessous : son clavier et l'arrêt de l'aide se touchent dans l'image. S'il se commande par gestes, Récents, Accueil et Retour sont posés en bas.

Quand une version plus récente est publiée, un bandeau orange l'annonce en haut de l'écran, hors d'une aide. Il ouvre un guide : couper le Bloqueur automatique sur Samsung depuis Android 14, télécharger, autoriser l'installation, mettre à jour. À la première ouverture de la nouvelle version, Dépano C propose de remettre ces protections.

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
- Dépano C s'installe à partir d'Android 10. Les mots du guide sont prévus à partir d'Android 12.
