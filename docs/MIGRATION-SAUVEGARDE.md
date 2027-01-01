# Migration & sauvegarde — ne jamais perdre ton chatbot

INFINITY AI est conçu pour survivre à la disparition de n'importe quel hébergeur,
y compris Muse : le code est sur ton GitHub, les données sont exportables,
le backend tourne sur deux infrastructures différentes avec le même code.

## Ce qu'il faut sauvegarder (3 choses)

1. **Le code** : ce dépôt GitHub. Clone-le aussi en local de temps en temps :
   `git clone https://github.com/Lucieytbe/INFINITY-AI.git`
2. **Tes données** : dans l'app, menu ☰ → **⬇ Exporter mes données** → JSON complet
   (toutes tes conversations). Fais-le régulièrement et garde le fichier où tu veux.
3. **Ta clé OpenRouter** : elle vit dans les secrets de l'hébergeur. Si tu la perds,
   crée-en une nouvelle sur openrouter.ai et remplace le secret — rien d'autre à changer.

## Migrer le backend (ex. Cloudflare → VPS Node)

1. Exporte tes données depuis l'app (JSON).
2. Sur la nouvelle machine : `cd backend/node && OPENROUTER_API_KEY=… node server.mjs`
   derrière un reverse-proxy HTTPS.
3. Dans l'app : menu ☰ → ⚙ Serveur → nouvelle URL. Recrée ton compte.
4. Tes anciennes conversations restent dans ton fichier d'export (réimport automatique
   prévu en v2 ; en v1 l'export est ta sauvegarde lisible et complète).

Le sens inverse (Node → Cloudflare) suit le guide [DEPLOIEMENT.md](DEPLOIEMENT.md) voie A.

## Changer de fournisseur IA

Le backend parle le format OpenAI-compatible. Pour un autre fournisseur compatible :
pose `OPENROUTER_BASE_URL` sur son URL et `OPENROUTER_API_KEY` sur sa clé,
puis ajuste `MODEL_L1`…`MODEL_L5` avec ses identifiants de modèles. Aucun code à toucher.

## Si un hébergeur disparaît du jour au lendemain

- **Cloudflare tombe** : déploie la voie Node ailleurs (10 minutes), change l'URL dans l'app.
- **OpenRouter tombe** : change de fournisseur compatible (ci-dessus) ou attends ;
  l'app et la mémoire ne sont pas perdues, seule l'inférence est en pause.
- **GitHub tombe** : ton clone local contient tout, y compris les workflows de build.
- **Muse disparaît** : rien ne change. Aucun serveur, compte ou API Muse n'est
  utilisé par le produit livré.
