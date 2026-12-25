import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LegiIcon } from './icon';
import { parseLink } from './link';
import type { Plan } from '../content/plans';

/** Liste de questions détaillantes — élément natif, sans script, accessible au clavier. */
export interface FaqItem {
  q: string;
  a: string;
}

@Component({
  selector: 'alex-mcp-faq',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [LegiIcon],
  template: `
    <div class="faq">
      @for (item of items(); track item.q) {
        <details [attr.open]="openedAll() ? '' : null">
          <summary>
            {{ item.q }}
            <span class="sign" aria-hidden="true"><alex-mcp-icon name="plus" [size]="14" /></span>
          </summary>
          <div class="faq__body">{{ item.a }}</div>
        </details>
      }
    </div>
  `,
})
export class FaqList {
  readonly items = input.required<FaqItem[]>();
  readonly openedAll = input<boolean>(false);
}

/** Une offre, telle qu'affichée sur la page Tarifs. */
@Component({
  selector: 'alex-mcp-plan-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon],
  template: `
    <article class="plan" [class.plan--highlight]="plan().highlight">
      @if (plan().badge) {
        <p class="plan__badge">{{ plan().badge }}</p>
      }
      <div>
        <h3 class="plan__name">{{ plan().name }}</h3>
        <p class="plan__tag">{{ plan().tagline }}</p>
      </div>

      <div>
        <p class="plan__price">
          @if (amount() === null) {
            <span class="plan__amount">Sur devis</span>
          } @else {
            <span class="plan__amount">{{ amount() }} €</span>
            <span class="plan__unit">{{ period() === 'yearly' ? '/ an' : '/ mois' }}</span>
          }
        </p>
        <p class="plan__note">{{ plan().priceNote }}</p>
      </div>

      <p class="plan__for">{{ plan().for }}</p>

      <ul>
        @for (item of plan().includes; track item) {
          <li>
            <alex-mcp-icon name="check" [size]="15" />
            <span>{{ item }}</span>
          </li>
        }
      </ul>

      <p class="plan__quota">{{ plan().limits }}</p>

      @if (cta().external) {
        <a
          class="btn"
          [class.btn--primary]="plan().highlight"
          [class.btn--secondary]="!plan().highlight"
          [href]="cta().route"
        >
          {{ plan().cta.label }}
        </a>
      } @else {
        <a
          class="btn"
          [class.btn--primary]="plan().highlight"
          [class.btn--secondary]="!plan().highlight"
          [routerLink]="cta().route"
          [fragment]="cta().fragment"
        >
          {{ plan().cta.label }}
        </a>
      }
    </article>
  `,
})
export class PlanCard {
  readonly plan = input.required<Plan>();
  readonly period = input<'monthly' | 'yearly'>('monthly');

  /** L’appel à l’action d’une offre peut viser une ancre (`/sources#judilibre`) ou un courriel (`mailto:`). */
  protected readonly cta = computed(() => parseLink(this.plan().cta.to));

  protected amount(): number | null {
    const plan = this.plan();
    return this.period() === 'yearly' ? plan.yearly : plan.monthly;
  }
}
