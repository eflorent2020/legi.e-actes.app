import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList } from '../ui/blocks';
import { CORPORA_NEXT, CORPORA_SERVED, DATASETS, SOURCE_FAQ } from '../content/sources';
import { ROUTES, SITE_URL } from '../content/routes';

/** Icône de fiche, par identifiant de fond (les données ne portent pas d’icône). */
const SOURCE_ICONS: Record<string, string> = {
  legi: 'book',
  cass: 'seal',
  capp: 'landmark',
  judilibre: 'refresh',
};

/** Étiquette courte des colonnes du tableau de couverture. */
const SOURCE_SHORT: Record<string, string> = {
  legi: 'Légifrance, les textes',
  cass: 'Cassation, la sélection',
  capp: 'Cours d’appel, la sélection',
  judilibre: 'Open data judiciaire',
};

/**
 * Tableau de couverture. Colonnes dans l’ordre de `DATASETS` : JUDILIBRE, LEGI, CASS,
 * CAPP. Les chiffres viennent de `content/sources.ts` et de `docs/DATAMODEL.md`.
 */
interface CoverageRow {
  label: string;
  hint: string;
  values: string[];
}

const COVERAGE: CoverageRow[] = [
  {
    label: 'Logique',
    hint: 'un tri éditorial, ou une visée d’exhaustivité',
    values: [
      'une visée exhaustive : toute décision rendue publiquement, au rythme de l’open data',
      'l’intégralité des textes consolidés publiés par la DILA',
      'une sélection : les arrêts retenus par le SDER pour le Bulletin',
      'une sélection restreinte : les arrêts à intérêt juridique particulier',
    ],
  },
  {
    label: 'Volume',
    hint: 'mesuré sur le dump complet',
    values: [
      'le fond officiel, en direct — pas de copie',
      '1 845 958 articles · 155 512 textes · 249 955 sections',
      '≈ 120 000 décisions · 264 Mo',
      '≈ 100 000 décisions · 292 Mo',
    ],
  },
  {
    label: 'Fraîcheur',
    hint: 'ce qui arrive, et quand',
    values: [
      'à la demande, puis 7 jours de cache',
      'deltas publiés chaque soirée',
      'deltas chaque soirée, fond indépendant',
      'deltas chaque soirée, fond indépendant',
    ],
  },
  {
    label: 'Recherche',
    hint: 'ce que vous pouvez interroger aujourd’hui',
    values: [
      'les 20 paramètres du contrat JUDILIBRE, avec leur taxonomie',
      'structures, tables des matières, identifiants et alias ELI — plein-texte non servi (501)',
      'texte, sommaire, chambre, formation, solution, dates',
      'texte, juridiction, solution, dates, textes appliqués',
    ],
  },
  {
    label: 'Texte intégral',
    hint: 'le corps du document',
    values: [
      'le texte renvoyé par l’API de la Cour',
      'le HTML de la DILA, restitué tel quel',
      'texte pseudonymisé et sommaire',
      'texte pseudonymisé et sommaire',
    ],
  },
  {
    label: 'Dépendance réseau',
    hint: 'au moment de l’appel',
    values: [
      'oui, sauf réponse déjà en cache',
      'aucune : le fond est importé',
      'aucune : le fond est importé',
      'aucune : le fond est importé',
    ],
  },
  {
    label: 'Identifiants',
    hint: 'ce que vous citez',
    values: [
      'l’identifiant JUDILIBRE de la décision',
      'LEGIARTI · LEGISCTA · LEGITEXT · ELI · JORF · NOR',
      'JURITEXT, par fond et par branche',
      'JURITEXT, par fond et par branche',
    ],
  },
];
/** Le pipeline, tel qu’il est décrit dans `docs/DATAMODEL.md`. */

