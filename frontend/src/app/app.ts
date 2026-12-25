import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { SiteHeader } from './ui/site-header';
import { SiteFooter } from './ui/site-footer';

/**
 * Le gabarit du site : une page entre l'en-tête et le pied, une seule balise
 * `app-root` dans le HTML pré-rendu (contrôle attendu par `scripts/ci_smoke.sh`).
 */
@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, SiteHeader, SiteFooter],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      min-height: 100vh;
    }
    main {
      flex: 1 1 auto;
    }
  `,
  template: `
    <a class="skip-link" href="#contenu">Aller au contenu principal</a>
    <alex-mcp-site-header />
    <main id="contenu">
      <router-outlet />
    </main>
    <alex-mcp-site-footer />
  `,
})
export class App {}
