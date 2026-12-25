import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LegiIcon } from './icon';

/** Titre de section : sur-titre, titre, chapeau, éventuellement centré. */
@Component({
  selector: 'alex-mcp-section-head',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [],
  template: `
    <div class="section__head" [class.section__head--center]="center()">
      @if (eyebrow()) {
        <p class="eyebrow">{{ eyebrow() }}</p>
      }
      @if (title()) {
        <h2 [attr.id]="headingId() || null">{{ title() }}</h2>
      }
      @if (text()) {
        <p>{{ text() }}</p>
      }
      <ng-content />
    </div>
  `,
})
export class SectionHead {
  readonly eyebrow = input<string>('');
  readonly title = input<string>('');
  readonly text = input<string>('');
  readonly center = input<boolean>(false);
  /**
   * L’id du titre, à reporter dans `aria-labelledby` de la `<section>` : sans lui,
   * la section n’a pas de nom accessible.
   */
  readonly headingId = input<string>('');
}

/** Carte de fonctionnalité en trois lignes, cliquable. */
export interface MiniFeature {
  icon: string;
  title: string;
  text: string;
  to?: string;
  toLabel?: string;
}

@Component({
  selector: 'alex-mcp-mini-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon],
  template: `
    <article class="card card--link" [class.card--flat]="flat()">
      <span class="card__icon" [class.card__icon--accent]="accent()">
        <alex-mcp-icon [name]="feature().icon" [size]="21" />
      </span>
      <h3>{{ feature().title }}</h3>
      <p>{{ feature().text }}</p>
      @if (feature().to) {
        <a class="textlink" style="margin-top:0.9rem" [routerLink]="route()" [fragment]="fragment()">
          {{ feature().toLabel ?? 'En savoir plus' }}
          <alex-mcp-icon name="arrow-right" [size]="15" />
        </a>
      }
    </article>
  `,
})
export class MiniCard {
  readonly feature = input.required<MiniFeature>();
  readonly accent = input<boolean>(false);
  readonly flat = input<boolean>(false);

  /** `to` accepte '/page#ancre' : le routeur Angular veut les deux séparément. */
  protected route(): string {
    return (this.feature().to ?? '').split('#')[0];
  }

  protected fragment(): string | undefined {
    const [, fragment] = (this.feature().to ?? '').split('#');
    return fragment || undefined;
  }
}
