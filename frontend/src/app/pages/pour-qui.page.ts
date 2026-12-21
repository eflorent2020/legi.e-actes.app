import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList, type FaqItem } from '../ui/blocks';
import { AUDIENCES, USE_CASES } from '../content/audiences';
import { PLANS } from '../content/plans';
import { SOURCE_FAQ } from '../content/sources';
import { HOME_FAQ, TECH_FAQ } from '../content/faq';
import { ROUTES, SITE_URL } from '../content/routes';

/** Prochaine étape proposée à chaque profil — page et ancre où la promesse est tenue aujourd’hui. */
const NEXT_STEP: Record<string, { to: string; fragment: string; label: string }> = {
  avocats: { to: ROUTES.sources, fragment: 'judilibre', label: 'Les décisions qui appliquent un texte' },
  juristes: { to: ROUTES.sources, fragment: 'legi', label: 'Suivre une rédaction dans le temps' },
  etudiants: { to: ROUTES.sources, fragment: 'legi', label: 'Lire un texte consolidé' },
  developpeurs: { to: ROUTES.sources, fragment: 'corpora-h', label: 'Ce que l’API sert, corpus par corpus' },
  ia: { to: ROUTES.fonctionnalites, fragment: 'mcp', label: 'Configurer un assistant' },
};

/** Lien d’une carte d’offre : ancre interne ou formulaire filtré. */
interface VolumeLink {
  to: string;
  fragment?: string;
  query?: Record<string, string>;
  label: string;
}

/** Trois paliers de consommation, adossés aux offres existantes de `content/plans.ts`. */
const VOLUMES = [
  {
    planId: 'decouverte',
    icon: 'book-open',
    situation: 'Vous lisez, vous citez, vous apprenez',
    text: 'Un mémoire, un cours, un projet personnel, ou les premières requêtes d’un produit en construction. Rien à demander : l’API répond.',
  },
  {
    planId: 'cabinet',
    icon: 'briefcase',
    situation: 'Vous citez tous les jours, seul ou à deux',
    text: 'La lecture devient un outil de travail : il faut une clé nominative, une file prioritaire sur JUDILIBRE et l’alerte quand un texte suivi change.',
  },
] as const;

/** Questions réutilisées depuis les autres pages — rien de rédigé ici. */
const FAQ_POOL: FaqItem[] = [...SOURCE_FAQ, ...HOME_FAQ, ...TECH_FAQ];
const FAQ_PICKS = [
  'Faut-il un compte pour appeler l’API ?',
  'Est-ce la même chose que Légifrance ?',
  'Quels langages et quels clients sont documentés ?',
  'Que deviennent les décisions quand elles sont retirées de JUDILIBRE ?',
];

