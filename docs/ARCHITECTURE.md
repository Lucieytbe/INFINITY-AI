# Architecture INFINITY AI

## Principe

Le téléphone ne fait **aucune inférence** : pas de modèle GGUF/Llama/Mistral, pas de gros
téléchargement, pas de base de données locale volumineuse. Il affiche une interface et parle
en HTTPS à un backend. Toute l'intelligence et la mémoire sont distantes et remplaçables.

```
┌─────────────────────┐   HTTPS/JSON + SSE    ┌──────────────────────────┐   HTTPS   ┌────────────────┐
│ App Android         │ ────────────────────▶ │ Backend INFINITY AI      │ ────────▶ │ OpenRouter     │
│ Kotlin natif        │ ◀──────────────────── │ Cloudflare Worker + KV   │ ◀──────── │ modèles distants│
│ zéro dépendance     │   streaming token     │ OU Node (data.json)      │  streaming│ L1…L5 + fallback│
│ token chiffré       │   par token           │ comptes, mémoire, limites│           └────────────────┘
└─────────────────────┘                       └──────────────────────────┘
```

## Composants

### Application Android (`android/`)
- Une seule Activity, UI programmatique sombre, `HttpURLConnection`, `org.json`.
- Aucune librairie externe → APK minuscule, RAM minimale, aucun processus d'arrière-plan.
- Conversations chargées à la demande depuis le serveur, rien de durable en local
  sauf l'URL du serveur et le token de session **chiffré via AndroidKeyStore (AES-GCM)**.
- Sélecteur de niveau Auto/1-5, streaming, bouton Stop, historique cloud, export JSON,
  suppression de compte, indicateur d'usage quotidien.

### Backend (`backend/src/worker.js`)
Un seul fichier JavaScript sans dépendance, exécutable tel quel sur :
- **Cloudflare Workers** (stockage KV, binding `INFINITY_KV`) — voie par défaut, gratuite ;
- **Node ≥ 18** via `backend/node/server.mjs` (shim KV sur fichier JSON) — voie migration/VPS.

Fonctions : inscription/connexion (PBKDF2-SHA256, 100 000 itérations, sel aléatoire),
token JWT HS256 (30 jours), conversations CRUD, export complet, suppression de compte,
limite anti-abus (45 requêtes IA/jour/utilisateur par défaut), contexte limité aux
20 derniers messages, streaming SSE, **fallback automatique** vers `openrouter/free`
si le modèle du niveau choisi est saturé ou a disparu (404/429/5xx avant le stream).

### Niveaux et mode Auto
Chaque niveau pointe vers un modèle distant configurable côté serveur (`MODEL_L1`…`MODEL_L5`).
Le mode **Auto** estime la complexité (longueur + mots-clés code/math/raisonnement) et choisit
le niveau adapté : question courte → niveau 1-2, demande d'analyse/code longue → niveau 4-5.

## API (contrat app ↔ backend)

| Route | Rôle |
|---|---|
| `GET /health` | état, version, niveaux et modèles actifs |
| `POST /auth/register` / `POST /auth/login` | compte → token |
| `GET/POST /conversations`, `GET/DELETE /conversations/:id` | mémoire cloud |
| `POST /chat` | `{conversationId?, level:0..5, message}` → SSE `meta`/`delta`/`done`/`error` |
| `GET /usage` | requêtes du jour / limite |
| `GET /export` | toutes les données de l'utilisateur en JSON |
| `DELETE /account` | suppression totale |

## Limites assumées (v1)

- Une conversation = un objet JSON en KV : parfait pour un usage personnel/petit groupe,
  à découper (pagination) si les volumes deviennent énormes.
- Compteur d'usage en lecture-modification-écriture : garde-fou anti-abus, pas une facturation.
- Les modèles gratuits ont des quotas fournisseur (voir COUTS.md) et peuvent disparaître :
  fallback + variables d'environnement sont la réponse, pas une promesse d'éternité.
