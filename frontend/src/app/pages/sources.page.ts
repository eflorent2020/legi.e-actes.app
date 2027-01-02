import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList } from '../ui/blocks';
import { StatsStore } from '../ui/stats';
import { mailHref } from '../ui/link';
import { CORPORA_NEXT, DATASETS, SOURCE_FAQ } from '../content/sources';
import { ROUTES, SITE_URL } from '../content/routes';

/** Icône de fiche, par identifiant de fond (les données ne portent pas d’icône). */
const SOURCE_ICONS: Record<string, string> = {
  legi: 'book',
  cass: 'seal',
  capp: 'landmark',
  judilibre: 'refresh',
  bodacc: 'briefcase',
};

export const routeMeta: RouteMeta = {
  title: 'Sources juridiques · DILA, Cour de cassation, JUDILIBRE, BODACC — mcp.alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Ce que votre assistant peut lire : les codes et lois de Légifrance à toute date, la jurisprudence de Judilibre, les arrêts sélectionnés par la Cour de cassation et les annonces légales du BODACC. Couverture, mise à jour et limites de chaque source.',
    },
    { property: 'og:title', content: 'Sources juridiques — mcp.alex-app.fr' },
    {
      property: 'og:description',
      content:
        'Légifrance, Judilibre et le BODACC, sans réécriture : ce que chaque source contient, ce qu’elle ne contient pas, et ce que vaut un silence de l’assistant.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: `${SITE_URL}${ROUTES.sources}` },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'ItemList',
    name: 'Sources juridiques servies par mcp.alex-app.fr',
    url: `${SITE_URL}${ROUTES.sources}`,
    numberOfItems: DATASETS.length,
    itemListElement: DATASETS.map((dataset, position) => ({
      '@type': 'ListItem',
      position: position + 1,
      item: {
        '@type': 'Dataset',
        name: dataset.name,
        description: dataset.role,
        url: `${SITE_URL}${ROUTES.sources}#${dataset.id}`,
        isAccessibleForFree: true,
      },
    })),
  },
};

