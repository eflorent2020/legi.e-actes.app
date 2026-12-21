import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { injectContentFiles } from '@analogjs/content';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../../ui/icon';
import { PageHero } from '../../ui/page-hero';
import { SectionHead } from '../../ui/section';
import { LINKS } from '../../content/site';
import { ROUTES } from '../../content/routes';

/** Attributs de frontmatter des fichiers `src/content/ressources/*.md`. */
interface RessourceAttrs {
  title?: string;
  description?: string;
  slug?: string;
  categorie?: string;
  /** `Date` après lecture YAML, `string` si la valeur est entre guillemets. */
  date?: string | Date;
  lecture?: string;
  auteur?: string;
}

const MONTHS = [
  'janvier',
  'février',
  'mars',
  'avril',
  'mai',
  'juin',
  'juillet',
  'août',
  'septembre',
  'octobre',
  'novembre',
  'décembre',
];

export const routeMeta: RouteMeta = {
  title: 'Ressources — guides et actualités — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Guides d’utilisation de l’API et du serveur MCP, actualités du service : couvrir la jurisprudence, la recherche de décisions, l’import des archives de la Direction de l’information légale et administrative (DILA).',
    },
    { property: 'og:title', content: 'Ressources — mcp.e-actes.app' },
    { property: 'og:description', content: 'Guides et actualités du service de données juridiques.' },
    { property: 'og:url', content: 'https://mcp.e-actes.app/ressources' },
  ],
};

@Component({
  selector: 'page-ressources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, FormsModule, LegiIcon, PageHero, SectionHead],
  styles: `
    .res__card {
      display: flex;
      flex-direction: column;
      gap: 0.6rem;
    }
    .res__meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem 0.9rem;
      font-size: 0.78rem;
      color: var(--ink-3);
    }
    .res__title {
      font-family: var(--font-display);
      font-size: 1.25rem;
      font-weight: 600;
      letter-spacing: -0.014em;
      line-height: 1.28;
    }
    .res__title a {
      color: inherit;
      text-decoration: none;
    }
    .res__title a:hover {
      color: var(--brand-strong);
    }
    .res__desc {
      font-size: var(--fs-300);
      color: var(--ink-2);
      line-height: 1.6;
    }
    .res__more {
      margin-top: auto;
      padding-top: 0.35rem;
    }
  `,
  template: `
    <legi-page-hero
      crumb="Ressources"
      eyebrow="Guides et actualités"
      title="Comment on s'en sert, et ce qui change"
      lede="Des guides écrits pour être exécutés, pas pour être lus : la requête, le paramètre, le résultat attendu. Et les nouvelles du service, mesurées sur les vraies archives."
      [chips]="[count() + ' contenus', 'Guides techniques', 'Actualités du service']"
    >
      <div class="tabs" role="group" aria-label="Filtrer par catégorie" style="border:0;margin:0;padding:0">
        @for (cat of categories; track cat) {
          <button
            type="button"
            [class.is-active]="category() === cat"
            [attr.aria-pressed]="category() === cat"
            (click)="category.set(cat)"
          >
            {{ cat }}
          </button>
        }
      </div>
    </legi-page-hero>

    <section class="section">
      <div class="wrap">
        <div class="grid grid--sidebar">
          <div class="stack">
            @for (item of visible(); track item.slug) {
              <article class="card res__card">
                <p class="res__meta">
                  <span class="chip" [class.chip--brand]="item.attributes['categorie'] === 'Guide'">
                    {{ item.attributes['categorie'] }}
                  </span>
                  <span>{{ formatDate(item.attributes['date']) }}</span>
                  @if (item.attributes['lecture']) {
                    <span aria-hidden="true">·</span>
                    <span>{{ item.attributes['lecture'] }} de lecture</span>
                  }
                </p>
                <h2 class="res__title">
                  <a [routerLink]="['/ressources', item.slug]">{{ item.attributes['title'] }}</a>
                </h2>
                <p class="res__desc">{{ item.attributes['description'] }}</p>
                <p class="res__more">
                  <a class="textlink" [routerLink]="['/ressources', item.slug]">
                    Lire
                    <legi-icon name="arrow-right" [size]="15" />
                  </a>
                </p>
              </article>
            } @empty {
              <p class="notice">Aucun contenu dans cette catégorie pour l’instant.</p>
            }
          </div>

          <aside class="sticky-side">
            <legi-section-head eyebrow="Documentation" title="Les textes de référence" />
            <ul class="anchor-list">
              <li>
                <a [href]="links.legifranceContract" rel="noopener">
                  <legi-icon name="file" [size]="15" />
                  Contrat Légifrance v2.4.2
                </a>
              </li>
              <li>
                <a [href]="links.judilibreContract" rel="noopener">
                  <legi-icon name="file" [size]="15" />
                  Contrat JUDILIBRE
                </a>
              </li>
              <li>
                <a [routerLink]="ROUTES.fonctionnalites" fragment="mcp">
                  <legi-icon name="spark" [size]="15" />
                  Configurer le serveur MCP
                </a>
              </li>
              <li>
                <a [routerLink]="ROUTES.sources">
                  <legi-icon name="book" [size]="15" />
                  Sources, couverture, fraîcheur
                </a>
              </li>
            </ul>

            <div class="notice" style="margin-top:1.5rem">
              <h4>Une erreur dans un guide&nbsp;?</h4>
              <p class="small">
                Les guides décrivent l’état servi, pas l’état prévu. Si un exemple ne répond pas comme écrit,
                c’est un défaut : écrivez à
                <a [href]="'mailto:' + links.mail.support">{{ links.mail.support }}</a>.
              </p>
            </div>
          </aside>
        </div>
      </div>
    </section>
  `,
})
export default class RessourcesListPage {
  protected readonly links = LINKS;
  protected readonly ROUTES = ROUTES;

