import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FOOTER_COLUMNS, LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';
import { ApiStatus } from './api-status';
import { LegiIcon } from './icon';
import { parseLink } from './link';

/** Le pied de page : plan du site, accès techniques, mentions, statut du service. */
@Component({
  selector: 'alex-mcp-site-footer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, ApiStatus],
  template: `
    <footer class="site-footer">
      <div class="wrap">
        <div class="site-footer__top">
          <div class="site-footer__brand">
            <a class="logo" [routerLink]="ROUTES.accueil">
              <span class="logo__mark">
                <img src="/brand/logo.svg" alt="" width="34" height="34" />
              </span>
              <span class="logo__text">
                <span class="logo__name">MCP</span>
                <span class="logo__sub">alex-app.fr</span>
              </span>
            </a>
            <p>{{ site.description }}</p>
            <p class="footer-note">
              Aucune télémétrie, aucune publicité, aucun cookie de suivi : ni sur ce site, ni dans
              le service.
            </p>
            <alex-mcp-api-status />
          </div>

          @for (column of columns; track column.title) {
            <div>
              <h4>{{ column.title }}</h4>
              <ul>
                @for (link of column.links; track link.label) {
                  <li>
                    @if (link.external) {
                      <a [href]="link.path" rel="noopener"
                        >{{ link.label }}
                        <alex-mcp-icon [name]="link.route.startsWith('mailto:') ? 'mail' : 'external'" [size]="13"
                      /></a>
                    } @else {
                      <a
                        [routerLink]="link.route"
                        [fragment]="link.fragment"
                        [queryParams]="link.queryParams"
                        >{{ link.label }}</a
                      >
                    }
                  </li>
                }
              </ul>
            </div>
          }
        </div>

        <div class="site-footer__bottom">
          <p>
            © {{ year }} alex-app.fr · {{ site.domain }} — service indépendant, sans lien avec la DILA,
            Légifrance ou la Cour de cassation, dont il diffuse les données ouvertes.
          </p>
          <ul class="cluster" style="list-style:none;padding:0;margin:0">
            <li><a [routerLink]="ROUTES.mentionsLegales">Mentions légales</a></li>
            <li><a [routerLink]="ROUTES.confidentialite">Confidentialité</a></li>
            <li><a [routerLink]="ROUTES.accessibilite">Accessibilité</a></li>
            <li>
              <a [href]="'mailto:' + links.mail.contact">{{ links.mail.contact }}</a>
            </li>
          </ul>
        </div>
      </div>
    </footer>
  `,
})
export class SiteFooter {
  protected readonly site = SITE;
  protected readonly links = LINKS;

  /**
   * Le pied est le plan du site : certaines entrées portent une ancre
   * (`/fonctionnalites#mcp`) ou une requête (`/ressources?c=Guide`), que
   * `routerLink` n’interprète pas — elles sont découpees ici.
   */
  protected readonly columns = FOOTER_COLUMNS.map((column) => ({
    ...column,
    links: column.links.map((link) => ({ ...link, ...parseLink(link.path) })),
  }));

  protected readonly ROUTES = ROUTES;
  protected readonly year = 2026;
}