export const routeMeta: RouteMeta = {
  title: 'Sources juridiques · DILA, Cour de cassation, JUDILIBRE — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'L’inventaire des corpus : ce qui répond aujourd’hui (JUDILIBRE, les décisions judiciaires, les codes et lois de Légifrance) et ce qui est en attente — sept fonds déclarés au contrat Légifrance (LODA, JORF, CETAT, CONSTIT, CNIL, KALI, JUFI) et quatre sources publiques à brancher (BODACC, BOFiP, EUR-LEX, RNE). Puis, par source, les volumes, le calendrier de déploiement, les opérations servies et les limites assumées.',
    },
    { property: 'og:title', content: 'Sources juridiques — mcp.e-actes.app' },
    {
      property: 'og:description',
      content:
        'CASS et CAPP sont une sélection du SDER ; JUDILIBRE vise les décisions rendues publiquement par toute l’ordre judiciaire. Couverture, fraîcheur, identifiants — et ce qui manque.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: `${SITE_URL}${ROUTES.sources}` },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'ItemList',
    name: 'Sources juridiques servies par mcp.e-actes.app',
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
    <legi-page-hero
      crumb="Sources juridiques"
      eyebrow="Sources juridiques"
      title="Le droit que nous servons vient de sa publication officielle"
      lede="Plusieurs producteurs publics, plusieurs fonds, sur un même outil. La Direction de l’information légale et administrative (DILA) publie les archives ouvertes de Légifrance : les textes consolidés, et les fonds CASS et CAPP, fruit du tri éditorial de la Cour de cassation. La Cour de cassation produit aussi JUDILIBRE, qui vise l’intégralité des décisions rendues publiquement par l’ordre judiciaire. Nous ne réécrivons rien. Voici ce que chaque base contient."
      [chips]="chips"
    >
    </legi-page-hero>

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
              @for (corpus of served; track corpus.code) {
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
                <th colspan="3" scope="colgroup">Hors contrat — une autre source publique à brancher</th>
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

    <!-- Vue d'ensemble -------------------------------------------------------->
    <section class="section" aria-label="Vue d’ensemble des quatre fonds">
      <div class="wrap">
        <legi-section-head
          eyebrow="Vue d’ensemble"
          title="Quatre fonds, un seul point d’entrée"
          text="Le premier est l’API officielle, relayée avec un cache : rien n’en est copié chez nous. Les trois autres sont des archives de la DILA importées et relues chaque soir, chacune avec sa chronologie : un plein sur LEGI ne touche jamais CASS, ni CASS ne touche CAPP."
        />
        <div class="grid grid--4">
          @for (d of sources; track d.id) {
            <article class="card">
              <span class="card__icon">
                <legi-icon [name]="d.icon" [size]="21" />
              </span>
              <p class="card__meta mono">{{ d.code }}</p>
              <h3>{{ d.name }}</h3>
              <p>{{ d.role }}</p>
              <div class="card__foot">
                <span class="card__meta">
                  <strong class="display" style="font-size:1.2rem">{{ d.volume[0].value }}</strong>
                  {{ d.volume[0].label }}
                </span>
                <a class="textlink" [routerLink]="[]" [fragment]="d.id">
                  Fiche
                  <legi-icon name="arrow-right" [size]="15" />
                </a>
              </div>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Une fiche par fond ---------------------------------------------------->
    <section class="band section" aria-label="Détail des fonds">
      <div class="wrap">

        @for (d of sources; track d.id) {
          <!-- Une colonne : le texte du fond, puis ses chiffres. -->
          <article class="feature feature--stack" [id]="d.id">
            <div>
              <p class="eyebrow">{{ d.code }}</p>
              <h3 class="feature__title">{{ d.name }}</h3>
              <p class="muted">{{ d.role }}</p>

              <dl class="kv">
                <dt>Origine</dt>
                <dd class="mono">{{ d.origin }}</dd>
                <dt>Actualisation</dt>
                <dd>{{ d.update }}</dd>
              </dl>

              @if (d.coverage?.length) {
                <h4 class="subhead">Ouverture par juridiction</h4>
                <dl class="kv">
                  @for (c of d.coverage; track c.where) {
                    <dt>{{ c.where }}</dt>
                    <dd>{{ c.since }}</dd>
                  }
                </dl>
              }

              <h4 class="subhead">Ce qu’il contient</h4>
              <ul class="ticks">
                @for (c of d.contains; track c) {
                  <li>
                    <legi-icon name="check" [size]="18" />
                    <span>{{ c }}</span>
                  </li>
                }
              </ul>

              <h4 class="subhead">Ce qu’il ne contient pas</h4>
              <ul class="ticks ticks--cross">
                @for (m of d.missing; track m) {
                  <li>
                    <legi-icon name="cross" [size]="18" />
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

    <!-- Comparatif ------------------------------------------------------------>
    <section class="section" aria-label="Comparatif de couverture">
      <div class="wrap">
        <legi-section-head
          eyebrow="Comparatif"
          title="Ce que chaque base apporte, ligne par ligne"
          text="La même question posée aux quatre fonds. Les volumes sont ceux mesurés pendant l’import du dump complet ; ils bougent chaque soir avec les deltas."
        />

        <div class="table-wrap">
          <table class="compare">
            <caption class="visually-hidden">
              Couverture comparée des fonds LEGI, CASS, CAPP et JUDILIBRE : volume, fraîcheur,
              recherche, texte intégral, dépendance réseau, identifiants.
            </caption>
            <thead>
              <tr>
                <th scope="col">Critère</th>
                @for (d of sources; track d.id) {
                  <th scope="col">
                    {{ d.code }}
                    <small>{{ d.short }}</small>
                  </th>
                }
              </tr>
            </thead>
            <tbody>
              @for (row of coverage; track row.label) {
                <tr>
                  <th scope="row">
                    {{ row.label }}
                    <span class="hint">{{ row.hint }}</span>
                  </th>
                  @for (value of row.values; track value) {
                    <td>{{ value }}</td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>

        <p class="xs mute-3" style="margin-top:0.9rem">
          219 804 décisions pour CAPP et CASS réunis, importées chez nous, en plus du relais JUDILIBRE.
          Les identifiants LEGI sont stables ; les alias ELI et les anciens identifiants sont résolus par
          le contrat.
        </p>
      </div>
    </section>

    <section class="band section" aria-label="Sélection éditoriale et open data judiciaire">
      <div class="wrap">
        <legi-section-head
          eyebrow="Jurisprudence"
          title="Un tri éditorial d’un côté, un programme d’open data de l’autre"
          text="Les deux logiques coexistent et ne répondent pas à la même question. Les lire comme une seule fait conclure à une absence là où il n’y a qu’un tri, ou croire à une garantie d’exhaustivité là où le déploiement est encore en cours."
        />

        <div class="grid grid--2">
          <article class="card card--flat">
            <p class="eyebrow">Sélection éditoriale</p>
            <h3 class="feature__title">CASS et CAPP, triés par le SDER</h3>
            <ul class="ticks" style="margin-top:1.1rem">
              <li>
                <legi-icon name="check" [size]="18" />
                <span><strong>CASS</strong> — uniquement les arrêts de la Cour de cassation jugés les plus importants, publiés au Bulletin.</span>
              </li>
              <li>
                <legi-icon name="check" [size]="18" />
                <span>Les arrêts non publiés mais retenus par la Cour allaient dans une base distincte, <strong>INCA</strong>, qui n’est pas un fond ouvert.</span>
              </li>
              <li>
                <legi-icon name="check" [size]="18" />
                <span><strong>CAPP</strong> — une sélection restreinte d’arrêts de cours d’appel présentant un intérêt juridique particulier.</span>
              </li>
              <li>
                <legi-icon name="check" [size]="18" />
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
    <section class="section" aria-label="Questions sur les sources">
      <div class="wrap wrap--narrow">
        <legi-section-head
          eyebrow="Questions"
          title="Ce qu’on nous demande sur la donnée elle-même"
        />
        <legi-faq [items]="faq" />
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
              Prenez un article à la date qui vous intéresse, une décision qui l’applique, et l’identifiant
              qui permet de contrôler les deux : l’API répond sans clé, depuis ce soir. Ce qui n’est pas
              encore implémenté répond 501, jamais un faux 200.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.contact">Nous écrire</a>
            <a class="btn btn--onDark btn--lg" [routerLink]="ROUTES.fonctionnalites">
              Voir les fonctionnalités
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class SourcesPage {
  protected readonly ROUTES = ROUTES;

  protected readonly chips = [
    'DILA · archives ouvertes',
    'Cour de cassation',
    'licence ouverte Etalab',
    'mise à jour quotidienne',
  ];

  protected readonly sources = DATASETS.map((dataset) => ({
    ...dataset,
    icon: SOURCE_ICONS[dataset.id] ?? 'database',
    short: SOURCE_SHORT[dataset.id] ?? dataset.name,
  }));

  protected readonly coverage = COVERAGE;
  /** L’inventaire ligne par ligne : ce qui répond aujourd’hui, ce qui est en attente. */
  protected readonly served = CORPORA_SERVED;
  /** Corpus à venir : déclaré au contrat (donc 501), ou source publique à brancher. */
  protected readonly declaredNext = CORPORA_NEXT.filter((corpus) => corpus.declared);
  protected readonly openNext = CORPORA_NEXT.filter((corpus) => !corpus.declared);
  protected readonly faq = SOURCE_FAQ;



}
