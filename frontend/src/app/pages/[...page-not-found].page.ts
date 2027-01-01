import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { mailHref, parseLink } from '../ui/link';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Page introuvable — mcp.alex-app.fr',
  meta: [
    { name: 'robots', content: 'noindex, follow' },
    { property: 'og:title', content: 'Page introuvable' },
  ],
};

/**
 * La page 404. Pré-rendue sous /404, elle sert aussi de repli pour les liens
 * profonds : le Caddy du conteneur renvoie index.html, le routeur attrape ici.
 */
@Component({
  selector: 'page-introuvable',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon],
  styles: `
    .lost {
      padding-block: clamp(4rem, 10vw, 8rem);
      display: grid;
      gap: 2rem;
      max-width: 62ch;
    }
    .lost__code {
      font-family: var(--font-mono);
      font-size: 0.82rem;
      letter-spacing: 0.16em;
      text-transform: uppercase;
      color: var(--accent-ink);
      background: var(--accent-soft);
      border: 1px solid color-mix(in oklab, var(--accent) 25%, transparent);
      border-radius: 999px;
      padding: 0.35rem 0.9rem;
      justify-self: start;
    }
    .lost h1 {
      font-size: var(--fs-800);
    }
    .lost__links {
      display: grid;
      gap: 0.5rem;
      list-style: none;
      padding: 0;
      font-size: var(--fs-300);
    }
    .lost__links a {
      display: flex;
      gap: 0.6rem;
      align-items: baseline;
      text-decoration: none;
      padding: 0.5rem 0.75rem;
      border: 1px solid var(--line);
      border-radius: var(--r-md);
      background: var(--card);
      color: var(--ink);
    }
    .lost__links a:hover {
      border-color: var(--brand-soft-2);
      color: var(--brand-strong);
    }
    .lost__links .mono {
      color: var(--ink-3);
      font-size: 0.8rem;
      margin-inline-start: auto;
    }
  `,
  template: `
    <section class="wrap">
      <div class="lost">
        <p class="lost__code">Erreur 404</p>
        <h1>Cette page n’existe pas.</h1>
        <p class="lede">
          Le lien est ancien, ou l’adresse contient une erreur. Aucun texte de loi n’a été retiré : ici, on
          cherche une page du site, pas un article du Code civil.
        </p>

        <ul class="lost__links">
          @for (link of links; track link.to) {
            <li>
              @let href = parse(link.to);
              <a [routerLink]="href.route" [fragment]="href.fragment">
                <alex-mcp-icon [name]="link.icon" [size]="16" />
                {{ link.label }}
                <span class="mono">{{ link.to }}</span>
              </a>
            </li>
          }
        </ul>

        <div class="cluster">
          <a class="btn btn--primary" [routerLink]="ROUTES.accueil">
            <alex-mcp-icon name="arrow-left" [size]="16" />
            Retour à l’accueil
          </a>
          <a class="btn btn--ghost" [href]="brokenHref">Signaler un lien cassé</a>
        </div>

        <p class="small mute-3">
          Vous cherchez un article ou une décision ? Utilisez l’API
          <code class="inline-code">POST /legifrance/consult/getArticle</code> ou l’application, et écrivez-nous
          si la référence officiellement publiée n’est pas servie.
        </p>
      </div>
    </section>
  `,
})
export default class PageIntrouvablePage {
  protected readonly ROUTES = ROUTES;
  protected readonly brokenHref = mailHref('mcp.alex-app.fr — Lien cassé');

  protected readonly links = [
    { label: 'Le serveur MCP, sept outils', to: `${ROUTES.fonctionnalites}#mcp`, icon: 'spark' },
    { label: 'Sources : Légifrance, JUDILIBRE, BODACC', to: ROUTES.sources, icon: 'book' },
    { label: 'Offres et tarifs', to: ROUTES.tarifs, icon: 'tag' },
    { label: 'Guides et actualités', to: ROUTES.ressources, icon: 'file' },
  ];

  /** Une adresse de la liste peut porter une ancre : route et fragment séparés. */
  protected readonly parse = parseLink;
}