export const routeMeta: RouteMeta = {
  title: 'Pour qui ? · Avocats, juristes, étudiants, développeurs, assistants IA — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Ce que chaque profil cherche dans le droit français et ce que le service lui apporte : avocats, juristes d’entreprise, étudiants et enseignants, développeurs de LegalTech, assistants IA — avec l’offre conseillée.',
    },
    { property: 'og:title', content: 'Pour qui ? — mcp.e-actes.app' },
    {
      property: 'og:description',
      content:
        'Vérifier avant de plaider, surveiller un périmètre, travailler sur le texte, brancher un produit, faire citer un assistant : cinq usages de la même source officielle.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: `${SITE_URL}${ROUTES.pourQui}` },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'ItemList',
    name: 'Profils desservis par mcp.e-actes.app',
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
    <legi-page-hero
      crumb="Pour qui ?"
      eyebrow="Pour qui ?"
      title="Chaque métier a sa question, la source reste la même"
      lede="Le service sert la donnée officielle dans le format que votre outil attend : l’article à sa date, la décision qui l’applique, l’identifiant qui permet de vérifier. Choisissez un profil — ce qu’il cherche, ce qu’il obtient, l’offre conseillée."
      [chips]="chips"
    >
      <a class="btn btn--primary" [routerLink]="ROUTES.tarifs">Comparer les offres</a>
      <a class="btn btn--secondary" [routerLink]="ROUTES.contact">Parler de votre cas</a>
    </legi-page-hero>

    <!-- Profils ------------------------------------------------------------->
    <section class="section" aria-label="Profils">
      <div class="wrap">
        <legi-section-head
          eyebrow="Cinq profils"
          title="Où vous vous reconnaissez"
          text="Le vocabulaire change d’un métier à l’autre. La donnée, non. Les trois tâches listées à droite sont celles que chaque profil nous demande en premier."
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
              <legi-icon [name]="a.icon" [size]="16" />
              {{ a.label }}
            </button>
          }
        </div>

        @for (a of audiences; track a.id) {
          @if (active() === a.id) {
            <article class="persona" [id]="a.id" role="tabpanel" [attr.aria-labelledby]="'tab-' + a.id">
              <div>
                <span class="card__icon">
                  <legi-icon [name]="a.icon" [size]="22" />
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
                    <legi-icon name="arrow-right" [size]="16" />
                  </a>
                  <a class="btn btn--secondary" [routerLink]="ROUTES.contact">Voir sur votre cas</a>
                </div>

                <p class="nextstep">
                  <span>À lire ensuite</span>
                  <a class="textlink" [routerLink]="nextStep(a.id).to" [fragment]="nextStep(a.id).fragment">
                    {{ nextStep(a.id).label }}
                    <legi-icon name="arrow-right" [size]="15" />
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
        <legi-section-head
          eyebrow="Cas d’usage"
          title="Comment la source arrive vraiment"
          text="Quatre façons dont l’API est appelée, écrites telles qu’elles se présentent — pas des scénarios inventés pour la vitrine."
        />
        <div class="grid grid--4">
          @for (u of useCases; track u.title) {
            <article class="card">
              <span class="card__icon">
                <legi-icon [name]="u.icon" [size]="21" />
              </span>
              <h4>{{ u.title }}</h4>
              <p>{{ u.text }}</p>
            </article>
          }
        </div>
        <p style="margin-top:2rem">
          <a class="textlink" [routerLink]="ROUTES.ressources">
            Les guides, pas à pas, sur ces cas d’usage
            <legi-icon name="arrow-right" [size]="16" />
          </a>
        </p>
      </div>
    </section>

    <!-- Volume --------------------------------------------------------------->
    <section class="section volumes" aria-label="Quelle offre selon votre volume">
      <div class="wrap">
        <legi-section-head
          eyebrow="Volume"
          title="Ce qu’il vous faut, selon combien vous appelez"
          text="Deux paliers suffisent pour se situer. Les offres, leurs limites et leur facturation tiennent sur la page Tarifs."
        />
        <div class="grid grid--2">
          @for (v of volumes; track v.planId) {
            <article class="card">
              <span class="card__icon">
                <legi-icon [name]="v.icon" [size]="21" />
              </span>
              <p class="card__meta mono">{{ v.name }}</p>
              <h3>{{ v.situation }}</h3>
              <p>{{ v.text }}</p>

              <ul class="card__list">
                @for (point of v.points; track point) {
                  <li>
                    <legi-icon name="check" [size]="16" />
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
                  [routerLink]="v.link.to"
                  [fragment]="v.link.fragment"
                  [queryParams]="v.link.query"
                >
                  {{ v.link.label }}
                  <legi-icon name="arrow-right" [size]="15" />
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
        <legi-section-head eyebrow="Questions" title="Avant de choisir votre offre" />
        <legi-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final ---------------------------------------------------------->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Passons à votre cas</p>
            <h2>Dites-nous ce que vous cherchez, nous le cherchons avec vous.</h2>
            <p class="lede" style="margin-top:0.75rem">
              Écrivez-nous à propos de vos propres textes : un article à la date qui vous intéresse, les
              décisions qui l’appliquent, la référence à citer — et, si vous codez, le branchement de votre
              outil ou de votre assistant.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.contact">Nous écrire</a>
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

  protected readonly chips = [
    'données DILA et JUDILIBRE',
    'sans compte pour débuter',
    'versions à date',
    'serveur MCP public',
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
    const link: VolumeLink =
      volume.planId === 'decouverte'
        ? { to: ROUTES.sources, fragment: 'corpora-h', label: 'Tester l’API' }
        : { to: ROUTES.contact, query: { s: 'autre', plan: volume.planId }, label: 'Réserver mon accès' };
    return {
      ...volume,
      name: plan.name,
      price: monthly === null || monthly === undefined ? 'Sur devis' : monthly === 0 ? 'Gratuit' : `${monthly} €`,
      note: monthly === 0 ? 'usage non commercial' : plan.priceNote,
      points: plan.includes.slice(0, 3),
      link,
    };
  });
}
