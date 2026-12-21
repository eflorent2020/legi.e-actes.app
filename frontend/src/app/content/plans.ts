/**
 * « Tarifs » : les offres, la FAQ de facturation. Le nombre d’offres suit `PLANS`, pas un chiffre écrit en dur.
 *
 * Le service est en bêta publique : l'API répond sans clé. Les prix ci-dessous sont
 * des prix de lancement, affichés comme tels — ils deviennent contractuels à l'ouverture
 * des comptes (voir la note en pied de page et `docs/FRONTEND.md`).
 */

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
    tagline: 'L’API publique, sans compte',
    monthly: 0,
    yearly: 0,
    priceNote: 'pendant 3 mois, usage non commercial',
    cta: { label: 'Tester l’API', to: '/sources' },
    for: 'Étudiants, enseignants, curieux, projets personnels.',
    includes: [
      'Toutes les opérations consultatives, sans inscription',
      'Serveur MCP public, sept outils',
      'Contrats OpenAPI et Swagger UI',
      'Versions à date et textes intégraux',
      'Recherche dans les décisions de justice',
    ],
    limits: 'Débit d’appoint, sans engagement de service.',
  },
  {
    id: 'cabinet',
    name: 'Cabinet',
    tagline: 'Pour un praticien qui cite tous les jours',
    monthly: 12,
    yearly: 120,
    priceNote: 'par utilisateur, TVA incluse',
    cta: { label: 'Réserver mon accès', to: '/contact?s=autre&plan=cabinet' },
    highlight: true,
    badge: 'Le plus demandé',
    for: 'Avocats indépendants, petits cabinets, juristes en solo.',
    includes: [
      'Tout Découverte, avec une clé API nominative',
      'File de traitement prioritaire sur l’API et sur JUDILIBRE',
      'Alertes de nouvelle version d’un texte suivi',
      'Recherche plein-texte dans les articles et les textes',
      'Export HTML et JSON des documents consultés',
      'Assistance par courriel sous un jour ouvré',
    ],
    limits: '10 000 requêtes par mois.',
  }
];



export const BILLING_FAQ = [
  {
    q: 'Pourquoi afficher des prix alors que tout est gratuit aujourd’hui ?',
    a: 'Pour que vous puissiez vous projeter. L’API est ouverte et sans clé tant que le service est en bêta : gardez le même code, il fonctionnera avec une clé quand les comptes ouvriront. Les tarifs affichés sont des tarifs de lancement, et ils ne monteront pas pour les abonnés qui entrent pendant la bêta.',
  },
  {
    q: 'Que se passera-t-il pour les usages actuels ?',
    a: 'L’usage non commercial et la consultation individuelle restent gratuits. Les paiements commencent là où il y a de la consommation industrielle : quota élevé, débit garanti, instance dédiée, assistance contractuelle.',
  },
  {
    q: 'Comment sont facturés les dépassements de quota ?',
    a: 'Ils ne le sont pas en silence. Vous êtes prévenu à 80 % et à 100 % ; au-delà, le débit ralentit, rien ne casse. Sur une instance dédiée (chiffrée sur devis), le quota est contractuel et les pics sont réservés.',
  },
  {
    q: 'Puis-je résilier ?',
    a: 'À tout moment, depuis la page de compte, sans frais. Un abonnement annuel reste valable jusqu’à son échéance ; aucune donnée n’est supprimée pendant les trente jours qui suivent.',
  },
  {
    q: 'Y a-t-il un tarif pour les étudiants et l’enseignement ?',
    a: 'Oui : l’offre Découverte couvre les travaux d’étudiants et l’usage pédagogique. Pour un clinique juridique, une fac ou un barreau, écrivez-nous — nous ouvrons des accès Équipe sans frais sur justificatif.',
  },
  {
    q: 'Que faites-vous des données personnelles ?',
    a: 'Le site ne dépose aucun cookie de mesure d’audience et n’utilise aucun tiers publicitaire. Les journaux du serveur technique l’adresse IP, l’outil appelé, la durée et l’erreur — jamais la question posée. Détail et contact dans la page Confidentialité.',
  },
];