@Component({
  selector: 'page-sources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero, SectionHead, FaqList],
  styles: `
    .figs {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 1rem 1.25rem;
      list-style: none;
      padding: 0;
      margin-block-start: 0.9rem;
    }
    .figs b {
      display: block;
      font-family: var(--font-display);
      font-size: 1.55rem;
      font-weight: 600;
      letter-spacing: -0.02em;
      line-height: 1.1;
      color: var(--brand-strong);
    }
    .figs span {
      font-size: var(--fs-200);
      color: var(--ink-3);
    }
    .figs li {
      border-top: 1px solid var(--line);
      padding-block-start: 0.6rem;
    }
    .subhead {
      margin-block: 1.6rem 0.6rem;
    }
    .feature .kv {
      margin-block-start: 1.4rem;
    }
    .hint {
      display: block;
      font-size: var(--fs-100);
      font-weight: 500;
      letter-spacing: 0;
      text-transform: none;
      color: var(--ink-3);
      margin-block-start: 0.15rem;
    }
    /* Les fiches se suivent en une colonne : sans respiration, elles se collent. */
    .feature--stack {
      margin-block-end: clamp(2.5rem, 5vw, 4rem);
    }

    .feature--stack:last-of-type {
      margin-block-end: 0;
    }

    /* Les chiffres, autrefois serrés dans une demi-colonne, se placent en rangée. */
    .feature--stack .figs {
      grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
    }

    /* La carte des chiffres reprend la largeur de lecture du texte, pas celle de la page. */
    .feature--stack .feature__aside .card {
      max-inline-size: var(--wrap-text);
    }
  `,
  template: `
    <alex-mcp-page-hero
      crumb="Sources juridiques"
      eyebrow="Sources juridiques"
      title="D’où viennent les textes, les décisions et les annonces"
      lede="Les textes consolidés de Légifrance, deux sélections d’arrêts et les annonces légales du BODACC, publiés par la Direction de l’information légale et administrative (DILA), et la base Judilibre de la Cour de cassation. Nous ne réécrivons rien : voici ce que chaque source contient, et ce qu’elle ne contient pas."
      [chips]="chips"
    >
    </alex-mcp-page-hero>

    <!-- Inventaire ----------------------------------------------------------->
    <section class="section" id="corpora-h" aria-label="Inventaire des corpus">
      <div class="wrap">
        <div class="table-wrap">
          <table class="compare">
            <caption class="visually-hidden">
              Sources servies aujourd’hui et sources prochainement disponibles
            </caption>
            <thead>
              <tr>
                <th scope="col">Corpus</th>
                <th scope="col">Ce que ça contient</th>
                <th scope="col">Comment on l’atteint</th>
              </tr>
            </thead>
            <tbody>
              <tr class="compare__group">
                <th colspan="3" scope="colgroup">Sources disponibles</th>
              </tr>
              @for (corpus of served(); track corpus.code) {
                <tr>
                  <th scope="row">
                    {{ corpus.code }}
                    <span class="cell-hint">{{ corpus.name }}</span>
                  </th>
                  <td>{{ corpus.what }}</td>
                  <td class="access">{{ corpus.access }}</td>
                </tr>
              }
              <tr class="compare__group">
                <th colspan="3" scope="colgroup">Prochainement depuis Légifrance</th>
              </tr>
              @for (corpus of declaredNext; track corpus.code) {
                <tr>
                  <th scope="row">
                    {{ corpus.code }}
                    <span class="cell-hint">{{ corpus.name }}</span>
                  </th>
                  <td>{{ corpus.what }}</td>
                  <td class="access access--wait">{{ corpus.access }}</td>
                </tr>
              }
              <tr class="compare__group">
                <th colspan="3" scope="colgroup">Autres sources publiques, à venir</th>
              </tr>
              @for (corpus of openNext; track corpus.code) {
                <tr>
                  <th scope="row">
                    {{ corpus.code }}
                    <span class="cell-hint">{{ corpus.name }}</span>
                  </th>
                  <td>{{ corpus.what }}</td>
                  <td class="access access--wait">{{ corpus.access }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </div>
    </section>

    <!-- Une fiche par fond ---------------------------------------------------->
    <section class="band section" aria-label="Détail des fonds">
      <div class="wrap">

        @for (d of sources(); track d.id) {
          <!-- Une colonne : le texte du fond, puis ses chiffres. -->
          <article class="feature feature--stack" [id]="d.id">
            <div>
              <p class="eyebrow">{{ d.code }}</p>
              <h2 class="feature__title">{{ d.name }}</h2>
              <p class="muted">{{ d.role }}</p>

              <dl class="kv">
                <dt>Origine</dt>
                <dd class="mono">{{ d.origin }}</dd>
                <dt>Actualisation</dt>
                <dd>{{ d.update }}</dd>
              </dl>

              @if (d.coverage?.length) {
                <h3 class="subhead">Ouverture par juridiction</h3>
                <dl class="kv kv--coverage">
                  @for (c of d.coverage; track c.where) {
                    <dt>{{ c.where }}</dt>
                    <dd>{{ c.since }}</dd>
                  }
                </dl>
              }

              <h3 class="subhead">Ce qu’il contient</h3>
              <ul class="ticks">
                @for (c of d.contains; track c) {
                  <li>
                    <alex-mcp-icon name="check" [size]="18" />
                    <span>{{ c }}</span>
                  </li>
                }
              </ul>

              <h3 class="subhead">Ce qu’il ne contient pas</h3>
              <ul class="ticks ticks--cross">
                @for (m of d.missing; track m) {
                  <li>
                    <alex-mcp-icon name="cross" [size]="18" />
                    <span>{{ m }}</span>
                  </li>
                }
              </ul>
            </div>

            <div class="feature__aside">
              <div class="card">
                <p class="card__meta">Le fond en chiffres</p>
                <ul class="figs">
                  @for (v of d.volume; track v.label) {
                    <li>
                      <b>{{ v.value }}</b>
                      <span>{{ v.label }}</span>
                    </li>
                  }
                </ul>
              </div>

            </div>
          </article>
        }
      </div>
    </section>

    <section class="section" aria-label="Sélection éditoriale et open data judiciaire">
      <div class="wrap">
        <alex-mcp-section-head
          eyebrow="Jurisprudence"
          title="Une sélection d’un côté, l’open data de l’autre"
          text="Une décision absente d’une sélection n’est pas une décision inexistante, et l’open data judiciaire est encore en cours de déploiement. Savoir où l’assistant a cherché, c’est savoir ce que vaut son silence."
        />

        <div class="grid grid--2">
          <article class="card card--flat">
            <p class="eyebrow">Sélection éditoriale</p>
            <h3 class="feature__title">CASS et CAPP, triés par le SDER</h3>
            <ul class="ticks" style="margin-top:1.1rem">
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span><strong>CASS</strong> — uniquement les arrêts de la Cour de cassation jugés les plus importants, publiés au Bulletin.</span>
              </li>
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span>Les arrêts non publiés mais retenus par la Cour allaient dans une base distincte, <strong>INCA</strong>, qui n’est pas un fond ouvert.</span>
              </li>
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span><strong>CAPP</strong> — une sélection restreinte d’arrêts de cours d’appel présentant un intérêt juridique particulier.</span>
              </li>
              <li>
                <alex-mcp-icon name="check" [size]="18" />
                <span>La DILA diffuse ces deux fonds sur Légifrance ; le tri lui vient de la Cour.</span>
              </li>
            </ul>
          </article>

          <article class="card card--flat">
            <p class="eyebrow">Open data</p>
            <h3 class="feature__title">JUDILIBRE, gérée par la Cour depuis 2021</h3>
            <dl class="kv" style="margin-top:1.1rem">
              <dt>Cour de cassation</dt>
              <dd>Tous les arrêts, publiés et inédits, depuis 1947.</dd>
              <dt>Cours d’appel</dt>
              <dd>Décisions civiles, sociales et commerciales diffusées depuis avril 2022.</dd>
              <dt>Tribunaux de commerce</dt>
              <dd>Et tribunaux des activités économiques, intégrés depuis fin 2024.</dd>
              <dt>Tribunaux judiciaires et conseils de prud’hommes</dt>
              <dd>Matière civile généralisée au 30 septembre 2025.</dd>
            </dl>
          </article>
        </div>

      </div>
    </section>

    <!-- FAQ ------------------------------------------------------------------->
    <section class="band section" aria-label="Questions sur les sources">
      <div class="wrap wrap--narrow">
        <alex-mcp-section-head
          eyebrow="Questions"
          title="Ce qu’on nous demande sur les sources"
        />
        <alex-mcp-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final --------------------------------------------------------->
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Après les sources</p>
            <h2>Vérifiez sur votre propre cas.</h2>
            <p class="lede" style="margin-top:0.75rem">
              Demandez à votre assistant un article à la date qui vous intéresse et les décisions qui
              l’appliquent, puis contrôlez les références qu’il vous donne.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="writeHref">Nous écrire</a>
            <a class="btn btn--onDark btn--lg" [routerLink]="ROUTES.fonctionnalites">
              Le serveur MCP
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class SourcesPage {
  private readonly statsStore = inject(StatsStore);
  protected readonly ROUTES = ROUTES;
  protected readonly writeHref = mailHref('mcp.alex-app.fr — Nous écrire');

  protected readonly chips = [
    'Légifrance',
    'Judilibre',
    'BODACC',
    'licence ouverte',
    'mise à jour quotidienne',
  ];

  protected readonly sources = computed(() =>
    this.statsStore.datasets().map((dataset) => ({
      ...dataset,
      icon: SOURCE_ICONS[dataset.id] ?? 'database',
    })),
  );

  /** L’inventaire ligne par ligne : ce qui répond aujourd’hui, ce qui est en attente. */
  protected readonly served = this.statsStore.corporaServed;
  /** Corpus à venir : déclaré au contrat (donc 501), ou source publique à brancher. */
  protected readonly declaredNext = CORPORA_NEXT.filter((corpus) => corpus.declared);
  protected readonly openNext = CORPORA_NEXT.filter((corpus) => !corpus.declared);
  protected readonly faq = SOURCE_FAQ;



}
