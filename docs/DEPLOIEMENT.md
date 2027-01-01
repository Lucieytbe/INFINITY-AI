# Déploiement — ton propre backend INFINITY AI

Objectif : ton chatbot fonctionne **sans Muse**, sur ton infrastructure, pour 0 €.
Une seule configuration est indispensable : une clé API OpenRouter gratuite, posée
comme secret chez l'hébergeur (jamais dans l'APK, jamais dans le code).

## Étape 0 — Clé IA gratuite (2 minutes)

1. Crée un compte sur https://openrouter.ai
2. Crée une clé API (Keys → Create Key). Garde-la pour l'étape 3, ne la partage pas.

## Voie A — Cloudflare (recommandée, gratuite)

1. Crée un compte sur https://dash.cloudflare.com (gratuit, sans carte).
2. **Workers & Pages → KV → Create namespace** : nomme-le `INFINITY_KV`, copie son **ID**.
3. **Workers & Pages → Create → Worker** : nomme-le `infinity-ai`, déploie le modèle par défaut,
   puis **Edit code** : remplace tout le code par le contenu de `backend/src/worker.js`, **Deploy**.
4. Dans le Worker : **Settings → Bindings → Add → KV namespace** :
   variable `INFINITY_KV` → le namespace créé à l'étape 2.
5. **Settings → Variables and Secrets → Add secret** :
   nom `OPENROUTER_API_KEY`, valeur = ta clé OpenRouter. **Deploy**.
6. Vérifie : ouvre `https://infinity-ai.<ton-sous-domaine>.workers.dev/health`
   → tu dois voir `"ok":true`, `"configured":true` et les 5 niveaux.
7. Dans l'app : menu ☰ → ⚙ Serveur → colle cette URL. Crée ton compte, discute.

### Variante ligne de commande (wrangler)

```bash
cd backend
# mets l'ID KV dans wrangler.toml, puis :
npx wrangler deploy
npx wrangler secret put OPENROUTER_API_KEY
```

### Déploiement automatique depuis GitHub (optionnel)

Le workflow `.github/workflows/backend.yml` déploie le Worker à la demande
(onglet Actions → « Déployer le backend » → Run workflow). Il faut deux secrets
dans GitHub (Settings → Secrets → Actions) : `CLOUDFLARE_API_TOKEN` et
`CLOUDFLARE_ACCOUNT_ID`, et l'ID KV réel dans `backend/wrangler.toml`.

## Voie B — Serveur Node (VPS, PC, autre hébergeur)

Aucune dépendance à installer, Node ≥ 18 suffit :

```bash
cd backend/node
OPENROUTER_API_KEY=ta-cle node server.mjs
# écoute sur http://localhost:8787, données dans data.json
```

Mets-le derrière un reverse-proxy HTTPS (Caddy/Nginx) avant de l'exposer à Internet,
puis pointe l'app sur ton domaine. C'est aussi la voie de secours si Cloudflare
change ses conditions : même code, mêmes données exportables.

## Variables optionnelles (côté serveur uniquement)

| Variable | Défaut | Rôle |
|---|---|---|
| `OPENROUTER_API_KEY` | — (obligatoire) | clé du fournisseur IA, en secret |
| `DAILY_LIMIT` | `45` | requêtes IA max / utilisateur / jour |
| `MODEL_L1`…`MODEL_L5` | modèles gratuits | remplacer un niveau (autre modèle, payant ou non) |
| `JWT_SECRET` | généré et stocké en KV | secret de signature des sessions |
| `OPENROUTER_BASE_URL` | `https://openrouter.ai/api/v1` | autre fournisseur compatible OpenAI |

## Compiler l'APK toi-même

```bash
cd android
./gradlew assembleDebug   # JDK 17 + Android SDK 34
# APK : app/build/outputs/apk/debug/app-debug.apk
```

Ou laisse GitHub Actions le faire : chaque push compile l'APK (artifact téléchargeable),
chaque tag `v*` publie une Release avec `INFINITY-AI.apk`.
Note honnête : l'APK est signé avec la clé debug (installable directement, parfait pour
un usage personnel). Pour publier sur le Play Store, il faudra ton propre keystore.