  private readonly route = inject(ActivatedRoute);

  protected readonly all = injectContentFiles<RessourceAttrs>(
    (file) => !!file.filename && file.filename.includes('/ressources/'),
  );

  protected readonly categories = ['Tout', 'Guide', 'Actualité'] as const;
  protected readonly category = signal<string>(this.initialCategory());

  protected readonly count = computed(() => this.all.length);

  protected readonly visible = computed(() => {
    const cat = this.category();
    const items = cat === 'Tout' ? this.all : this.all.filter((f) => f.attributes['categorie'] === cat);
    return [...items].sort((a, b) => this.dateKey(b).localeCompare(this.dateKey(a)));
  });

  /** Clé de tri `AAAA-MM-JJ`, quelle que soit la forme renvoyée par le YAML. */
  private dateKey(file: { attributes: RessourceAttrs }): string {
    const value = file.attributes['date'];
    if (value instanceof Date) {
      return value.toISOString().slice(0, 10);
    }
    return String(value ?? '').slice(0, 10);
  }

  private initialCategory(): string {
    const fromQuery = this.route.snapshot.queryParamMap.get('c');
    return fromQuery && ['Guide', 'Actualité'].includes(fromQuery) ? fromQuery : 'Tout';
  }

  /**
   * Le frontmatter est du YAML : `date: 2026-12-18` revient en objet Date, pas en chaîne.
   * On ramène les deux formes à un `AAAA-MM-JJ` avant de lire mois et jour.
   */
  protected formatDate(value?: string | Date | number): string {
    if (value === undefined || value === null || value === '') {
      return '';
    }
    const iso =
      value instanceof Date ? value.toISOString().slice(0, 10) : String(value).slice(0, 10);
    const [year, month, day] = iso.split('-').map(Number);
    if (!year || !month || !day) {
      return String(value);
    }
    return `${day} ${MONTHS[month - 1]} ${year}`;
  }
}
