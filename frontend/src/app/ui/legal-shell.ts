import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { PageHero } from './page-hero';

/**
 * Gabarit des pages légales : un entête, une colonne de texte resserrée, du du
 * contenu projeté. Les sections portent un `id` pour être liées depuis le pied
 * de page ou un courriel.
 */
@Component({
  selector: 'alex-mcp-legal-shell',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [PageHero],
  template: `
    <alex-mcp-page-hero
      [crumb]="crumb()"
      [eyebrow]="eyebrow()"
      [title]="title()"
      [lede]="lede()"
      [chips]="chips()"
    />
    <div class="wrap wrap--narrow">
      <div class="legal">
        <ng-content />
      </div>
    </div>
  `,
})
export class LegalShell {
  readonly crumb = input.required<string>();
  readonly title = input.required<string>();
  readonly eyebrow = input<string>('Informations légales');
  readonly lede = input<string>('');
  readonly chips = input<string[]>([]);
}
