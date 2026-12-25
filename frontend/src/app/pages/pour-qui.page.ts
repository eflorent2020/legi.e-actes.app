import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList, type FaqItem } from '../ui/blocks';
import { mailHref } from '../ui/link';
import { AUDIENCES, USE_CASES } from '../content/audiences';
import { PLANS } from '../content/plans';
import { SOURCE_FAQ } from '../content/sources';
import { HOME_FAQ, TECH_FAQ } from '../content/faq';
import { ROUTES, SITE_URL } from '../content/routes';

/** Prochaine étape proposée à chaque profil — page et ancre où la promesse est tenue aujourd’hui. */
const NEXT_STEP: Record<string, { to: string; fragment: string; label: string }> = {
  avocats: { to: ROUTES.fonctionnalites, fragment: 'mcp', label: 'Ce que l’assistant peut lire' },
  juristes: { to: ROUTES.sources, fragment: 'legi', label: 'Suivre une rédaction dans le temps' },
  etudiants: { to: ROUTES.sources, fragment: 'judilibre', label: 'La jurisprudence disponible' },
  developpeurs: { to: ROUTES.sources, fragment: 'corpora-h', label: 'Les sources, corpus par corpus' },
};

/** Lien d’une carte d’offre : courriel pré-rempli, offre rappelée en objet. */
interface VolumeLink {
  href: string;
  label: string;
}

/** Trois paliers de consommation, adossés aux offres existantes de `content/plans.ts`. */
const VOLUMES = [
  {
    planId: 'decouverte',
    icon: 'book-open',
    situation: 'Vous essayez, vous étudiez',
    text: 'Quelques questions par semaine, un mémoire, un cours : trois mois pour juger sur vos propres dossiers.',
  },
  {
    planId: 'cabinet',
    icon: 'briefcase',
    situation: 'Vous citez tous les jours',
    text: 'L’assistant devient un outil de travail du cabinet : un accès prioritaire, un quota confortable et une assistance qui répond.',
  },
  {
    planId: 'integrale',
    icon: 'layers',
    situation: 'Vous voulez tout l’équipement',
    text: 'Le serveur MCP, l’application alex-app.fr pour Obsidian et l’OCR : le cabinet complet, dans un seul abonnement.',
  },
] as const;

/** Questions réutilisées depuis les autres pages — rien de rédigé ici. */
const FAQ_POOL: FaqItem[] = [...SOURCE_FAQ, ...HOME_FAQ, ...TECH_FAQ];
const FAQ_PICKS = [
  'Mon assistant envoie-t-il mes dossiers à votre serveur ?',
  'Avec quels assistants cela fonctionne-t-il ?',
  'Est-ce la même chose que Légifrance ?',
  'Faut-il un compte ?',
];

export const routeMeta: RouteMeta = {
  title: 'Pour qui ? · Avocats, juristes, étudiants, éditeurs — mcp.alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Avocats, juristes d’entreprise, étudiants, éditeurs : ce qu’un assistant IA branché sur le droit à la source change à votre travail, et l’offre conseillée.',
    },
    { property: 'og:title', content: 'Pour qui ? — mcp.alex-app.fr' },
    {
      property: 'og:description',
      content:
        'Critiquer des conclusions, répondre en interne, commenter un arrêt, brancher un logiciel : un assistant qui lit le droit avant de répondre.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: `${SITE_URL}${ROUTES.pourQui}` },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'ItemList',
    name: 'Profils desservis par mcp.alex-app.fr',
    url: `${SITE_URL}${ROUTES.pourQui}`,
    numberOfItems: AUDIENCES.length,
    itemListElement: AUDIENCES.map((audience, position) => ({
      '@type': 'ListItem',
      position: position + 1,
      name: audience.label,
      url: `${SITE_URL}${ROUTES.pourQui}#${audience.id}`,
    })),
  },
};

