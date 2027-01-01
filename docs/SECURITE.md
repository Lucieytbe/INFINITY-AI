# Sécurité

## Ce qui est protégé, et comment

- **Clé API IA** : uniquement dans les secrets de l'hébergeur backend.
  Jamais dans l'APK, jamais dans le code, jamais dans Git. Quelqu'un qui décompile
  l'application ne trouve aucune clé.
- **Mots de passe** : jamais stockés en clair. Hachage PBKDF2-SHA256,
  100 000 itérations, sel aléatoire par utilisateur.
- **Sessions** : token JWT signé (HS256), expiration 30 jours, stocké sur le téléphone
  **chiffré par AndroidKeyStore (AES-GCM)**. La déconnexion et la suppression de compte
  invalident l'accès ; un token d'un compte supprimé est refusé.
- **Transport** : HTTPS uniquement (l'app refuse le trafic en clair).
- **Anti-abus / anti-coût** : limite quotidienne par utilisateur, taille de message
  plafonnée, contexte envoyé au modèle limité aux 20 derniers messages.
- **Données supprimables** : chaque conversation, ou le compte entier avec toutes
  ses conversations, depuis l'app. Export complet en JSON à tout moment.

## Ce qu'il faut savoir honnêtement

- **Le propriétaire du serveur peut techniquement lire les conversations stockées**
  (elles sont en JSON dans KV / data.json, pas chiffrées de bout en bout).
  Si c'est ton serveur personnel, ce propriétaire, c'est toi. N'héberge pas les
  conversations d'autres personnes sans les prévenir.
- **Les modèles gratuits** peuvent, selon le fournisseur qui les sert, journaliser
  les prompts. Ne mets pas de secrets (mots de passe, clés, données bancaires)
  dans tes messages à l'IA — c'est vrai pour tous les chatbots.
- **Inscription ouverte** : si ton backend est public, n'importe qui peut créer un
  compte et consommer ton quota gratuit. La limite par utilisateur protège ton budget,
  mais pour un usage strictement personnel, garde l'URL pour toi.
- **APK signé en debug** : installable directement, mais télécharge-le uniquement
  depuis ton dépôt GitHub officiel.

## Bonnes pratiques

- Mot de passe unique pour INFINITY AI, au moins 8 caractères (plus = mieux).
- Ne partage jamais ta clé OpenRouter ; si elle fuite, révoque-la et remplace le secret.
- Exporte tes données régulièrement (voir MIGRATION-SAUVEGARDE.md).
