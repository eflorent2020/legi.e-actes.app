import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { SectionHead, MiniCard } from '../ui/section';
import { FaqList, PlanCard } from '../ui/blocks';
import { ConsoleMock } from '../ui/console-mock';
import { CodeBlock } from '../ui/code-block';
import { ApiStatus } from '../ui/api-status';
import { StatsStore } from '../ui/stats';
import { mailHref } from '../ui/link';
import { LINKS, PILLARS, SITE } from '../content/site';
import { HOME_PREVIEW } from '../content/features';
import { AUDIENCES } from '../content/audiences';
import { PLANS } from '../content/plans';
import { HOME_FAQ } from '../content/faq';
import { ROUTES, SITE_URL } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Serveur MCP du droit français — Légifrance & Judilibre',
  meta: [
    {
      name: 'description',
      content:
        'Connectez Claude, ChatGPT ou votre assistant IA au droit français : Légifrance et Judilibre à la source, dans leur version applicable, citations vérifiables.',
    },
    { property: 'og:title', content: 'Serveur MCP du droit français — Légifrance & Judilibre' },
    {
      property: 'og:description',
      content:
        'Connectez Claude, ChatGPT ou votre assistant IA au droit français : Légifrance et Judilibre à la source, dans leur version applicable, citations vérifiables.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: 'https://mcp.alex-app.fr/' },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: [
    {
      '@context': 'https://schema.org',
      '@type': 'SoftwareApplication',
      name: 'mcp.alex-app.fr',
      applicationCategory: 'LegalTech',
      operatingSystem: 'Web',
      url: SITE_URL,
      description: SITE.description,
      offers: PLANS.map((plan) => ({
        '@type': 'Offer',
        name: plan.name,
        price: plan.monthly ?? 0,
        priceCurrency: 'EUR',
        category: 'Subscription',
      })),
      featureList: [
        'Serveur MCP pour assistants IA',
        'Codes et lois consolidés, à toute date',
        'Jurisprudence Judilibre',
        'Décisions rendues au visa d’un article',
        'Références vérifiables dans chaque réponse',
      ],
    },
    {
      '@context': 'https://schema.org',
      '@type': 'Organization',
      name: 'alex-app.fr',
      url: LINKS.alex,
      logo: `${LINKS.alex}/brand/icon-512.png`,
      email: LINKS.mail.contact,
      sameAs: [LINKS.code],
    },
    {
      '@context': 'https://schema.org',
      '@type': 'WebSite',
      name: 'mcp.alex-app.fr',
      url: SITE_URL,
      inLanguage: 'fr',
    },
  ],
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
            Votre assistant IA lit le droit <span class="hl">à la source</span>,<br />
            puis il vous répond.
          </h1>

          <p class="lede">
            Branché sur ce serveur, votre assistant va lire l’article dans sa version applicable et les
            décisions qui l’appliquent, avant de vous répondre avec leurs références. Légifrance et
            Judilibre, pour les avocats.
          </p>

          <div class="cluster" style="margin-top:1.75rem">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.fonctionnalites">
              Ce que votre assistant peut lire
              <alex-mcp-icon name="arrow-right" [size]="18" />
            </a>
            <a class="btn btn--secondary btn--lg" [routerLink]="ROUTES.tarifs">
              Voir les offres
            </a>
          </div>

          <ul class="ticks" style="margin-top:2rem">
            <li>
              <alex-mcp-icon name="check" [size]="18" />
              <span><strong>Le texte officiel</strong>, mis à jour chaque jour, sans réécriture.</span>
            </li>
            <li>
              <alex-mcp-icon name="check" [size]="18" />
              <span><strong>Seules des questions de droit sortent</strong> : jamais le contenu de vos dossiers.</span>
            </li>
          </ul>
        </div>

        <alex-mcp-console />
      </div>
    </section>

    <!-- Chiffres ------------------------------------------------------------>
    <section class="band band--ink section--tight" aria-label="Le service en chiffres">
      <div class="wrap">
        <div class="stats">
          @for (n of numbers(); track n.label) {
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
        <alex-mcp-section-head
          eyebrow="Pourquoi le brancher"
          title="Un assistant qui cite de mémoire est un risque professionnel"
          text="Ses connaissances s'arrêtent à une date, mélangent les versions d'un article, et il peut citer avec aplomb un arrêt qui n'existe pas. Le remède n'est pas de lui faire confiance : c'est de lui faire lire la source."
        />
        <div class="grid grid--3">
          @for (pillar of pillars; track pillar.title) {
            <article class="card">
              <span class="card__icon">
                <alex-mcp-icon [name]="pillar.icon" [size]="22" />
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
        <alex-mcp-section-head
          headingId="accueil-fonctionnalites"
          eyebrow="Ce que l'assistant peut faire"
          title="Les recherches d'un collaborateur, en quelques secondes"
          text="Vous posez votre question en français ; l'assistant choisit les sources à lire et vous rend une réponse que vous pouvez vérifier."
        />
        <div class="grid grid--3">
          @for (feature of preview; track feature.title) {
            <alex-mcp-mini-card [feature]="feature" />
          }
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.fonctionnalites">
            Les outils de l’assistant, un par un
            <alex-mcp-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Sources ----------->
    <section class="section" aria-labelledby="accueil-sources">
      <div class="wrap">
        <alex-mcp-section-head
          headingId="accueil-sources"
          eyebrow="Sources"
          title="Deux sources officielles, rien d'autre"
          text="Les archives ouvertes de la Direction de l'information légale et administrative (DILA) pour les textes, la base Judilibre de la Cour de cassation pour la jurisprudence."
        />
        <div class="grid grid--2">
          <article class="card card--accent">
            <span class="card__icon">
              <alex-mcp-icon name="book" [size]="22" />
            </span>
            <h3>Légifrance, les codes et les lois</h3>
            <p>
              Codes, lois, ordonnances, décrets et arrêtés consolidés : {{ articles() }} articles, chacun dans
              toutes ses versions, avec sa place dans le code et ses liens vers les autres textes.
            </p>
            <ul class="chips" style="margin-top:1.1rem">
              <li><span class="chip">versions à date</span></li>
              <li><span class="chip">en vigueur et abrogés</span></li>
              <li><span class="chip">mis à jour chaque jour</span></li>
            </ul>
          </article>

          <article class="card card--accent">
            <span class="card__icon card__icon--accent">
              <alex-mcp-icon name="landmark" [size]="22" />
            </span>
            <h3>Judilibre, les décisions de justice</h3>
            <p>
              Les décisions rendues publiquement par la Cour de cassation, les cours d’appel et les
              tribunaux, en texte intégral pseudonymisé, interrogées en direct avec leurs filtres officiels.
            </p>
            <ul class="chips" style="margin-top:1.1rem">
              <li><span class="chip">chambre, solution, période</span></li>
              <li><span class="chip">publiées au Bulletin</span></li>
              <li><span class="chip">au visa d’un article</span></li>
            </ul>
          </article>
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.sources">
            Ce que chaque source contient, et ce qu’elle ne contient pas
            <alex-mcp-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- MCP ----------->
    <section class="band band--ink section" aria-labelledby="accueil-mcp">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <div>
            <alex-mcp-section-head
              headingId="accueil-mcp"
              eyebrow="Avec alex-app.fr"
              title="Dans votre cabinet, sur un dossier anonymisé"
              text="alex-app.fr, le plugin Obsidian pour cabinets d'avocats, branche son assistant sur ce serveur. L'assistant travaille sur une copie du dossier où chaque nom est remplacé par un jeton, et lit le droit ici."
            />
            <ul class="ticks">
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span>Critique des conclusions : textes vérifiés à la date de l'acte, jurisprudence contraire recherchée.</span>
              </li>
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span>Vers ce serveur ne partent que des références et des questions de droit, jamais un nom.</span>
              </li>
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span>Sans alex-app.fr, le serveur se branche sur tout assistant compatible MCP.</span>
              </li>
            </ul>
            <p style="margin-top:1.75rem">
              <a class="btn btn--onDark" [href]="links.alex" rel="noopener">
                Découvrir alex-app.fr
                <alex-mcp-icon name="external" [size]="16" />
              </a>
            </p>
          </div>

          <div>
            <alex-mcp-code lang="échange" caption="Ce que fait l’assistant, sur la copie anonymisée" [code]="exchange" />
            <alex-mcp-code
              lang="json"
              caption="Sans alex-app.fr : l’adresse à déclarer dans votre assistant"
              [code]="mcpConfig"
            />
          </div>
        </div>
      </div>
    </section>

    <!-- Pour qui -------->
    <section class="section">
      <div class="wrap">
        <alex-mcp-section-head
          eyebrow="Pour qui"
          title="Avocats d'abord, et ceux qui travaillent avec eux"
          text="L'article à sa date, la décision qui l'applique, la référence qui permet de vérifier : chaque métier du droit y trouve sa question."
        />
        <div class="grid grid--4">
          @for (audience of audiences; track audience.id) {
            <a class="card card--link" [routerLink]="ROUTES.pourQui" [fragment]="audience.id">
              <span class="card__icon">
                <alex-mcp-icon [name]="audience.icon" [size]="20" />
              </span>
              <h3>{{ audience.label }}</h3>
              <p>{{ audience.title }}</p>
            </a>
          }
        </div>
      </div>
    </section>

    <!-- Tarifs ------>
    <section class="band section" aria-labelledby="accueil-tarifs">
      <div class="wrap">
        <alex-mcp-section-head
          headingId="accueil-tarifs"
          eyebrow="Tarifs"
          title="Trois mois pour essayer, puis un prix simple"
          text="Un compte gratuit pour juger sur vos propres questions, puis deux offres par utilisateur : Cabinet, et Intégrale avec l’application alex-app.fr et l’OCR."
        />
        <div class="plans">
          @for (plan of plans; track plan.id) {
            <alex-mcp-plan-card [plan]="plan" />
          }
        </div>
        <p style="margin-top:2.25rem">
          <a class="textlink" [routerLink]="ROUTES.tarifs">
            Comparer les offres
            <alex-mcp-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- FAQ ------>
    <section class="section">
      <div class="wrap wrap--narrow">
        <alex-mcp-section-head eyebrow="Questions" title="Ce que demandent les confrères" />
        <alex-mcp-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final ----->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Commencer</p>
            <h2>Posez à votre assistant une question de votre pratique.</h2>
            <p class="lede" style="margin-top:.75rem">
              Nous ouvrons votre accès, vous déclarez une adresse dans votre assistant, et vous vérifiez
              vous-même les références qu’il vous rend.
            </p>
            <p style="margin-top:1.25rem"><alex-mcp-api-status /></p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="accessHref">
              Demander un accès
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class AccueilPage {
  private readonly statsStore = inject(StatsStore);
  protected readonly ROUTES = ROUTES;
  protected readonly accessHref = mailHref('mcp.alex-app.fr — Demander un accès');
  protected readonly numbers = this.statsStore.homeNumbers;
  protected readonly articles = this.statsStore.articles;
  protected readonly pillars = PILLARS;
  protected readonly preview = HOME_PREVIEW;
  protected readonly audiences = AUDIENCES;
  protected readonly plans = PLANS;
  protected readonly faq = HOME_FAQ;

  protected readonly mcpConfig = `{
  "mcpServers": {
    "mcp-alex-app": {
      "type": "http",
      "url": "https://mcp.alex-app.fr/mcp"
    }
  }
}`;

  protected readonly links = LINKS;

  /** Un échange type, dans alex-app.fr : ce que l'assistant lit, ce qui part vers le serveur. */
  protected readonly exchange = `Vous      Critique les conclusions adverses n°2
          du dossier 2026-014.

Lit       la copie anonymisée : CMA_1 c. JDU_1,
          JAF du tribunal judiciaire de Lyon

Demande   article 271 du Code civil,
          version au jour des conclusions
Demande   décisions au visa de l'article 271
Demande   jurisprudence : prestation compensatoire,
          durée du mariage, disparité

Rédige    une note de critique, chaque décision
          citée avec juridiction, date et numéro`;
}
