import { AsyncPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { injectContent, injectContentFiles } from '@analogjs/content';
import { injectParams, type RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../../ui/icon';
import { mailHref } from '../../ui/link';
import { LINKS } from '../../content/site';
import { ROUTES } from '../../content/routes';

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
  title: 'Ressource — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Guide ou actualité de mcp.e-actes.app : faire lire le droit français à votre assistant IA.',
    },
    { property: 'og:type', content: 'article' },
    { property: 'og:site_name', content: 'mcp.e-actes.app' },
  ],
};

/**
 * Fiche de ressource. Le corps vient d'un fichier markdown de `src/content/ressources`,
 * rendu et coloré au build — la page pré-rendue contient donc le texte complet.
 */
@Component({
  selector: 'page-ressource',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, AsyncPipe, LegiIcon],
  styles: `
    .article {
      padding-block: clamp(2.5rem, 5vw, 4rem);
      display: grid;
      gap: 2.25rem;
    }
    .article__head {
      display: grid;
      gap: 0.85rem;
      padding-block-end: 1.75rem;
      border-bottom: 1px solid var(--line);
    }
    .article__meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem 0.9rem;
      font-size: 0.8rem;
      color: var(--ink-3);
    }
    .article h1 {
      font-size: var(--fs-800);
      max-width: 30ch;
    }
    .article__nav {
      display: grid;
      gap: 1rem;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 260px), 1fr));
      border-block-start: 1px solid var(--line);
      padding-block-start: 1.75rem;
    }
    .article__nav a {
      display: grid;
      gap: 0.3rem;
      padding: 1rem 1.15rem;
      border: 1px solid var(--line);
      border-radius: var(--r-lg);
      background: var(--card);
      text-decoration: none;
      color: var(--ink);
      font-size: var(--fs-300);
    }
    .article__nav a:hover {
      border-color: var(--brand-soft-2);
      color: var(--brand-strong);
    }
    .article__nav span {
      font-size: 0.72rem;
      letter-spacing: 0.1em;
      text-transform: uppercase;
      color: var(--ink-3);
      font-weight: 650;
    }
    .missing {
      padding-block: clamp(3rem, 8vw, 6rem);
      display: grid;
      gap: 1.25rem;
      max-width: 56ch;
    }
  `,
  template: `
    @if (file$ | async; as file) {
      @if (file.slug) {
        <article class="wrap wrap--narrow article">
          <header class="article__head">
            <nav aria-label="Fil d’Ariane">
              <ol class="breadcrumb">
                <li><a [routerLink]="ROUTES.accueil">mcp.e-actes.app</a></li>
                <li aria-hidden="true">/</li>
                <li><a [routerLink]="ROUTES.ressources">Ressources</a></li>
                <li aria-hidden="true">/</li>
                <li aria-current="page">{{ file.attributes['categorie'] }}</li>
              </ol>
            </nav>

            <p class="article__meta">
              <span class="chip" [class.chip--brand]="file.attributes['categorie'] === 'Guide'">
                {{ file.attributes['categorie'] }}
              </span>
              <span>{{ formatDate(file.attributes['date']) }}</span>
              @if (file.attributes['lecture']) {
                <span aria-hidden="true">·</span>
                <span>{{ file.attributes['lecture'] }}</span>
              }
              @if (file.attributes['auteur']) {
                <span aria-hidden="true">·</span>
                <span>{{ file.attributes['auteur'] }}</span>
              }
            </p>

            <h1>{{ file.attributes['title'] }}</h1>
            @if (file.attributes['description']) {
              <p class="lede">{{ file.attributes['description'] }}</p>
            }
          </header>

          <div class="prose" [innerHTML]="html(file)"></div>

          <footer>
            <div class="cluster" style="justify-content:space-between;align-items:flex-start">
              <p class="small mute-3" style="max-width:52ch">
                Publié sur {{ links.domain }}. Une question sur ce guide, ou un exemple qui ne répond pas comme
                écrit : écrivez-nous.
              </p>
              <a class="btn btn--secondary btn--sm" [href]="questionHref">
                Poser une question
                <alex-mcp-icon name="arrow-right" [size]="15" />
              </a>
            </div>

            <nav class="article__nav" aria-label="Continuer">
              @for (other of related(); track other.slug) {
                <a [routerLink]="['/ressources', other.slug]">
                  <span>{{ other.attributes['categorie'] }}</span>
                  {{ other.attributes['title'] }}
                </a>
              }
            </nav>
          </footer>
        </article>
      } @else {
        <div class="wrap missing">
          <p class="eyebrow">Contenu introuvable</p>
          <h1>Ce guide n’existe pas à cette adresse.</h1>
          <p class="lede">
            Le lien est ancien, ou le fichier de contenu n’est plus publié. La liste complète reste accessible.
          </p>
          <div class="cluster">
            <a class="btn btn--primary" [routerLink]="ROUTES.ressources">
              <alex-mcp-icon name="arrow-left" [size]="16" />
              Toutes les ressources
            </a>
            <a class="btn btn--secondary" [href]="brokenHref">Signaler le lien</a>
          </div>
        </div>
      }
    }
  `,
})
export default class RessourceDetailPage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = { ...LINKS, domain: 'mcp.e-actes.app' };

  protected readonly questionHref = mailHref('mcp.e-actes.app — Question sur un guide');
  protected readonly brokenHref = mailHref('mcp.e-actes.app — Lien de guide introuvable');

  private readonly params = injectParams();

  protected readonly file$ = injectContent<RessourceAttrs>(
    { param: 'slug', subdirectory: 'ressources' },
    'Contenu indisponible.',
  );

  private readonly all = injectContentFiles<RessourceAttrs>(
    (file) => !!file.filename && file.filename.includes('/ressources/'),
  );

  /** Les deux autres contenus de la même catégorie, ou les plus récents. */
  protected readonly related = computed(() => {
    const current = this.fileSlug();
    const sorted = [...this.all].sort((a, b) => this.dateKey(b).localeCompare(this.dateKey(a)));
    const others = sorted.filter((f) => f.slug !== current);
    const sameCategory = others.filter(
      (f) => f.attributes['categorie'] === this.all.find((x) => x.slug === current)?.attributes['categorie'],
    );
    return (sameCategory.length ? sameCategory : others).slice(0, 2);
  });

  private fileSlug(): string {
    return this.params()['slug'] ?? '';
  }

  /** Clé de tri `AAAA-MM-JJ` : le YAML rend la date en objet, pas en chaîne. */
  private dateKey(file: { attributes: RessourceAttrs }): string {
    const value = file.attributes['date'];
    if (value instanceof Date) {
      return value.toISOString().slice(0, 10);
    }
    return String(value ?? '').slice(0, 10);
  }

  protected html(file: { content?: string | object }): string {
    return typeof file.content === 'string' ? file.content : '';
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
