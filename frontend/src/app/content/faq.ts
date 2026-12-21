/** Questions fréquentes, par page. Pas de marketing : des réponses. */

export const HOME_FAQ = [
  {
    q: 'Qu’est-ce qu’un serveur MCP, concrètement ?',
    a: 'MCP (Model Context Protocol) est un standard ouvert qui permet à un assistant IA d’utiliser des outils extérieurs. Ce serveur lui en donne sept, pour chercher et lire un texte de Légifrance à une date, chercher et lire des décisions de Judilibre, trouver la jurisprudence sur une question. Vous ne manipulez rien : vous posez votre question, l’assistant choisit l’outil.',
  },
  {
    q: 'Avec quels assistants cela fonctionne-t-il ?',
    a: 'Avec tout assistant compatible MCP qui accepte un serveur par son adresse : Claude (Claude Desktop, Claude Code), ChatGPT, Cursor, Cline, et Claudian, l’assistant intégré à e-actes.app dans Obsidian. Le branchement tient en une adresse.',
  },
  {
    q: 'Mon assistant envoie-t-il mes dossiers à votre serveur ?',
    a: 'Non. Il n’envoie que les paramètres de l’outil : un numéro d’article, un code, une notion, une période. Le serveur ne stocke pas ces recherches et ne transmet aucune donnée personnelle : il ne garde que votre volume d’utilisation. Son code est ouvert, vous pouvez le vérifier. Ce que l’assistant lit de vos dossiers part en revanche chez le fournisseur du modèle d’IA : c’est pourquoi e-actes.app le fait travailler sur une copie anonymisée.',
  },
  {
    q: 'Les réponses sont-elles fiables ?',
    a: 'Les textes viennent des archives ouvertes de la DILA, les décisions de l’API officielle de la Cour de cassation, sans réécriture. Chaque réponse porte sa référence pour que vous puissiez vérifier. Un assistant qui cite n’est pas pour autant un assistant qui vérifie : la vérification reste la vôtre.',
  },
  {
    q: 'Faut-il un compte ?',
    a: 'Oui, un compte e-actes.app, avec sa clé d’accès. Il sert à réguler l’accès au serveur, pas à stocker vos données : aucun dossier ni aucune recherche n’y est associé.',
  },
  {
    q: 'Quel lien avec e-actes.app ?',
    a: 'mcp.e-actes.app est la source juridique d’e-actes.app, le plugin Obsidian pour cabinets d’avocats. Dans e-actes.app, l’assistant critique vos conclusions ou cherche la jurisprudence sur une copie anonymisée du dossier, et lit le droit ici. Vous pouvez aussi utiliser le serveur seul, avec votre assistant habituel.',
  },
] as const;

export const TECH_FAQ = [
  {
    q: 'Comment brancher mon assistant ?',
    a: 'En déclarant l’adresse https://mcp.e-actes.app/mcp dans la configuration des serveurs MCP de votre assistant, avec votre compte e-actes.app. Le guide « Connecter un assistant IA au droit français » donne la marche à suivre.',
  },
  {
    q: 'Y a-t-il une API pour un logiciel ?',
    a: 'Oui : une API au format du contrat Légifrance de PISTE et un relais Judilibre, pour les éditeurs et les développeurs. Les contrats OpenAPI sont publiés ; écrivez-nous pour un accès.',
  },
  {
    q: 'Comment surveillez-vous le service ?',
    a: 'Par des contrôles de santé permanents et une campagne qui rejoue chaque jour des appels réels sur la production.',
  },
] as const;
