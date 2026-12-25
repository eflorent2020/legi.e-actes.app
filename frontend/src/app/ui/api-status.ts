import { HttpClient } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, afterNextRender, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LegiIcon } from './icon';

type State = 'wait' | 'up' | 'down';

interface RuntimeConfig {
  apiUrl: string;
}

/**
 * L'état de l'API, lu au navigateur — jamais au pré-rendu.
 *
 * Le conteneur sert `/config.json` avec l'URL de l'API (voir frontend/Caddyfile) :
 * la même image tourne en local, en staging et en production. On sonde ensuite
 * `/healthz/readiness`, qui répond UP quand Postgres et Elasticsearch sont prêts.
 */
@Component({
  selector: 'alex-mcp-api-status',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [LegiIcon],
  styles: `
    :host {
      display: inline-flex;
    }
    .pill {
      display: inline-flex;
      align-items: center;
      gap: 0.55rem;
      border: 1px solid var(--night-line);
      background: rgba(255, 255, 255, 0.04);
      color: var(--night-text);
      border-radius: 999px;
      padding: 0.4rem 0.85rem;
      font-size: 0.75rem;
      font-weight: 550;
    }
    .pill b {
      font-weight: 650;
      color: var(--ok);
    }
    .pill[data-state='down'] b {
      color: #ff8f94;
    }
    .pill[data-state='wait'] b {
      color: var(--night-mute);
    }
    .host {
      font-family: var(--font-mono);
      color: var(--night-mute);
      font-size: 0.7rem;
    }
  `,
  template: `
    <span class="pill" [attr.data-state]="state()">
      <span
        class="status-dot"
        [class.status-dot--wait]="state() === 'wait'"
        [class.status-dot--down]="state() === 'down'"
      ></span>
      @switch (state()) {
        @case ('up') {
          API <b>opérationnelle</b>
        }
        @case ('down') {
          API <b>indisponible</b>
        }
        @default {
          API <b>vérification…</b>
        }
      }
    </span>
  `,
})
export class ApiStatus {
  protected readonly state = signal<State>('wait');
  private readonly http = inject(HttpClient);

  /** Le résultat de la sonde, pour les pages qui l'affichent en grand. */
  readonly detail = signal<string>('');

  constructor() {
    afterNextRender(() => void this.check());
  }

  private async check(): Promise<void> {
    try {
      const config = await firstValueFrom(this.http.get<RuntimeConfig>('/config.json'));
      const health = await firstValueFrom(
        this.http.get<{ status: string }>(`${config.apiUrl}/healthz/readiness`),
      );
      this.state.set(health.status === 'UP' ? 'up' : 'down');
      this.detail.set(config.apiUrl.replace(/^https?:\/\//, ''));
    } catch {
      this.state.set('down');
      this.detail.set('sonde injoignable');
    }
  }
}
