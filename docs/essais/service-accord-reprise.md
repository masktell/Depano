# Service, accord du parent et reprise : bilan

Essais commencés le 27 décembre 2026, avec un téléphone Android et le serveur en ligne. Bilan provisoire : la séance complète avec Dépano installé reste à essayer.

## Installation sur un PC

| Contrôle | Résultat | Faits observés |
|---|---|---|
| Installation avec `installer.ps1` | Réussi | Service démarré, démarrage automatique, raccourci sur le bureau |
| Ports ouverts par le service au repos | Réussi | Aucun, ni TCP ni UDP |
| Réglages lus depuis un compte ordinaire | Refusé | Accès réservé au système et aux administrateurs |
| Règle de pare-feu, Ctrl+Alt+Suppr par les services | Réussi | En place |

## Reprise après une coupure

Avec le programme d'essai `SeancePc` et le téléphone.

| Essai | Résultat | Faits observés |
|---|---|---|
| Wi-Fi coupé, réseau mobile actif | Réussi | Image revenue en 3,6 s |
| Aucun réseau pendant 30 s | Réussi | Image revenue 3,1 s après le retour du réseau |
| Wi-Fi activé pendant une séance en réseau mobile | Réussi | Aucune interruption |
| Dépano en arrière-plan pendant 20 s | Réussi | Coupure de 6 s, image revenue environ 1 s après le retour à l'écran |
| Dépano en arrière-plan plus d'une minute | Réussi | Android coupe son réseau ; coupure de 41 s, image revenue au retour de Dépano à l'écran |

## Séance de 30 minutes

Tenue 31 minutes en Wi-Fi avec `SeancePc`, jusqu'à l'arrêt demandé sur le PC : 20 images par seconde, pleine résolution, 55 Mo reçus par le téléphone, avec un écran le plus souvent immobile. Seule coupure : le passage de Dépano en arrière-plan. Batterie non mesurée, le téléphone étant en charge.

## Vérification du mot de passe

Réussie en 3,5 s sur le téléphone, pour une limite de 5 s.

## Menu « Plus » et légende des gestes

Les 17 tests d'interface réussissent sur le téléphone Android : changement d'écran, Ctrl+Alt+Suppr, redémarrage après confirmation, légende sans effet sur le PC.

## Reste à essayer

- Séance complète avec Dépano installé : code, accord, refus, demande sans réponse pendant 60 secondes.
- Demande administrateur, écran verrouillé et Ctrl+Alt+Suppr pendant la séance.
- Aucun réseau pendant 90 secondes.
- Arrêt depuis le PC, depuis le téléphone, et en fermant la fenêtre du parent.
- Redémarrage depuis le téléphone, puis réouverture de Dépano.
- Deux écrans, et échelle de Windows à 150 %.
- Batterie consommée par une séance de 30 minutes, téléphone débranché.
- Désinstallation avec `desinstaller.ps1`.
