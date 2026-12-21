/**
 * « Sources juridiques » : ce qui est servi, d’où ça vient, ce que ça garantit — et pas.
 */

export interface Dataset {
  id: string;
  code: string;
  name: string;
  origin: string;
  role: string;
  volume: { value: string; label: string }[];
  /** Ouverture par juridiction, pour les bases à déploiement échelonné. */
  coverage?: { where: string; since: string }[];
  update: string;
  contains: string[];
  missing: string[];
}

export const DATASETS: Dataset[] = [
  {
    id: 'judilibre',
    code: 'JUDILIBRE',
    name: 'JUDILIBRE — l’open data judiciaire',
    origin: 'api.piste.gouv.fr, contrat JUDILIBRE 1.2.5 — Cour de cassation, gestion de la base depuis 2021',
    role: 'Judilibre est la base de données officielle et gratuite qui rassemble en open data les décisions rendues par l\'ensemble des juridictions judiciaires françaises (Cour de cassation, cours d\'appel, tribunaux judiciaires, conseils de prud\'hommes et tribunaux de commerce).',
    volume: [
      { value: '1 300 000', label: 'décisions dans la base officielle' },
      { value: '20', label: 'paramètres de recherche' },
      { value: '7 jours', label: 'de cache par réponse' },
      { value: '100%', label: 'Tribunaux judiciaires et conseils de prud’hommes — matière civile depuis sept. 2025' },
    ],
    coverage: [
      { where: 'Cour de cassation', since: 'arrêts publiés et inédits, depuis 1947' },
      { where: 'Cours d’appel — matière civile, sociale et commerciale', since: 'versées depuis avril 2022' },
      { where: 'Tribunaux de commerce', since: 'intégrés à partir de fin 2024' },
      {
        where: 'Tribunaux judiciaires et conseils de prud’hommes — matière civile',
        since: 'généralisés au 30 septembre 2025',
      },
    ],
    update: 'Temps réel.',
    contains: [
      'La recherche avec les 20 filtres officiels, la pagination et la taxonomie de chaque valeur',
      'Les décisions citant un article (zone « textes appliqués »)',
    ],
    missing: [
      'Les décisions rendues hors audience publique : la chambre du conseil en est exclue, comme la majorité du contentieux familial devant le juge aux affaires familiales',
      'Les noms des parties et des avocats, occultés par la pseudonymisation',
      'Les juridictions dont l’open data n’est pas encore ouvert, et les décisions retirées de la base',
    ],
  },
  {
    id: 'legi',
    code: 'LEGI',
    name: 'Légifrance — textes consolidés',
    origin: 'Archives ouvertes de la DILA, echanges.dila.gouv.fr/OPENDATA/LEGI',
    role:
      'Le droit écrit : codes en vigueur et non en vigueur, lois, ordonnances, décrets, arrêtés, textes non normatifs, avec toutes leurs versions.',
    volume: [
      { value: '1 845 958', label: 'articles' },
      { value: '155 512', label: 'textes' },
      { value: '249 955', label: 'sections' },
      { value: '409 210', label: 'listes de versions' },
    ],
    update: 'Quotidiennement.',
    contains: [
      'La rédaction consolidée à toute date, en vigueur, abrogée ou à venir',
      'La structure complète : livre, titre, chapitre, section, article',
      'Les citations, modifications et concordances entre textes',
      'Les identifiants LEGI et les identifiants ELI, y compris les alias',
      'Les numéros de JO, brochures et NOR quand la DILA les publie',
    ],
    missing: [
      'La doctrine, les commentaires et les notes de jurisprudence',
      'Les textes Journal officiel non consolidés (l’annonce légale n’est pas au contrat)',
      'Le droit local d’Alsace-Moselle et les conventions internationales, tant que le contrat ne les sert pas',
    ],
  },
  {
    id: 'cass',
    code: 'CASS',
    name: 'CASS — la sélection de la Cour de cassation',
    origin: 'Archives ouvertes DILA (Légifrance), tri du SDER — echanges.dila.gouv.fr/OPENDATA/CASS',
    role:
      'Une sélection éditoriale, pas la jurisprudence de la Cour dans son ensemble : les arrêts que le Service de documentation, des études et du rapport (SDER) a retenus pour le Bulletin.',
    volume: [
      { value: '≈ 120 000', label: 'décisions' },
      { value: '264 Mo', label: 'dump complet' },
      { value: '6', label: 'chambres + mixes' },
    ],
    update: 'Quotidiennement.',
    contains: [
      'Le texte pseudonymisé, le sommaire et les métadonnées de décision',
      'Les pourvois, les formations, les solutions (rejet, cassation, non-admission…)',
      'Les textes visés et les décisions rattachees',
      'Les arrêts publiés au Bulletin, jugés les plus importants par la Cour',
    ],
    missing: [
      'Les arrêts inédits : la base INCA, qui recevait les arrêts non publiés retenus par la Cour, n’est pas un fond ouvert',
      'Tout ce que JUDILIBRE diffuse au-delà de cette sélection',
    ],
  },
  {
    id: 'capp',
    code: 'CAPP',
    name: 'CAPP — une sélection d’arrêts de cours d’appel',
    origin: 'Archives ouvertes DILA (Légifrance), tri du SDER — echanges.dila.gouv.fr/OPENDATA/CAPP',
    role:
      'Une sélection restreinte : les arrêts rendus par les cours d’appel que le SDER retient pour leur intérêt juridique particulier — pas la masse des arrêts du fond, et pas la première instance.',
    volume: [
      { value: '≈ 100 000', label: 'décisions' },
      { value: '292 Mo', label: 'dump complet' },
      { value: '36', label: 'cours d’appel' },
    ],
    update: 'Quotidiennement.',
    contains: [
      'Arrêts pseudonymisés, avec juridiction, date, formation et solution',
      'Le sommaire et le texte intégral',
      'Les liens vers les textes appliqués',
    ],
    missing: [
      'Les arrêts courants des cours d’appel : seuls ceux à intérêt juridique particulier entrent dans ce fond',
      'Les décisions de première instance (elles ne sont pas dans ce fond)',
    ],
  },
];

