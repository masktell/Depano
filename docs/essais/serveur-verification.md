# Serveur, code et vérification mutuelle : bilan

Essais réalisés le 26 décembre 2026 à travers le serveur en ligne, avec les deux programmes en ligne de commande lancés sur le même PC.

**L'étape est concluante :** les deux appareils se trouvent avec le code, se vérifient mutuellement et échangent des messages chiffrés.

## Résultats

| Essai | Résultat | Faits observés |
|---|---|---|
| Bon code, bon mot de passe | Réussi | Vérification réussie des deux côtés, phrases accentuées intactes |
| Téléphone arrivé 45 secondes après le code | Réussi | Vérification réussie des deux côtés |
| Trois mauvais mots de passe | Réussi | Code annulé après la troisième erreur |
| Code déjà utilisé | Réussi | Refusé |
| Code vieux de 5 minutes | Réussi | « Code expiré » sur le PC, code refusé au téléphone |
| Mauvaise clé d'installation | Réussi | Aucun code attribué |
| PC et téléphone sur deux réseaux différents | À venir | Avec l'application Android |
| Passage par le serveur sans liaison directe | Réussi | PC sous VPN en Wi-Fi, téléphone en 4G : séance établie en 7 secondes, image régulière pendant 4 minutes ; VPN activé en pleine séance : reprise seule en une dizaine de secondes |

Le test qui calcule une clé Argon2id sur le PC dure [1 s]. La durée sur un téléphone est à mesurer avec l'application Android.

## Défauts corrigés

- Un message contenant un texte Unicode invalide ou un champ répété arrêtait l'attente du PC. Il compte maintenant comme un essai erroné.
- Une perte de réseau sur le PC était signalée comme une annulation. Elle est maintenant signalée comme un serveur injoignable.
- Après une coupure brutale, le téléphone ne pouvait pas revenir avec le même code. Il envoie maintenant un signe de vie toutes les 10 secondes, et sa place est libérée après 30 secondes de silence.
- Un code expiré pendant la ressaisie du mot de passe était signalé comme une panne de réseau. Le téléphone demande maintenant un nouveau code.

## Points à surveiller

- Une clé d'installation remplacée met quelques secondes à être prise en compte partout : un PC peut être refusé juste après le changement.
- Un code a été refusé une fois comme inconnu pendant une saisie manuelle. Le cas n'a pas été reproduit et sa cause n'est pas établie.

## À traiter à l'étape 3

- Contrôler la taille des messages après leur réécriture par le serveur, et avant leur chiffrement par les appareils.
- Permettre à l'application Android de fermer la liaison quand l'aidant quitte l'écran de saisie.
- Signaler simplement la fin de la liaison quand le serveur la ferme après 12 heures.
- Limiter les demandes par réseau IPv6 (/64) et non par adresse complète.
- Libérer explicitement les clés de chiffrement en fin de séance.
