# Coûts — honnête et sans surprise

## Aujourd'hui : 0 €

| Poste | Choix par défaut | Coût |
|---|---|---|
| Modèles IA | modèles **gratuits** OpenRouter (`:free`) | 0 € |
| Backend | Cloudflare Workers + KV, offre gratuite | 0 € |
| Application | APK GitHub Releases | 0 € |
| Stockage téléphone | aucun modèle, aucune base locale | 0 € |

## Les limites gratuites réelles (vérifiées le 2027-01-01)

- **OpenRouter gratuit** : 20 requêtes/minute et **50 requêtes/jour par compte**
  (tant que moins de 10 $ de crédits ont été achetés dans l'histoire du compte ;
  1 000/jour après 10 $ d'achat). C'est pour ça que l'app limite à **45/jour/utilisateur**
  par défaut : on reste sous le plafond du fournisseur au lieu de promettre l'illimité.
- **Cloudflare gratuit** : quotas Workers/KV généreux pour un usage personnel,
  mais pas infinis (requêtes/jour, taille et nombre de clés KV). Si tu dépasses,
  Cloudflare bloque ou propose l'offre payante — il ne facture pas en silence.
- **Modèles gratuits** : la liste tourne. Un modèle peut disparaître (ex. une variante
  gratuite annoncée jusqu'à une date) : le backend bascule alors sur `openrouter/free`,
  et le propriétaire peut fixer un nouveau modèle via `MODEL_L1`…`MODEL_L5`.
- **Niveau 5 gratuit ≠ modèle payant maximal du marché.** C'est le plus gros modèle
  gratuit disponible, pas un modèle frontier payant. Aucune performance n'est inventée.

## Ce qui pourrait coûter plus tard (seulement si TU le choisis)

1. **Modèles payants** : mettre un modèle payant dans `MODEL_L4`/`MODEL_L5` facture
   au token sur ton compte OpenRouter. La limite quotidienne reste ton garde-fou.
2. **Hébergement payant** : si l'usage dépasse les quotas gratuits Cloudflare,
   ou si tu préfères un VPS pour la voie Node (quelques €/mois selon l'hébergeur).
3. **Play Store** : compte développeur Google payant si tu veux publier officiellement
   (l'installation directe de l'APK reste gratuite).

Aucun de ces coûts n'est activé par défaut, aucun abonnement n'est requis,
et rien ne peut être facturé sans que tu ajoutes toi-même un moyen de paiement
chez le fournisseur concerné.