/**
 * L’inventaire affiché sur la page /sources : ce qui est servi aujourd’hui, ce qui
 * viendra après. KISS : un corpus, ce qu’il contient, comment on l’atteint.
 *
 * `declared` = le fonds est au contrat Légifrance (il répond 501 tant que
 * l’opération n’est pas ouverte). `false` = hors contrat : c’est une autre source
 * à brancher, pas une opération à implémenter.
 */
export interface Corpus {
  code: string;
  name: string;
  what: string;
  /** Comment on l’atteint aujourd’hui, ou ce qui le retient. */
  access: string;
  served: boolean;
  declared?: boolean;
}

export const CORPORA_SERVED: Corpus[] = [
  {
    code: 'JUDILIBRE',
    name: 'Jurisprudence open data',
    what: 'Décisions de justice en open data — Cour de cassation, cours d’appel, tribunaux. Les 20 filtres du contrat et la taxonomie de chaque valeur.',
    access: 'GET /judilibre · 5 outils MCP',
    served: true,
  },
  {
    code: 'LEGI · CODE',
    name: 'Codes & Lois',
    what: 'Tous les codes juridiques français : 1 845 958 articles, avec leur rédaction à toute date, leur structure et leurs liens entre textes.',
    access: '13 opérations /legifrance/consult · legifrance_consulter',
    served: true,
  },
  {
    code: 'LEGI · CASS',
    name: 'Jurisprudence',
    what: 'Décisions judiciaires — Cour de cassation, juridictions d’appel et de première instance. Les archives CASS et CAPP importées : 219 804 décisions.',
    access: 'outils judilibre_* · /search répond 501',
    served: true,
  },
  {
    code: 'LEGI · CAPP',
    name: 'Jurisprudence',
    what: 'Décisions judiciaires — Cour de cassation, juridictions d’appel et de première instance. Les archives CASS et CAPP importées : 219 804 décisions.',
    access: 'outils judilibre_* · /search répond 501',
    served: true,
  }

];

export const CORPORA_NEXT: Corpus[] = [
  {
    code: 'LODA',
    name: 'Textes consolidés',
    what: 'Lois, ordonnances, décrets, arrêtés.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'JORF',
    name: 'Journal Officiel',
    what: 'Textes publiés au Journal officiel de la République française.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'CETAT',
    name: 'Jurisprudence administrative',
    what: 'Décisions du Conseil d’État, des cours administratives d’appel et des tribunaux administratifs.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'CONSTIT',
    name: 'Conseil constitutionnel',
    what: 'Décisions du Conseil constitutionnel (QPC, DC…).',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'CNIL',
    name: 'Protection des données',
    what: 'Décisions et délibérations de la CNIL.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'KALI',
    name: 'Droit du travail',
    what: 'Conventions collectives nationales et accords de branche.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'JUFI',
    name: 'Juridictions financières',
    what: 'Cour des comptes, chambres régionales et territoriales des comptes, Cour de discipline budgétaire et financière.',
    access: 'prochainement…',
    served: false,
    declared: true,
  },
  {
    code: 'BODACC',
    name: 'Annonces légales',
    what: 'Bulletin officiel des annonces civiles et commerciales.',
    access: 'prochainement…',
    served: false,
  },
  {
    code: 'BOFiP',
    name: 'Finances publiques',
    what: 'Doctrine fiscale — bulletin officiel des finances publiques : instructions fiscales, rescrits, BOI.',
    access: 'prochainement…',
    served: false,
  },
  {
    code: 'EUR-LEX',
    name: 'Union européenne',
    what: 'Règlements, directives, décisions et jurisprudence de l’UE.',
    access: 'prochainement…',
    served: false,
  },
  {
    code: 'RNE',
    name: 'Registre national des entreprises',
    what: 'Informations légales, statuts, actes et comptes des entreprises.',
    access: 'prochainement…',
    served: false,
  },
];

