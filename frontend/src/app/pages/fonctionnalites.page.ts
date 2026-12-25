import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { parseLink } from '../ui/link';
import { FEATURE_GROUPS } from '../content/features';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Le serveur MCP — ce que votre assistant IA peut lire — mcp.alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Les outils que votre assistant IA appelle pour lire le droit : un texte de Légifrance à une date, les décisions de Judilibre, la jurisprudence au visa d’un article ou sur une question. Chaque réponse porte sa référence.',
    },
    { property: 'og:title', content: 'Ce que votre assistant IA peut lire — mcp.alex-app.fr' },
    {
      property: 'og:description',
      content:
        'Le bon contexte au bon moment : votre assistant lit la version applicable du texte et les décisions utiles avant de répondre, et cite ce qu’il a lu.',
    },
    { property: 'og:url', content: 'https://mcp.alex-app.fr/fonctionnalites' },
  ],
};

@Component({
  selector: 'page-fonctionnalites',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero],
  template: `
    <alex-mcp-page-hero
      crumb="Le serveur MCP"
      eyebrow="Le serveur MCP"
      title="Ce que votre assistant peut lire"
      lede="Les codes et les lois à toute date, la jurisprudence de Judilibre : votre assistant va chercher lui-même ce dont il a besoin, et vous répond avec les références."
      [chips]="['Légifrance', 'Judilibre', 'Références vérifiables']"
    >
      <a class="btn btn--primary" [routerLink]="mcpGuide">
        Brancher votre assistant
        <alex-mcp-icon name="arrow-right" [size]="17" />
      </a>
      <a class="btn btn--secondary" [routerLink]="ROUTES.tarifs">Voir les offres</a>
    </alex-mcp-page-hero>

    <!-- Le serveur MCP ------------------------------------------------------- -->
    <section class="section">
      <div class="wrap">
        <div class="stack" style="gap:clamp(3rem,6vw,4.5rem)">
          @for (group of groups; track group.id) {
            <article class="feature feature--flagship feature--stack" [id]="group.id">
              <div>
                <p class="eyebrow">{{ group.eyebrow }}</p>
                <h2 class="feature__title">{{ group.title }}</h2>

                @if (group.badges?.length) {
                  <div class="flag">
                    <span class="flag__icon"><alex-mcp-icon [name]="group.icon" [size]="22" /></span>
                    <ul class="chips">
                      @for (badge of group.badges; track badge) {
                        <li><span class="chip chip--brand chip--sm">{{ badge }}</span></li>
                      }
                    </ul>
                  </div>
                }

                <p class="lede">{{ group.intro }}</p>

                <ul class="feature__points">
                  @for (point of group.points; track point.label) {
                    <li>
                      <alex-mcp-icon name="check" [size]="18" />
                      <div>
                        <h4>{{ point.label }}</h4>
                        <p>{{ point.detail }}</p>
                      </div>
                    </li>
                  }
                </ul>

                @if (group.tools?.length) {
                  <div class="toolset">
                    <p class="eyebrow eyebrow--brand">Les outils que votre assistant peut appeler</p>
                    <ul class="toolset__list">
                      @for (tool of group.tools; track tool.name) {
                        <li>
                          <div class="toolset__head">
                            <code>{{ tool.name }}</code>
                            <span class="chip chip--sm" [class.chip--ok]="tool.served">
                              {{ tool.served ? 'disponible' : 'à venir' }}
                            </span>
                          </div>
                          <p>{{ tool.detail }}</p>
                        </li>
                      }
                    </ul>
                  </div>
                }

                @if (group.links?.length) {
                  <div class="linkrow">
                    @for (link of group.links; track link.label) {
                      @let href = parse(link.to);
                      @if (href.external) {
                        <a class="textlink" [href]="link.to" target="_blank" rel="noopener nofollow">
                          {{ link.label }}
                          <alex-mcp-icon name="external" [size]="15" />
                        </a>
                      } @else {
                        <a class="textlink" [routerLink]="href.route" [fragment]="href.fragment">
                          {{ link.label }}
                          <alex-mcp-icon name="arrow-right" [size]="15" />
                        </a>
                      }
                    }
                  </div>
                }

                @if (group.etat) {
                  <p class="notice notice--warn small" style="margin-top:1.25rem">{{ group.etat }}</p>
                }
              </div>

            </article>
          }
        </div>
      </div>
    </section>
  `,
})
export default class FonctionnalitesPage {
  protected readonly ROUTES = ROUTES;
  protected readonly groups = FEATURE_GROUPS;

  /** Le guide de branchement, en ressources markdown. */
  protected readonly mcpGuide = `${ROUTES.ressources}/connecter-un-assistant-ia-au-droit-francais`;

  /** Les liens des groupes peuvent porter une ancre : `routerLink` veut les deux séparément. */
  protected readonly parse = parseLink;

}
