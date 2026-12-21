import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { SectionHead, MiniCard } from '../ui/section';
import { FaqList, PlanCard } from '../ui/blocks';
import { ConsoleMock } from '../ui/console-mock';
import { CodeBlock } from '../ui/code-block';
import { ApiStatus } from '../ui/api-status';
import { NUMBERS, PILLARS, SITE } from '../content/site';
import { HOME_PREVIEW } from '../content/features';
import { AUDIENCES } from '../content/audiences';
import { PLANS } from '../content/plans';
import { HOME_FAQ } from '../content/faq';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'mcp.e-actes.app · Le droit français à la source — serveur MCP, API Légifrance et JUDILIBRE',
  meta: [
    {
      name: 'description',
      content:
        'Un serveur MCP public à sept outils pour les assistants IA — sans clé ni inscription — et, derrière, une API conforme au contrat Légifrance et un relais JUDILIBRE : codes, lois, jurisprudences et décisions de justice, mis à jour chaque soir.',
    },
    { property: 'og:title', content: 'mcp.e-actes.app · Le droit français à la source' },
    {
      property: 'og:description',
      content:
        'Sept outils MCP pour que Claude, Cursor ou votre agent citent le droit français — et, derrière, les API Légifrance et JUDILIBRE conformes au contrat officiel. Ouvertes, mises à jour chaque soir.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: 'https://mcp.e-actes.app/' },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'SoftwareApplication',
    name: 'mcp.e-actes.app',
    applicationCategory: 'LegalTech',
    operatingSystem: 'Web',
    url: 'https://mcp.e-actes.app',
    description: SITE.description,
    offers: PLANS.map((plan) => ({
      '@type': 'Offer',
      name: plan.name,
      price: plan.monthly ?? 0,
      priceCurrency: 'EUR',
      category: 'Subscription',
    })),
    featureList: [
      'Serveur MCP public — sept outils pour assistants IA',
      'Consultation des codes et lois consolidés',
      'Versions à date',
      'Jurisprudence Judilibre',
      'Contrat OpenAPI Légifrance v2.4.2',
    ],
  },
};