/** Les questions qu'on pose à une source de droit — et la réponse honnête. */
export const SOURCE_FAQ = [
  {
    q: 'Est-ce la même chose que Légifrance ?',
    a: 'Non. Légifrance est le site officiel du Gouvernement. Ce service reprend les mêmes données ouvertes, dans le même format d’API que l’API PISTE, pour que votre logiciel parle au droit français sans dépendre d’un compte, d’un quota ou d’une interface web. Le texte fait foi dans sa publication officielle ; nous le transportons, nous ne l’éditons pas.',
  },
  {
    q: 'JUDILIBRE rend-elle CASS et CAPP inutiles ?',
    a: 'Non, les trois répondent à deux logiques différentes. CASS et CAPP sont des sélections éditoriales : le Service de documentation, des études et du rapport (SDER) de la Cour de cassation trie les décisions, la DILA publie le résultat sur Légifrance. CASS ne retient que les arrêts jugés les plus importants, publiés au Bulletin — les arrêts inédits retenus allaient dans une base distincte, INCA, qui n’est pas un fond ouvert. CAPP ne retient qu’une liste restreinte d’arrêts de cours d’appel présentant un intérêt juridique particulier. JUDILIBRE, gérée par la Cour de cassation depuis 2021, a au contraire une visée exhaustive : publier en open data l’intégralité des décisions rendues publiquement par l’ordre judiciaire. Nous servons les trois — la sélection pour ce que la Cour a choisi de mettre en avant, JUDILIBRE pour le reste.',
  },
  {
    q: 'Pourquoi une décision que je sais rendue ne revient-elle pas ?',
    a: 'Trois causes à ne pas confondre. La décision a pu être rendue hors audience publique : ne sont diffusées que les décisions rendues publiquement, et la chambre du conseil en est exclue — c’est le cas de la majorité du contentieux familial devant le juge aux affaires familiales. Vous cherchez peut-être dans CASS ou CAPP, qui sont des sélections : l’absence y est normale et ne dit rien de l’existence de la décision. Enfin, la juridiction concernée a pu rejoindre JUDILIBRE récemment : cours d’appel depuis avril 2022, tribunaux de commerce depuis fin 2024, tribunaux judiciaires et conseils de prud’hommes en matière civile généralisés au 30 septembre 2025.',
  },
  {
    q: 'Puis-je chercher uniquement dans le ressort de mon barreau ?',
    a: 'Par le relais REST, oui : `jurisdiction` choisit la juridiction (cc, ca, tj, tcom) et `location` le siège de la juridiction, avec les codes donnés par la taxonomie — `GET /judilibre/taxonomy?id=location&context_value=ca` pour les cours d’appel, `context_value=tj` pour les tribunaux judiciaires. Dans l’outil MCP `jurisprudence_rechercher`, le filtre de siège n’est pas encore exposé, mais les valeurs restent lisibles par `judilibre_taxonomie`. Un piège, dans les deux cas : une recherche sans `jurisdiction` retourne la seule Cour de cassation.',
  },
  {
    q: 'D’où viennent exactement les chiffres affichés ?',
    a: 'De nos bases de données : 1 845 958 articles, 249 955 sections, 155 512 textes, 409 210 listes de versions, et 219 804 décisions pour les fonds CAPP et CASS.',
  },
  {
    q: 'Et si une donnée manque ou est fausse ?',
    a: 'Écrivez-nous : chaque écart avec l’API officielle est un défaut, et il est traité comme tel. Les contrôles automatiques comparent nos réponses à des réponses enregistrées de PISTE, et ils tournent à chaque build.',
  },
  {
    q: 'Puis-je brancher un agent IA dessus commercialement ?',
    a: 'Les données sont des données publiques françaises (Licences ouvertes) ; l’usage commercial est possible, sous réserve de ne pas laisser croire que vous êtes Légifrance et de citer la source. Le relais JUDILIBRE, lui, dépend des quotas de l’API officielle : les offres payantes existent pour absorber cette consommation.',
  },
];
