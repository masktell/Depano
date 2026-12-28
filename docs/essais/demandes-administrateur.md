# Essai des demandes administrateur : bilan

Essai réalisé le 26 décembre 2026 depuis le navigateur d'un téléphone, sur le même réseau Wi-Fi que le PC.

**L'essai est concluant :** les demandes administrateur et l'écran verrouillé sont visibles et utilisables depuis le téléphone.

## Conditions

- Windows 11 Professionnel 26H2, build 26300.10248
- Un écran, image de 1920 × 1200
- Bloc-notes 11.2609.11.0

## Résultats

| Essai | Résultat | Faits observés |
|---|---|---|
| Demande administrateur, bouton Oui | Réussi | Demande visible et acceptée depuis le téléphone |
| Demande administrateur, bouton Non | Réussi | Demande visible et refusée depuis le téléphone |
| Agir dans un programme lancé en administrateur | Réussi | Clics et texte pris en compte |
| Windows+L, puis retour | Réussi | Écran verrouillé visible, champ de saisie atteignable ; déverrouillage fait sur le PC |
| Ctrl+Alt+Suppr | Réussi | Écran de sécurité affiché, puis fermé par Échap |
| Texte « Été à 10 €, ça va ? » | Réussi après correction | Voir ci-dessous |
| Mise à l'échelle de Windows à 150 % | Réussi | Les clics tombent sous le doigt |
| Wi-Fi du téléphone coupé pendant un appui | Réussi | Ctrl relâché après la coupure |

## Méthode de capture

| Bureau | Méthode |
|---|---|
| `Default` (bureau normal) | DXGI |
| `Winlogon` (demande administrateur, écran verrouillé, Ctrl+Alt+Suppr) | DXGI |

Le repli sur GDI n'a pas servi pendant ces essais.

## Défauts corrigés

- **Texte altéré :** la phrase arrivait sous la forme « Été ??????????????? ». Le nombre de caractères était juste, mais les 15 derniers étaient remplacés par le dernier de la phrase. Envoyés un par un, les caractères arrivaient intacts. Une pause de 20 ms suit désormais chaque caractère ; la phrase arrive identique dans le Bloc-notes et dans la recherche du menu Démarrer.
- **Journal non copié :** quand la durée maximale était atteinte, `demarrer.ps1` pouvait tenter d'arrêter un service déjà en cours d'arrêt et échouer avant la copie. Il attend maintenant l'arrêt effectif.

## Points à surveiller

- L'image s'est figée une fois sur le téléphone après l'envoi d'un texte. Le service fonctionnait encore et le téléphone ne tentait plus de se reconnecter. Le journal ne contient aucune erreur et la cause n'est pas établie.
- `demarrer.ps1` n'a pas réagi à la touche Entrée dans Windows PowerShell ISE, ni une fois dans Windows PowerShell, où la cause n'est pas établie. L'arrêt par Entrée a fonctionné à l'essai suivant.

## Conséquences pour la suite

- Le service système, l'agent lancé dans la session affichée et le suivi du bureau actif sont conservés.
- L'écriture de texte garde une pause entre les caractères : un texte de 1 000 caractères demande au moins 20 secondes.
- L'écriture d'un texte devra s'interrompre dès l'arrêt de la séance. Dans l'essai, un texte long continue de s'écrire après la coupure, et le relâchement des touches attend sa fin.
- Après trois échecs de DXGI, la capture reste en GDI jusqu'au prochain changement de bureau. Il faudra retenter DXGI régulièrement pour ne pas rester sur la méthode lente.
- La reconnexion du téléphone est à vérifier avec l'application Android, notamment à l'ouverture du clavier et à la mise en veille.
- Restent à essayer : Windows 10, un PC à deux écrans et le repli sur GDI en conditions réelles.
