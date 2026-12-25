/**
 * « Tarifs » : les offres, la FAQ de facturation. Le nombre d’offres suit `PLANS`, pas un chiffre écrit en dur.
 *
 * L’accès au serveur passe par un compte alex-app.fr. Les prix ci-dessous sont des prix de
 * lancement, affichés comme tels (voir la note de la page Tarifs et `docs/FRONTEND.md`).
 */

import { mailHref } from '../ui/link';

export interface Plan {
  id: string;
  name: string;
  tagline: string;
  monthly: number | null;
  yearly: number | null;
  priceNote: string;
  cta: { label: string; to: string };
  highlight?: boolean;
  badge?: string;
  for: string;
  includes: string[];
  limits: string;
}

export const PLANS: Plan[] = [
  {
    id: 'decouverte',
    name: 'Découverte',
    tagline: 'Pour essayer sur vos propres questions',
    monthly: 0,
    yearly: 0,
    priceNote: 'pendant 3 mois',
    cta: { label: 'Demander un accès', to: mailHref('mcp.alex-app.fr — Demander un accès · offre Découverte') },
    for: 'Avocats qui veulent essayer, étudiants, enseignants.',
    includes: [
      'Un compte alex-app.fr',
      'Le serveur MCP et ses outils, depuis votre assistant',
      'Les codes et les lois dans leur version à toute date, et la recherche par mots-clés dans Légifrance',
      'La jurisprudence de Judilibre, décisions intégrales',
    ],
    limits: 'Débit d’appoint, sans engagement de service.',
  },
  {
    id: 'cabinet',
    name: 'Cabinet',
    tagline: 'Pour l’avocat qui cite tous les jours',
    monthly: 12,
    yearly: 120,
    priceNote: 'par utilisateur, TVA incluse',
    cta: { label: 'Réserver mon accès', to: mailHref('mcp.alex-app.fr — Réserver mon accès · offre Cabinet') },
    highlight: true,
    badge: 'Le plus demandé',
    for: 'Avocats indépendants, cabinets, juristes.',
    includes: [
      'Tout Découverte, pour un usage professionnel',
      'Accès prioritaire au serveur et à Judilibre',
      'Assistance par courriel sous un jour ouvré',
    ],
    limits: '10 000 requêtes par mois.',
  },
  {
    id: 'integrale',
    name: 'Intégrale',
    tagline: 'Le serveur MCP, l’application alex-app.fr et l’OCR',
    monthly: 29,
    yearly: 290,
    priceNote: 'par utilisateur, TVA incluse',
    cta: { label: 'Demander un accès', to: mailHref('mcp.alex-app.fr — Demander un accès · offre Intégrale') },
    for: 'Cabinets qui veulent l’ensemble : le droit à la source et la gestion du cabinet.',
    includes: [
      'Tout l’abonnement Cabinet, pour un usage professionnel',
      'L’application alex-app.fr pour Obsidian : dossiers, pièces, délais et audiences',
      'L’OCR inclus : PDF et images scannés convertis en Markdown',
    ],
    limits: '10 000 requêtes par mois.',
  },
];

export const BILLING_FAQ = [
  {
    q: 'Les prix sont-ils définitifs ?',
    a: 'Ce sont des tarifs de lancement. Ils ne monteront pas pour les abonnés qui entrent pendant cette période.',
  },
  {
    q: 'Combien de requêtes représente une question ?',
    a: 'Une question à l’assistant déclenche en général quelques appels : lire l’article, chercher les décisions, en lire deux ou trois. 10 000 requêtes par mois couvrent largement un usage quotidien.',
  },
  {
    q: 'Que se passe-t-il si je dépasse le quota ?',
    a: 'Rien ne casse et rien n’est facturé en silence. Vous êtes prévenu à 80 % et à 100 % ; au-delà, le débit ralentit.',
  },
  {
    q: 'Puis-je résilier ?',
    a: 'À tout moment, depuis votre compte, sans frais. Un abonnement annuel reste valable jusqu’à son échéance.',
  },
  {
    q: 'Y a-t-il un tarif pour les étudiants et l’enseignement ?',
    a: 'L’offre Découverte couvre les travaux d’étudiants et l’usage pédagogique. Pour une clinique juridique, une faculté ou un barreau, écrivez-nous.',
  },
  {
    q: 'Que faites-vous des données personnelles ?',
    a: 'Le site ne dépose aucun cookie de mesure d’audience. Le serveur ne stocke pas les recherches de votre assistant et ne garde que votre volume d’utilisation ; son code est ouvert. Le détail est sur la page Confidentialité.',
  },
];
