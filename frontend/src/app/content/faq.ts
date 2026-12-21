/** Questions fréquentes, par page. Pas de marketing : des réponses. */

export const HOME_FAQ = [
  {
    q: 'Faut-il un compte pour appeler l’API ?',
    a: 'Non. Les opérations de consultation, le relais JUDILIBRE et le serveur MCP répondent aujourd’hui sans clé ni jeton. Les comptes arrivent avec les offres payantes ; le code que vous écrivez maintenant restera le bon, il faudra seulement ajouter l’en-tête d’authentification.',
  },
  {
    q: 'Est-ce légal de reprendre les données de Légifrance ?',
    a: 'Les textes que nous servons proviennent des archives ouvertes publiées par la DILA, réutilisables dans les conditions de la licence ouverte Etalab. Le relais JUDILIBRE passe par l’API officielle, avec ses propres conditions : nous demandons les credentials, pas vous.',
  },
  {
    q: 'Comment garantissez-vous que la réponse est juste ?',
    a: 'Deux choses : les données ne sont pas modifiées — elles viennent du fichier de la DILA — et la forme de la réponse est testée contre des réponses enregistrées de l’API officielle, champ par champ, à chaque build. Ce que nous ne servons pas encore répond 501, avec le nom de l’opération.',
  },
  {
    q: 'Que deviennent les décisions quand elles sont retirées de JUDILIBRE ?',
    a: 'Nous ne conservons pas ce que la source retire. Une décision effacée de JUDILIBRE, ou pseudonymisée différemment, cesse d’être servie dès que la source ne la sert plus.',
  },
  {
    q: 'Puis-je auto-héberger le service ?',
    a: 'Oui, sur devis : conteneurs, mêmes contrats, vos données chez vous. Les archives DILA sont publiques, l’import et l’API sont les mêmes briques que celles que nous faisons tourner.',
  },
  {
    q: 'Quelle est la prochaine chose qui arrive ?',
    a: 'La recherche plein-texte Légifrance (opération /search du contrat), les comptes et les clés, puis les alertes de version et les espaces de travail partagés. La page Sources juridiques tient la liste, corpus par corpus : ce qui répond aujourd’hui, et ce qui est en attente.',
  },
] as const;

export const TECH_FAQ = [
  {
    q: 'Quels langages et quels clients sont documentés ?',
    a: 'Le contrat est OpenAPI/Swagger : vous générez un client dans n’importe quel langage. Notre documentation montre curl, JavaScript/TypeScript et la configuration des assistants MCP ; les exemples sont exécutables tels quels.',
  },
  {
    q: 'Y a-t-il CORS pour un appel depuis le navigateur ?',
    a: 'Oui, l’API autorise l’origine du site. Pour un appel direct depuis un poste client, préférez une clé : cela protège votre quota et évite d’exposer un secret dans le navigateur.',
  },
  {
    q: 'Comment surveillez-vous le service ?',
    a: 'Trois niveaux : les healthchecks Docker, /healthz/readiness qui répond UP quand Postgres et Elasticsearch sont prêts, et une campagne de bout en bout qui rejoue les appels réels chaque jour sur la production.',
  },
  {
    q: 'Que veut dire « executionTime » dans les réponses ?',
    a: 'Le temps de traitement côté serveur, en millisecondes, champ prévu par le contrat. Il permet de voir si un ralentissement vient de nous ou de votre réseau.',
  },
] as const;
