import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LegiIcon } from './icon';

/** L'entête de page intérieure : fil d'Ariane, sur-titre, titre, chapeau, actions. */
@Component({
  selector: 'alex-mcp-page-hero',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon],
  template: `
    <section class="page-hero">
      <div class="wrap">
        <div class="page-hero__head">
          <nav aria-label="Fil d’Ariane">
            <ol class="breadcrumb">
              <li><a [routerLink]=" '/' ">mcp.alex-app.fr</a></li>
              <li aria-hidden="true">/</li>
              <li aria-current="page">{{ crumb() }}</li>
            </ol>
          </nav>
          @if (eyebrow()) {
            <p class="eyebrow">{{ eyebrow() }}</p>
          }
          <h1>{{ title() }}</h1>
          @if (lede()) {
            <p class="lede">{{ lede() }}</p>
          }
          @if (chips().length) {
            <ul class="chips">
              @for (chip of chips(); track chip) {
                <li><span class="chip">{{ chip }}</span></li>
              }
            </ul>
          }
          <div class="cluster cluster--loose">
            <ng-content />
          </div>
        </div>
      </div>
    </section>
  `,
})
export class PageHero {
  readonly title = input.required<string>();
  readonly crumb = input.required<string>();
  readonly eyebrow = input<string>('');
  readonly lede = input<string>('');
  readonly chips = input<string[]>([]);
}
