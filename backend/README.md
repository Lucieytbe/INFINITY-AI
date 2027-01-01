# INFINITY AI — Backend

Backend cloud du chatbot INFINITY AI : zéro modèle sur le téléphone, zéro
dépendance npm, aucun secret dans le code. Le même fichier
[`src/worker.js`](src/worker.js) tourne sur **Cloudflare Workers** (KV) ou sur
**Node ≥ 18** via [`node/server.mjs`](node/server.mjs) (fichier JSON local) —
c'est la preuve d'indépendance : si un hébergeur disparaît, on relance le même
code ailleurs et on réimporte l'export JSON.

## Endpoints

| Méthode | Route | Auth | Réponse |
|---|---|---|---|
| GET | `/health` | non | `{ok, version, configured, levels:[{level,name,model}]}` |
| POST | `/auth/register` | non | `{token, user:{email}}` (409 si compte existant) |
| POST | `/auth/login` | non | `{token, user:{email}}` (401 si incorrect) |
| GET | `/conversations` | Bearer | `{conversations:[{id,title,updatedAt}]}` |
| POST | `/conversations` | Bearer | `{conversation:{id,title,updatedAt,messages:[]}}` |
| GET | `/conversations/:id` | Bearer | `{conversation:{...,messages:[{role,content,level,model,ts}]}}` |
| DELETE | `/conversations/:id` | Bearer | `{ok:true}` |
| DELETE | `/account` | Bearer | `{ok:true}` — supprime compte, conversations et compteurs |
| GET | `/usage` | Bearer | `{requestsToday, limitPerDay}` |
| GET | `/export` | Bearer | JSON complet (sauvegarde / migration) |
| POST | `/chat` | Bearer | SSE `data: {json}` : `meta` → `delta`… → `done` (ou `error`) |

Erreurs avant stream : JSON `{error:"..."}` avec code HTTP adapté.
`updatedAt` et `ts` sont des timestamps epoch en millisecondes.
`POST /chat` accepte `{conversationId?, level:0..5, message}` ; `level:0` =
auto (heuristique : court/simple → L1/L2, mots-clés code/maths/raisonnement
ou texte long → L3–L5). Titre auto = 40 premiers caractères du 1er message.

## Niveaux (modèles gratuits OpenRouter, vérifiés le 2027-01-01)

L1 `liquid/lfm-3-1.7b:free` · L2 `google/gemma-4-26b-a4b-it:free` ·
L3 `nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free` ·
L4 `z-ai/glm-5.3:free` · L5 `nvidia/nemotron-3-ultra-550b-a55b:free`.
Si le modèle principal répond 429/404/5xx avant le stream, bascule
automatique sur `openrouter/free`.

## Variables d'environnement

| Variable | Obligatoire | Rôle |
|---|---|---|
| `OPENROUTER_API_KEY` | **oui** (secret hébergeur, jamais dans le code ni l'APK) | clé du fournisseur IA |
| `INFINITY_KV` | Cloudflare : binding KV | stockage (comptes, conversations, usage) |
| `JWT_SECRET` | non | si absent, secret aléatoire généré au 1er usage et stocké en KV (`sys:jwt-secret`) |
| `DAILY_LIMIT` | non (défaut `45`) | requêtes IA max / utilisateur / jour |
| `MODEL_L1` … `MODEL_L5` | non | surcharge des modèles par niveau |
| `OPENROUTER_BASE_URL` | non | défaut `https://openrouter.ai/api/v1` (tests/migration) |
| `PORT` | Node seulement (défaut `8787`) | port du serveur Node |
| `INFINITY_DATA` / `DATA_FILE` | Node seulement | fichier JSON de données (défaut `node/data.json`) |

## Sécurité et limites

- Mots de passe : PBKDF2-SHA256, sel aléatoire, 100 000 itérations.
- Tokens : JWT HS256 maison (WebCrypto HMAC), expiration 30 jours ;
  un compte supprimé invalide immédiatement ses tokens.
- Message max 8 000 caractères ; contexte envoyé au modèle limité aux
  20 derniers messages + system prompt court en français.
- Anti-abus/coût : 45 requêtes IA/utilisateur/jour par défaut (compteur KV
  par jour UTC ; lecture-modification-écriture, une course entre requêtes
  simultanées peut sous-compter d'une unité — garde-fou, pas facturation).
- CORS ouvert (app mobile), `X-Content-Type-Options: nosniff`.
- Stockage cloud extensible avec quotas (KV) — **pas** de stockage infini :
  chaque conversation est un objet JSON en KV, supprimable par l'utilisateur,
  exportable en un appel (`/export`).

## Lancer / tester

```bash
# Node (aucune installation, aucune dépendance)
OPENROUTER_API_KEY=... node backend/node/server.mjs

# Test automatisé complet (faux fournisseur IA local, aucun appel réel)
node backend/test/mock-test.mjs

# Cloudflare : voir wrangler.toml (créer le namespace KV, remplacer l'id,
# puis : wrangler secret put OPENROUTER_API_KEY && wrangler deploy)
```
