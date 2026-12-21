import { ChangeDetectionStrategy, Component, afterNextRender, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive } from '@angular/router';
import { LegiIcon } from './icon';
import { parseLink } from './link';
import { NAV } from '../content/site';
import { ROUTES } from '../content/routes';

/**
 * L'en-tête : la marque et la navigation du site.
 * Collant au défilement, menu déroulant sous 1040px, fermetre sur la navigation.
 */
@Component({
  selector: 'legi-site-header',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, RouterLinkActive, LegiIcon],
  template: `
    <header class="site-header" [class.is-scrolled]="scrolled()">
      <div class="wrap">
        <div class="site-header__bar">
          <a class="logo" [routerLink]="ROUTES.accueil" aria-label="mcp.e-actes.app — accueil">
            <span class="logo__mark">
              <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round">
                <path d="M3.5 20h17M6 20v-7.5M12 20v-7.5M18 20v-7.5M4 12.5h16M12 4 4.5 8.5h15z" />
              </svg>
            </span>
            <span class="logo__text">
              <span class="logo__name">MCP</span>
              <span class="logo__sub">e-actes.app</span>
            </span>
          </a>

          <nav class="site-header__nav" aria-label="Navigation principale">
            @for (item of nav; track item.path) {
              <a
                class="navlink"
                [routerLink]="item.route"
                [fragment]="item.fragment"
                routerLinkActive="is-active"
                [routerLinkActiveOptions]="{ subsetMatch: true }"
              >
                {{ item.label }}
              </a>
            }
          </nav>

          <button
            type="button"
            class="menu-btn"
            (click)="open.set(!open())"
            [attr.aria-expanded]="open()"
            aria-controls="menu-mobile"
            aria-label="Ouvrir le menu"
          >
            <legi-icon [name]="open() ? 'close' : 'menu'" [size]="20" />
          </button>
        </div>

        @if (open()) {
          <nav class="mobile-nav" id="menu-mobile" aria-label="Navigation mobile">
            @for (item of nav; track item.path) {
              <a
                [routerLink]="item.route"
                [fragment]="item.fragment"
                routerLinkActive="is-active"
                (click)="open.set(false)"
              >
                {{ item.label }}
                <legi-icon name="arrow-right" [size]="16" />
              </a>
            }
          </nav>
        }
      </div>
    </header>
  `,
})
export class SiteHeader {
  protected readonly ROUTES = ROUTES;

  /** Route, fragment et paramètres séparés : `routerLink` n’interprète ni `#` ni `?`. */
  protected readonly nav = NAV.map((item) => ({ ...item, ...parseLink(item.path) }));

  protected readonly open = signal(false);
  protected readonly scrolled = signal(false);

  private readonly router = inject(Router);

  constructor() {
    afterNextRender(() => {
      const onScroll = () => this.scrolled.set(window.scrollY > 8);
      onScroll();
      window.addEventListener('scroll', onScroll, { passive: true });
      // Le menu doit se refermer quand on change de page.
      this.router.events.subscribe(() => this.open.set(false));
    });
  }
}
