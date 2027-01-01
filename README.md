# ∞ INFINITY AI

Chatbot IA **ultra-léger** pour Android : **aucun modèle IA n'est installé sur le téléphone**.
L'intelligence tourne sur un backend cloud indépendant, les conversations y sont sauvegardées,
et l'application reste minuscule et fluide même sur un Samsung Galaxy A21s (Android 12, ~3 Go de RAM).

## Utiliser l'application (le plus simple)

1. Va dans l'onglet **Releases** de ce dépôt GitHub et télécharge `INFINITY-AI.apk`.
2. Installe l'APK sur ton téléphone (autorise l'installation depuis ton navigateur si Android le demande).
3. Ouvre l'app, crée ton compte (e-mail + mot de passe), et discute.

> Le serveur par défaut est `https://infinity-ai.bah200882.workers.dev`.
> Si tu héberges ton propre backend, change l'adresse dans l'app : menu ☰ → ⚙ Serveur.
> Guide complet : [docs/DEPLOIEMENT.md](docs/DEPLOIEMENT.md).

## Les 5 niveaux d'intelligence

| Niveau | Usage | Modèle par défaut (gratuit, distant) |
|---|---|---|
| **Auto** | L'app choisit selon ta question | — |
| **1 Rapide** | Questions simples, réponses éclair | LiquidAI LFM3-1.7B |
| **2** | Quotidien équilibré | Google Gemma 4 26B |
| **3** | Raisonnement | NVIDIA Nemotron 3 Nano Omni (reasoning) |
| **4 Avancé** | Analyse, code, stratégie | Z.ai GLM 5.3 |
| **5 Max** | Le plus puissant disponible gratuitement | NVIDIA Nemotron 3 Ultra 550B |

Modèles vérifiés le 2027-01-01 sur l'API publique OpenRouter. Si un modèle gratuit disparaît
ou sature, le backend bascule automatiquement sur le routeur `openrouter/free`.
Le propriétaire du serveur peut remplacer chaque niveau par un autre modèle (y compris payant)
via les variables `MODEL_L1`…`MODEL_L5`, sans toucher à l'application.

## Architecture en 30 secondes

```
Téléphone (app ~1 Mo, aucun modèle) ──HTTPS──▶ Backend cloud ──▶ Modèles IA distants (OpenRouter)
                                                │  comptes, mémoire des conversations,
                                                │  limites anti-abus, clé API secrète
                                                └── Cloudflare Worker + KV
                                                    OU serveur Node (migration)
```

- **Indépendance totale** : aucun service Muse n'est requis après livraison. Code complet ici,
  backend hébergeable ailleurs, données exportables en JSON depuis l'app.
- **Mémoire cloud** : historique synchronisé, supprimable conversation par conversation ou compte entier.
- **Streaming** : la réponse s'affiche au fur et à mesure.
- **Coût par défaut : 0 €** (modèles gratuits, hébergement gratuit) avec des limites honnêtes :
  voir [docs/COUTS.md](docs/COUTS.md). Pas de « stockage infini » promis : quotas réels documentés.

## Documentation

- [Architecture](docs/ARCHITECTURE.md) — comment ça marche
- [Déploiement](docs/DEPLOIEMENT.md) — installer ton propre backend pas à pas
- [Coûts](docs/COUTS.md) — ce qui est gratuit, les limites exactes, ce qui coûterait plus tard
- [Migration & sauvegarde](docs/MIGRATION-SAUVEGARDE.md) — ne jamais perdre ton chatbot
- [Sécurité](docs/SECURITE.md) — clé API, mots de passe, données

## Développer

- `android/` — app Kotlin native, **zéro dépendance externe** (framework Android uniquement).
  Build : `cd android && ./gradlew assembleDebug` (JDK 17, SDK 34).
- `backend/` — Worker Cloudflare (`src/worker.js`) + serveur Node sans dépendance (`node/server.mjs`).
  Test : `node backend/test/mock-test.mjs` (faux fournisseur IA local, aucun secret requis).
- GitHub Actions compile l'APK à chaque push et publie une Release sur tag `v*`.

Licence MIT.

## Pièces jointes (v1.2.0)

Bouton **+** en bas à gauche du chat : images, vidéos, PDF et fichiers texte.
Les images sont analysées par un modèle vision gratuit ; pour une vidéo, une image
extraite est envoyée ; pour un PDF, la première page ; les fichiers texte sont lus
en clair (30 000 caractères max). Les pièces jointes ne sont pas stockées dans
l'historique cloud (seul leur nom y reste). La modification d'image générative
n'est pas incluse : aucun modèle d'édition d'image n'est gratuit sur OpenRouter.

## Éditeur d'image local (v1.4.0)

Bouton **+** → « Modifier une image » : trace un rectangle au doigt sur un visage
ou une zone, puis **Flouter**, **Pixeliser** ou **Noir**, annulation possible,
enregistrement dans Pictures/INFINITY AI ou envoi direct à l'IA. Traitement
100 % sur le téléphone, aucune image envoyée pour l'édition.
