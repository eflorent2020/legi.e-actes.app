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
    role: 'La base officielle de la Cour de cassation, qui publie en open data les décisions rendues publiquement par les juridictions judiciaires : Cour de cassation, cours d’appel, tribunaux judiciaires, conseils de prud’hommes, tribunaux de commerce.',
    volume: [
      { value: '2 304 623', label: 'décisions dans la base officielle' },
      { value: '20', label: 'paramètres de recherche' },
      { value: '1 jour', label: 'de conservation d’une réponse en cache' },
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
    update: 'En direct : chaque recherche interroge la base de la Cour de cassation.',
    contains: [
      'La recherche avec les filtres officiels : juridiction, chambre, formation, solution, période, publication',
      'Le texte intégral pseudonymisé, le sommaire et les textes visés',
      'Les décisions rendues au visa d’un article',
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
      { value: '1 856 641', label: 'articles' },
      { value: '156 751', label: 'textes' },
      { value: '250 950', label: 'sections' },
      { value: '415 011', label: 'listes de versions' },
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
      { value: '146 754', label: 'décisions' },
      { value: '264 Mo', label: 'dump complet' },
      { value: '6', label: 'chambres + mixes' },
    ],
    update: 'Quotidiennement.',
    contains: [
      'Le texte pseudonymisé, le sommaire et les métadonnées de décision',
      'Les pourvois, les formations, les solutions (rejet, cassation, non-admission…)',
      'Les textes visés et les décisions rattachées',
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
      { value: '73 050', label: 'décisions' },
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
  {
    id: 'bodacc',
    code: 'BODACC',
    name: 'BODACC — les annonces civiles et commerciales',
    origin: 'API ouverte de la DILA, bodacc-datadila.opendatasoft.com (jeu « annonces-commerciales »), licence ouverte',
    role:
      'Le Bulletin officiel des annonces civiles et commerciales : la publicité légale de la vie des entreprises, des procédures collectives et du rétablissement personnel. Publié par la DILA à partir des avis des greffes.',
    volume: [
      { value: '51 945 608', label: 'annonces depuis 2008' },
      { value: '3', label: 'bulletins : A, B et C' },
      { value: '11', label: 'familles d’avis' },
      { value: '10 min', label: 'de conservation d’une réponse en cache' },
    ],
    update: 'En direct : chaque recherche interroge l’API de la DILA ; le BODACC paraît chaque jour ouvré.',
    contains: [
      'Bulletin A : ventes et cessions de fonds, immatriculations, créations, procédures collectives, conciliation, rétablissement professionnel',
      'Bulletin B : modifications et radiations ; bulletin C : dépôts des comptes',
      'L’historique complet d’une entreprise par son SIREN, avec la dernière procédure publiée',
      'Les procédures collectives par nature de jugement : ouverture, conversion, plan, clôture, sanction',
      'Les décisions de rétablissement personnel et de surendettement, reconnues au texte du jugement',
    ],
    missing: [
      'La totalité des décisions de rétablissement personnel : l’open data n’en contient qu’une faible part (25 annonces au 2 janvier 2027) — une absence n’y prouve rien, la publication se vérifie auprès du greffe',
      'Les annonces antérieures à 2008, et celles publiées au bulletin (PDF) sans entrer dans l’open data',
      'La situation actuelle d’une entreprise : une annonce vaut à sa date de parution, le registre fait foi',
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
    name: 'Décisions de justice',
    what: 'Cour de cassation, cours d’appel, tribunaux : les décisions rendues publiquement, en texte intégral pseudonymisé, avec les filtres officiels.',
    access: 'recherche · lecture · décisions au visa d’un article · question de droit',
    served: true,
  },
  {
    code: 'LEGI',
    name: 'Codes et lois',
    what: '1 856 641 articles de codes et de textes, dans leur rédaction à toute date, avec leur structure et leurs liens.',
    access: 'recherche par mots-clés · lecture d’un texte à une date',
    served: true,
  },
  {
    code: 'CASS · CAPP',
    name: 'Arrêts sélectionnés',
    what: 'La sélection de la Cour de cassation et d’arrêts de cours d’appel à intérêt juridique particulier : 219 804 décisions.',
    access: 'avec la jurisprudence Judilibre',
    served: true,
  },
  {
    code: 'BODACC',
    name: 'Annonces légales',
    what: '51 945 608 annonces depuis 2008 : ventes et cessions, immatriculations, modifications, radiations, dépôts des comptes, procédures collectives, rétablissement personnel.',
    access: 'recherche · annonce · historique d’un SIREN · procédures par nature de jugement · rétablissement personnel',
    served: true,
  },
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
    a: 'Ce sont les mêmes données : les archives ouvertes que la DILA publie pour Légifrance, la base Judilibre de la Cour de cassation et l’API ouverte du BODACC. La différence est l’usage : Légifrance est un site à consulter, ce serveur est une source que votre assistant lit lui-même. Le texte fait foi dans sa publication officielle ; nous le transportons, nous ne l’éditons pas.',
  },
  {
    q: 'Pourquoi une décision que je sais rendue ne revient-elle pas ?',
    a: 'Trois causes à ne pas confondre. La décision a pu être rendue hors audience publique : la chambre du conseil n’est pas diffusée, ce qui exclut la majorité du contentieux familial devant le juge aux affaires familiales. Elle peut être absente d’une sélection (CASS, CAPP), ce qui ne dit rien de son existence. Enfin, la juridiction a pu rejoindre Judilibre récemment : cours d’appel depuis avril 2022, tribunaux de commerce depuis fin 2024, tribunaux judiciaires et conseils de prud’hommes en matière civile depuis le 30 septembre 2025.',
  },
  {
    q: 'L’assistant ne trouve pas un rétablissement personnel au BODACC : la décision n’a-t-elle pas été publiée ?',
    a: 'Pas forcément. L’open data du BODACC ne contient qu’une faible part des décisions de rétablissement personnel : les greffes des tribunaux judiciaires les y versent rarement. Une absence ne prouve donc pas l’absence de publication ; la date de publication se vérifie auprès du greffe, avec le numéro RG et la date du jugement, ou dans le bulletin (PDF) sur bodacc.fr. Les procédures collectives des entreprises, elles, y sont bien présentes.',
  },
  {
    q: 'Et si une donnée manque ou est fausse ?',
    a: 'Écrivez-nous avec la référence en cause : chaque écart avec la source officielle est un défaut, et il est traité comme tel.',
  },
  {
    q: 'Puis-je réutiliser ces données ?',
    a: 'Ce sont des données publiques, réutilisables sous licence ouverte, à condition de citer la source et de ne pas laisser croire que vous êtes Légifrance. Le relais Judilibre dépend des quotas de l’API officielle.',
  },
];
