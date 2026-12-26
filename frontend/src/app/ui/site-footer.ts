import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FOOTER_COLUMNS, HOST, HOST_TRUST, LICENSE, LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';
import { ApiStatus } from './api-status';
import { LegiIcon } from './icon';
import { parseLink } from './link';

/** Le pied de page : hébergement certifié, plan du site, mentions, licence, statut du service. */
@Component({
  selector: 'alex-mcp-site-footer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, ApiStatus],
  template: `
    <footer class="site-footer">
      <div class="wrap">
        <section class="site-footer__trust" aria-labelledby="footer-trust-title">
          <div class="site-footer__trust-text">
            <h4 id="footer-trust-title">
              <alex-mcp-icon name="shield" [size]="16" /> Hébergement certifié
            </h4>
            <p>
              Le service est hébergé par {{ host.name }} sur une infrastructure 100 % européenne,
              hors de portée du <span lang="en">US CLOUD Act</span>. Les certifications ci-contre
              sont celles de l’hébergeur ; l’accord de traitement des données (DPA) et les
              attestations sont téléchargeables sur son <span lang="en">Trust Center</span>.
            </p>
            <p class="site-footer__trust-links">
              <a [href]="trust.center" rel="noopener"
                ><span lang="en">Trust Center</span> Scaleway <alex-mcp-icon name="external" [size]="13"
              /></a>
              <a [href]="trust.dpa" rel="noopener"
                >Accord de traitement (DPA) <alex-mcp-icon name="external" [size]="13"
              /></a>
            </p>
          </div>
          <ul class="trust-badges">
            @for (badge of trust.badges; track badge.label) {
              <li>
                <a
                  class="trust-badge"
                  [href]="badge.href"
                  rel="noopener"
                  [attr.aria-label]="badge.label + ' — ' + badge.detail + ' (Trust Center Scaleway)'"
                >
                  <span class="trust-badge__logo">
                    <img
                      [src]="badge.src"
                      alt=""
                      [width]="badge.width"
                      [height]="badge.height"
                      loading="lazy"
                      decoding="async"
                    />
                  </span>
                  <span class="trust-badge__label">{{ badge.label }}</span>
                  <span class="trust-badge__detail">{{ badge.detail }}</span>
                </a>
              </li>
            }
          </ul>
        </section>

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
          <a
            class="license-badge"
            [href]="links.code"
            rel="noopener"
            [attr.aria-label]="'Code source sur GitHub, sous licence ' + license.name"
          >
            <img [src]="license.logo" alt="" width="127" height="51" loading="lazy" decoding="async" />
            <span>
              Logiciel libre sous <abbr title="GNU General Public License, version 3">GPLv3</abbr><br />
              <span class="license-badge__cta">Code source <alex-mcp-icon name="external" [size]="12" /></span>
            </span>
          </a>
          <p class="site-footer__copy">
            © {{ year }} alex-app.fr · {{ site.domain }} — service indépendant, sans lien avec la DILA,
            Légifrance ou la Cour de cassation, dont il diffuse les données ouvertes.
          </p>
          <ul class="site-footer__legal">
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
  protected readonly host = HOST;
  protected readonly trust = HOST_TRUST;
  protected readonly license = LICENSE;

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
