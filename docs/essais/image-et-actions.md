# Image de l'écran et actions : bilan

Essais réalisés le 26 décembre 2026 avec l'application Android sur un téléphone Android, à travers le serveur en ligne.

**L'étape est concluante :** l'écran du PC s'affiche sur le téléphone et toutes les actions essayées fonctionnent. La liaison directe s'établit en Wi-Fi et en réseau mobile.

## Avec un vrai écran de PC

| Essai | Résultat | Faits observés |
|---|---|---|
| Séance de 1 min 19 s | Réussi | Liaison directe par l'adresse mobile du téléphone, établie en moins d'une seconde ; pleine résolution ; usage fluide |
| Zoom, clic, double-clic, clic droit | Réussi | |
| Ouvrir et fermer des fenêtres | Réussi | |
| Défilement à deux doigts, glisser un fichier | Réussi | |
| Écrire « Été à 10 €, ça va ? » | Réussi | |
| STOP sur le téléphone | Réussi | Fin signalée sur le PC |

## Avec un écran d'essai

Le PC envoie une grille et note les actions reçues, sans les exécuter.

| Essai | Résultat | Faits observés |
|---|---|---|
| Connexion en Wi-Fi | Réussi | Liaison directe |
| Connexion en réseau mobile, Wi-Fi coupé | Réussi | Liaison directe |
| Clic, double-clic, clic droit, glisser | Réussi | Au bon endroit, à un pixel près |
| Clavier : lettres, chiffre, effacer, Entrée | Réussi | Sans accents |
| Rotation, changement de taille de l'écran | Réussi | L'image suit |
| Refus et arrêt depuis le PC | Réussi | Message clair sur le téléphone |
| Application en arrière-plan | Séance terminée après 13 s | Touches relâchées |
| PC figé 7,5 s puis 11 s | Réussi | La séance reprend, aucun clic rejoué |

## Reste à essayer

- Échelle de Windows à 150 %.
- Batterie consommée par une séance de 30 minutes.

## Défauts corrigés

- Les actions faites pendant une coupure étaient rejouées d'un coup au retour du réseau. Celles qui arrivent avec plus de 2 secondes de retard sont maintenant ignorées.
- Une séance pouvait s'arrêter alors que le réseau revenait. Le PC attend maintenant assez longtemps pour constater ce retour.
- Quelques paquets perdus sur un écran immobile réduisaient durablement la netteté. Les pertes sont maintenant mesurées sur assez de paquets, et une image fixe repasse en pleine résolution.
- Un geste interrompu par Android devenait un clic.
- Le PC pouvait se mettre en veille pendant une séance.

## Points à surveiller

- Une première séance sur un vrai écran a échoué avec « Connexion perdue », 26 secondes après la vérification. Le cas n'a pas été reproduit en 10 séances et sa cause n'est pas établie. Le programme d'essai garde maintenant un journal.
- Le pare-feu Windows demande une autorisation au premier lancement. L'installateur devra la régler.
- Un test du serveur a échoué une fois sans être reproduit. La mise en ligne exige maintenant des tests réussis.
