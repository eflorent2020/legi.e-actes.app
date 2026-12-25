import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { inject } from '@angular/core';
import Prism from 'prismjs';
import 'prismjs/components/prism-bash';
import 'prismjs/components/prism-json';
import 'prismjs/components/prism-typescript';
import 'prismjs/components/prism-yaml';

/**
 * Bloc de code pré-coloré. La coloration est calculée par Prism au pré-rendu
 * et recalculée à l'identique dans le navigateur : l'HTML hydraté ne bouge pas.
 */
@Component({
  selector: 'alex-mcp-code',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [],
  template: `
    <figure class="code">
      @if (caption()) {
        <figcaption class="code__bar">
          <span>{{ caption() }}</span>
          <span class="code__lang">{{ lang() }}</span>
        </figcaption>
      }
      <pre class="language-{{ lang() }}"><code [innerHTML]="html()"></code></pre>
      @if (copyable()) {
        <div class="code__bar" style="border-bottom:0;border-top:1px solid var(--night-line)">
          <button type="button" class="code__copy" (click)="copy()">
            {{ copied() ? 'Copié' : 'Copier' }}
          </button>
        </div>
      }
    </figure>
  `,
})
export class CodeBlock {
  readonly code = input.required<string>();
  readonly lang = input<string>('bash');
  readonly caption = input<string>('');
  readonly copyable = input<boolean>(true);

  protected readonly copied = signal(false);
  private readonly sanitizer = inject(DomSanitizer);

  protected readonly html = computed<SafeHtml>(() => {
    const grammar = Prism.languages[this.lang()] ?? Prism.languages.markup;
    return this.sanitizer.bypassSecurityTrustHtml(Prism.highlight(this.code(), grammar, this.lang()));
  });

  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.code());
      this.copied.set(true);
      setTimeout(() => this.copied.set(false), 1800);
    } catch {
      this.copied.set(false);
    }
  }
}