@Component({
  selector: 'page-accueil',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, SectionHead, MiniCard, FaqList, PlanCard, ConsoleMock, CodeBlock, ApiStatus],
  template: `
    <!-- Acquisition ---------------------------------------------------------->
    <section class="hero">
      <div class="wrap">
        <div>
          <h1>
            Le droit français, <span class="hl">à la source</span>,<br />
            dans vos assistants IA.
          </h1>

          <p class="lede">
            Le service sert les données officielles — codes et lois consolidés de Légifrance, jurisprudences de la
            Cour de cassation et des cours d’appel — via un serveur MCP que vos assistants IA comprennent sans
            configuration.
          </p>

          <div class="cluster" style="margin-top:1.75rem">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.tarifs">
              Voir les offres
              <legi-icon name="arrow-right" [size]="18" />
            </a>
            <a class="btn btn--secondary btn--lg" [routerLink]="ROUTES.fonctionnalites">
              Voir le serveur MCP
            </a>
          </div>

          <ul class="ticks" style="margin-top:2rem">
            <li>
              <legi-icon name="check" [size]="18" />
              <span><strong>Données DILA et JUDILIBRE</strong>, importées et relues chaque soir.</span>
            </li>
            <li>
              <legi-icon name="check" [size]="18" />
              <span><strong>Réponses conformes au contrat</strong>, testées contre l’API officielle.</span>
            </li>
          </ul>
        </div>

        <legi-console />
      </div>
    </section>

    <!-- Chiffres ------------------------------------------------------------>
    <section class="band band--ink section--tight" aria-label="Le service en chiffres">
      <div class="wrap">
        <div class="stats">
          @for (n of numbers; track n.value) {
            <div>
              <p class="stat__value">{{ n.value }}</p>
              <p class="stat__label">{{ n.label }}</p>
              <p class="stat__note">{{ n.note }}</p>
            </div>
          }
        </div>
      </div>
    </section>

    <!-- Promesses ----------------------------------------------------------->
    <section class="section">
      <div class="wrap">
        <legi-section-head
          eyebrow="Pourquoi le service"
          title="Une brique de données, pas un site de plus"
          text="Le droit français est déjà publié. Ce qui manque, c'est une façon fiable, rapide et documentée de le faire entrer dans un logiciel — et dans un assistant qui doit citer."
        />
        <div class="grid grid--3">
          @for (pillar of pillars; track pillar.title) {
            <article class="card">
              <span class="card__icon">
                <legi-icon [name]="pillar.icon" [size]="22" />
              </span>
              <h3>{{ pillar.title }}</h3>
              <p>{{ pillar.text }}</p>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Fonctionnalités ----->
    <section class="band section" aria-labelledby="accueil-fonctionnalites">
      <div class="wrap">
        <legi-section-head
          headingId="accueil-fonctionnalites"
          eyebrow="Fonctionnalités"
          title="Ce que le produit fait, concrètement"
          text="Consulter une rédaction à une date, retrouver ce qui l'a fait changer, savoir quelles décisions l'appliquent, et brancher tout cela sur un assistant sans écrire un connecteur."
        />
        <div class="grid grid--3">
          @for (feature of preview; track feature.title) {
            <legi-mini-card [feature]="feature" />
          }
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.fonctionnalites">
            Le serveur MCP et ses sept outils
            <legi-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Sources ----------->
    <section class="section" aria-labelledby="accueil-sources">
      <div class="wrap">
        <legi-section-head
          headingId="accueil-sources"
          eyebrow="Sources juridiques"
          title="Deux bases officielles, un seul point d'entrée"
          text="Tout vient de la publication officielle : les archives ouvertes de la Direction de l'information légale et administrative (DILA) pour le droit écrit, l'API JUDILIBRE de la Cour de cassation pour la jurisprudence."
        />
        <div class="grid grid--2">
          <article class="card card--accent">
            <span class="card__icon">
              <legi-icon name="book" [size]="22" />
            </span>
            <h3>Légifrance — les textes consolidés</h3>
            <p>
              Codes en vigueur et non en vigueur, lois, ordonnances, décrets, textes non normatifs : 1 845 958
              articles avec leurs versions, leur structure et leurs liens, dans le format de la swagger PISTE.
            </p>
            <ul class="chips" style="margin-top:1.1rem">
              <li><span class="chip chip--mono">LEGI</span></li>
              <li><span class="chip chip--mono">consult/*</span></li>
              <li><span class="chip chip--mono">versions à date</span></li>
              <li><span class="chip chip--mono">ELI</span></li>
            </ul>
          </article>

          <article class="card card--accent">
            <span class="card__icon card__icon--accent">
              <legi-icon name="landmark" [size]="22" />
            </span>
            <h3>Judilibre — les décisions de justice</h3>
            <p>
              Cour de cassation et cours d’appel : 219 804 décisions importées, et l’API JUDILIBRE relue en
              direct avec ses filtres officiels — chambre, formation, solution, dates, publication.
            </p>
            <ul class="chips" style="margin-top:1.1rem">
              <li><span class="chip chip--mono">CASS · CAPP</span></li>
              <li><span class="chip chip--mono">/judilibre/search</span></li>
              <li><span class="chip chip--mono">textes appliqués</span></li>
              <li><span class="chip chip--mono">cache 7 j</span></li>
            </ul>
          </article>
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.sources">
            Couverture, fraîcheur, limites de chaque source
            <legi-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- MCP ----------->
    <section class="band band--ink section" aria-labelledby="accueil-mcp">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <div>
            <legi-section-head
              headingId="accueil-mcp"
              eyebrow="Serveur MCP"
              title="Vos assistants répondent avec la référence"
              text="Une URL, aucun jeton. Claude Code, Cursor, Cline ou votre agent interrogent le Code civil et JUDILIBRE, et citent l'identifiant, la date et la chambre."
            />
            <ul class="ticks">
              <li>
                <legi-icon name="check" [size]="18" />
                <span>Sept outils déclarés, des réponses écrites en français pour un modèle.</span>
              </li>
              <li>
                <legi-icon name="check" [size]="18" />
                <span>Les textes longs sont découpés avec un curseur : rien ne tronque sans qu'on le sache.</span>
              </li>
              <li>
                <legi-icon name="check" [size]="18" />
                <span>Une opération non servie répond 501 avec l'outil de replacement — l'agent n'invente pas.</span>
              </li>
            </ul>
            <p style="margin-top:1.75rem">
              <a class="btn btn--onDark" routerLink="/fonctionnalites" fragment="mcp">
                Configurer un assistant
                <legi-icon name="arrow-right" [size]="16" />
              </a>
            </p>
          </div>

          <div>
            <legi-code
              lang="json"
              caption="Fichier .mcp.json — Claude Code, Cursor, Cline"
              [code]="mcpConfig"
            />
            <legi-code lang="bash" caption="Le même service en JSON-RPC" [code]="mcpCall" />
          </div>
        </div>
      </div>
    </section>

    <!-- Pour qui -------->
    <section class="section">
      <div class="wrap">
        <legi-section-head
          eyebrow="Pour qui"
          title="Cinq façons d'utiliser la même source"
          text="Le vocabulaire change, la donnée reste la même : l'article à sa date, la décision qui l'applique, l'identifiant qui permet de vérifier."
        />
        <div class="grid grid--4">
          @for (audience of audiences; track audience.id) {
            <a class="card card--link" [routerLink]="ROUTES.pourQui" [fragment]="audience.id">
              <span class="card__icon">
                <legi-icon [name]="audience.icon" [size]="20" />
              </span>
              <h4>{{ audience.label }}</h4>
              <p>{{ audience.title }}</p>
            </a>
          }
        </div>
      </div>
    </section>

    <!-- Tarifs ------>
    <section class="band section" aria-labelledby="accueil-tarifs">
      <div class="wrap">
        <legi-section-head
          headingId="accueil-tarifs"
          eyebrow="Tarifs"
          title="Gratuit pour lire, payant pour consommer"
          text="La consultation individuelle et l'usage non commercial restent gratuits. Les offres payantes portent sur ce qui coûte vraiment : quota, débit garanti, assistance, instance dédiée."
        />
        <div class="plans">
          @for (plan of plans; track plan.id) {
            <legi-plan-card [plan]="plan" />
          }
        </div>
        <p style="margin-top:2.25rem">
          <a class="textlink" [routerLink]="ROUTES.tarifs">
            Comparer les offres
            <legi-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- FAQ ------>
    <section class="section">
      <div class="wrap wrap--narrow">
        <legi-section-head eyebrow="Questions" title="Ce qu'on nous demande avant d'intégrer" />
        <legi-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final ----->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Passer à l'action</p>
            <h2>Branchez votre outil sur le droit français en dix minutes.</h2>
            <p class="lede" style="margin-top:.75rem">
              Copiez un appel, collez deux lignes de configuration, vérifiez une réponse. Nous sommes derrière
              pour les cas particuliers.
            </p>
            <p style="margin-top:1.25rem"><legi-api-status /></p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.contact">
              Nous écrire
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class AccueilPage {
  protected readonly ROUTES = ROUTES;
  protected readonly numbers = NUMBERS;
  protected readonly pillars = PILLARS;
  protected readonly preview = HOME_PREVIEW;
  protected readonly audiences = AUDIENCES;
  protected readonly plans = PLANS;
  protected readonly faq = HOME_FAQ;

  protected readonly mcpConfig = `{
  "mcpServers": {
    "mcp-e-actes": {
      "type": "http",
      "url": "https://mcp.e-actes.app/mcp"
    }
  }
}`;

  protected readonly mcpCall = `curl -sS -X POST https://mcp.e-actes.app/mcp \\
  -H 'Content-Type: application/json' \\
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call",
       "params":{"name":"legifrance_consulter",
                 "arguments":{"id":"LEGIARTI000032041571"}}}'`;
}
