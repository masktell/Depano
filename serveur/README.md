# Serveur de Dépano

Met en relation le PC et le téléphone à l'aide d'un code à 6 chiffres. Il transmet leurs messages sans pouvoir lire ceux qui suivent la vérification, et ne reçoit jamais le mot de passe d'aidant.

Quand les deux appareils ne se joignent pas directement, à cause d'un VPN par exemple, il transporte aussi l'écran et les actions, chiffrés de bout en bout (`/secours/…`). Les paquets sont regroupés pour ménager l'offre gratuite : environ 8 heures par jour.

Il fonctionne sur l'offre gratuite de Cloudflare (Workers et Durable Objects).

## Essais sur le PC

```powershell
npm install
npm test
npm run types   # vérifie les types, après une modification
```

`npm run dev` lance le serveur localement.

## Installation par un aidant

Dépano S installe ce serveur sur le compte Cloudflare de l'aidant, depuis « Mon serveur ». Le programme joint à l'application se prépare avec `npm run lot`, à relancer après une modification.

## Mise en ligne depuis le PC

```powershell
npx wrangler login
npm run deploy
```

L'adresse affichée commence par `https://`. Elle est à saisir en entier dans Dépano S et dans Dépano C. L'adresse peut comporter un port ou un dossier. Chez un autre hébergeur, le programme est à adapter : il s'appuie sur les Durable Objects et la limite de demandes de Cloudflare.

## Secrets

Chaque commande demande la valeur, sans l'afficher.

| Secret | Rôle | Commande |
|---|---|---|
| `TURN_KEY_ID` | Identifiant de la clé du relais | `npx wrangler secret put TURN_KEY_ID` |
| `TURN_KEY_API_TOKEN` | Secret de la clé du relais | `npx wrangler secret put TURN_KEY_API_TOKEN` |

Ces secrets sont facultatifs : sans eux, la liaison est directe ou passe par ce serveur.
