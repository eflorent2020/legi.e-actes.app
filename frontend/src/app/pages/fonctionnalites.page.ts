import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { parseLink } from '../ui/link';
import { FEATURE_GROUPS } from '../content/features';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Fonctionnalités — donner du contexte à votre assistant IA — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Sept outils MCP donnent à un assistant IA le contexte officiel du droit français : legifrance_consulter, judilibre_rechercher, judilibre_decision, judilibre_citant_article, jurisprudence_question, judilibre_taxonomie. Une adresse publique, aucun jeton, des réponses qui citent l’identifiant et la date.',
    },
    { property: 'og:title', content: 'Donner du contexte à votre assistant IA — mcp.e-actes.app' },
    {
      property: 'og:description',
      content:
        'Le contexte, pas un résumé : sept outils MCP publics, sans clé ni inscription, pour que Claude, Cursor ou votre agent citent le texte officiel, sa date et sa référence.',
    },
    { property: 'og:url', content: 'https://mcp.e-actes.app/fonctionnalites' },
  ],
};

@Component({
  selector: 'page-fonctionnalites',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero],
  template: `
    <legi-page-hero
      crumb="Fonctionnalités"
      eyebrow="Serveur MCP"
      title="Donner du contexte à votre assistant IA"
      lede="Les principales sources juridiques sur un seul outil: votre assistant interroge les codes, les lois, les décisions locales, et qui les cite."
      [chips]="['Outils MCP', 'Tout Judilibre', 'Légifrance']"
    >
      <a class="btn btn--primary" [routerLink]="mcpGuide">
        Brancher votre assistant
        <legi-icon name="arrow-right" [size]="17" />
      </a>
      <a class="btn btn--secondary" [routerLink]="ROUTES.tarifs">Voir les offres</a>
    </legi-page-hero>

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
                    <span class="flag__icon"><legi-icon [name]="group.icon" [size]="22" /></span>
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
                      <legi-icon name="check" [size]="18" />
                      <div>
                        <h4>{{ point.label }}</h4>
                        <p>{{ point.detail }}</p>
                      </div>
                    </li>
                  }
                </ul>

                @if (group.tools?.length) {
                  <div class="toolset">
                    <p class="eyebrow eyebrow--brand">Les outils déclarés à votre assitant IA</p>
                    <ul class="toolset__list">
                      @for (tool of group.tools; track tool.name) {
                        <li>
                          <div class="toolset__head">
                            <code>{{ tool.name }}</code>
                            <span class="chip chip--sm" [class.chip--ok]="tool.served">
                              {{ tool.served ? 'servi' : '501' }}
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
                          <legi-icon name="external" [size]="15" />
                        </a>
                      } @else {
                        <a class="textlink" [routerLink]="href.route" [fragment]="href.fragment">
                          {{ link.label }}
                          <legi-icon name="arrow-right" [size]="15" />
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