@Component({
  selector: 'page-pour-qui',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero, SectionHead, FaqList],
  styles: `
    .persona[id] {
      scroll-margin-top: calc(var(--header-h) + 1.5rem);
    }
    .persona > div:first-child h3 {
      margin-block: 0.4rem 0.7rem;
    }
    .nextstep {
      display: grid;
      gap: 0.35rem;
      margin-block-start: 1.5rem;
      padding-block-start: 1rem;
      border-top: 1px solid var(--line);
      font-size: var(--fs-200);
      color: var(--ink-3);
    }
    .volumes .card h3 {
      font-size: var(--fs-500);
    }
    .volumes .price {
      font-family: var(--font-display);
      font-size: 1.35rem;
      font-weight: 600;
      letter-spacing: -0.02em;
      color: var(--brand-strong);
    }
  `,
  template: `
    <alex-mcp-page-hero
      crumb="Pour qui ?"
      eyebrow="Pour qui ?"
      title="Un assistant qui lit le droit, pour chaque métier du droit"
      lede="L’article à sa date, la décision qui l’applique, la référence qui permet de vérifier : ce que votre assistant va chercher pour vous, selon votre pratique."
      [chips]="chips"
    >
      <a class="btn btn--primary" [routerLink]="ROUTES.tarifs">Comparer les offres</a>
      <a class="btn btn--secondary" [href]="caseHref">Parler de votre cas</a>
    </alex-mcp-page-hero>

    <!-- Profils ------------------------------------------------------------->
    <section class="section" aria-label="Profils">
      <div class="wrap">
        <alex-mcp-section-head
          eyebrow="Quatre profils"
          title="Où vous vous reconnaissez"
          text="À droite, les trois tâches que chaque profil confie en premier à son assistant."
        />

        <div class="tabs" role="tablist" aria-label="Choisir un profil">
          @for (a of audiences; track a.id) {
            <button
              type="button"
              role="tab"
              [id]="'tab-' + a.id"
              [class.is-active]="active() === a.id"
              [attr.aria-selected]="active() === a.id"
              [attr.aria-controls]="a.id"
              (click)="active.set(a.id)"
            >
              <alex-mcp-icon [name]="a.icon" [size]="16" />
              {{ a.label }}
            </button>
          }
        </div>

        @for (a of audiences; track a.id) {
          @if (active() === a.id) {
            <article class="persona" [id]="a.id" role="tabpanel" [attr.aria-labelledby]="'tab-' + a.id">
              <div>
                <span class="card__icon">
                  <alex-mcp-icon [name]="a.icon" [size]="22" />
                </span>
                <p class="eyebrow">{{ a.label }}</p>
                <h3>{{ a.title }}</h3>
                <p class="muted">{{ a.need }}</p>

                <ul class="chips" style="margin-top:1.25rem">
                  @for (u of a.uses; track u) {
                    <li><span class="chip">{{ u }}</span></li>
                  }
                </ul>

                <div class="cluster" style="margin-top:1.5rem">
                  <a class="btn btn--primary" [routerLink]="ROUTES.tarifs">
                    Offre conseillée : {{ a.plan }}
                    <alex-mcp-icon name="arrow-right" [size]="16" />
                  </a>
                  <a class="btn btn--secondary" [href]="caseHref">Parler de votre cas</a>
                </div>

                <p class="nextstep">
                  <span>À lire ensuite</span>
                  <a class="textlink" [routerLink]="nextStep(a.id).to" [fragment]="nextStep(a.id).fragment">
                    {{ nextStep(a.id).label }}
                    <alex-mcp-icon name="arrow-right" [size]="15" />
                  </a>
                </p>
              </div>

              <ul class="persona__jobs">
                @for (job of a.jobs; track job.title) {
                  <li>
                    <h4>{{ job.title }}</h4>
                    <p>{{ job.text }}</p>
                  </li>
                }
              </ul>
            </article>
          }
        }
      </div>
    </section>

    <!-- Cas d'usage --------------------------------------------------------->
    <section class="band section" aria-label="Cas d’usage">
      <div class="wrap">
        <alex-mcp-section-head
          eyebrow="Cas d’usage"
          title="Ce qu’on demande vraiment à l’assistant"
          text="Quatre situations courantes, et ce que l’assistant va lire pour y répondre."
        />
        <div class="grid grid--4">
          @for (u of useCases; track u.title) {
            <article class="card">
              <span class="card__icon">
                <alex-mcp-icon [name]="u.icon" [size]="21" />
              </span>
              <h4>{{ u.title }}</h4>
              <p>{{ u.text }}</p>
            </article>
          }
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.ressources">
            Les guides, pas à pas
            <alex-mcp-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Volume --------------------------------------------------------------->
    <section class="section volumes" aria-label="Quelle offre selon votre volume">
      <div class="wrap">
        <alex-mcp-section-head
          eyebrow="Volume"
          title="Quelle offre, selon votre usage"
          text="Trois offres suffisent. Leurs limites et leur facturation sont sur la page Tarifs."
        />
        <div class="grid grid--3">
          @for (v of volumes; track v.planId) {
            <article class="card">
              <span class="card__icon">
                <alex-mcp-icon [name]="v.icon" [size]="21" />
              </span>
              <p class="card__meta mono">{{ v.name }}</p>
              <h3>{{ v.situation }}</h3>
              <p>{{ v.text }}</p>

              <ul class="card__list">
                @for (point of v.points; track point) {
                  <li>
                    <alex-mcp-icon name="check" [size]="16" />
                    <span>{{ point }}</span>
                  </li>
                }
              </ul>

              <div class="card__foot">
                <span>
                  <span class="price">{{ v.price }}</span>
                  <span class="card__meta" style="display:block">{{ v.note }}</span>
                </span>
                <a
                  class="textlink"
                  [href]="v.link.href"
                >
                  {{ v.link.label }}
                  <alex-mcp-icon name="arrow-right" [size]="15" />
                </a>
              </div>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Questions ------------------------------------------------------------>
    <section class="section section--tight" aria-label="Questions">
      <div class="wrap wrap--narrow">
        <alex-mcp-section-head eyebrow="Questions" title="Avant de choisir votre offre" />
        <alex-mcp-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final ---------------------------------------------------------->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Passons à votre cas</p>
            <h2>Essayez sur une question de votre pratique.</h2>
            <p class="lede" style="margin-top:0.75rem">
              Un article à la date qui vous intéresse, les décisions qui l’appliquent, la référence à citer :
              écrivez-nous, nous ouvrons votre accès et vous aidons à brancher votre assistant.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="writeHref">Nous écrire</a>
            <a class="btn btn--onDark btn--lg" [routerLink]="ROUTES.tarifs">Voir les tarifs</a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class PourQuiPage {
  protected readonly ROUTES = ROUTES;
  protected readonly audiences = AUDIENCES;
  protected readonly useCases = USE_CASES;

  protected readonly caseHref = mailHref('mcp.alex-app.fr — Parler de votre cas');
  protected readonly writeHref = mailHref('mcp.alex-app.fr — Nous écrire');

  protected readonly chips = [
    'Légifrance et Judilibre',
    'versions à date',
    'références vérifiables',
    'avec ou sans alex-app.fr',
  ];

  private readonly activatedRoute = inject(ActivatedRoute);

  /** Onglet ouvert : celui que la page d’accueil a désigné par l’ancre, sinon le premier. */
  protected readonly active = signal<string>(
    AUDIENCES.find((audience) => audience.id === this.activatedRoute.snapshot.fragment)?.id ??
      AUDIENCES[0].id,
  );

  /** L’ancre demandée par la page d’accueil (`/pour-qui#avocats`) ouvre l’onglet correspondant. */
  protected nextStep(id: string): { to: string; fragment: string; label: string } {
    return NEXT_STEP[id] ?? NEXT_STEP['avocats'];
  }

  protected readonly faq = FAQ_PICKS.map((question) =>
    FAQ_POOL.find((item) => item.q === question),
  ).filter((item): item is FaqItem => item !== undefined);

  protected readonly volumes = VOLUMES.map((volume) => {
    const plan = PLANS.find((candidate) => candidate.id === volume.planId);
    if (!plan) {
      throw new Error(`palier sans offre correspondante : ${volume.planId} — voir content/plans.ts`);
    }
    const monthly = plan.monthly;
    const label = plan.cta.label;
    const link: VolumeLink = {
      href: mailHref(`mcp.alex-app.fr — ${label} · offre ${plan.name}`),
      label,
    };
    return {
      ...volume,
      name: plan.name,
      price: monthly === null || monthly === undefined ? 'Sur devis' : monthly === 0 ? 'Gratuit' : `${monthly} €`,
      note: plan.priceNote,
      points: plan.includes.slice(0, 3),
      link,
    };
  });
}
