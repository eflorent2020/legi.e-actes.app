import { Component, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { RouterOutlet } from '@angular/router';
import { firstValueFrom } from 'rxjs';

/** Runtime settings served by the container at /config.json (see frontend/Caddyfile). */
interface RuntimeConfig {
  apiUrl: string;
}

@Component({
  imports: [RouterOutlet],
  selector: 'app-root',
  styleUrl: './app.scss',
  templateUrl: './app.html',
})
export class App {
  private readonly http = inject(HttpClient);
  protected readonly apiUrl = signal('');
  protected readonly apiStatus = signal('checking…');

  constructor() {
    void this.checkApi();
  }

  private async checkApi(): Promise<void> {
    try {
      const config = await firstValueFrom(this.http.get<RuntimeConfig>('/config.json'));
      this.apiUrl.set(config.apiUrl);
      const health = await firstValueFrom(
        this.http.get<{ status: string }>(`${config.apiUrl}/healthz/readiness`),
      );
      this.apiStatus.set(health.status);
    } catch {
      this.apiStatus.set('unreachable');
    }
  }
}
