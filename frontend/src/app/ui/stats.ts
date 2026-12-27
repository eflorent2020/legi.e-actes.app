import { HttpClient } from '@angular/common/http';
import { Injectable, afterNextRender, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { NUMBERS } from '../content/site';
import { CORPORA_SERVED, DATASETS } from '../content/sources';

/** La réponse de `GET /stats` (docs/STATS.md §4), clés en français. */
export interface Stats {
  genere_le: string;
  legifrance: {
    articles: number;
    articles_courants: number;
    textes: number;
    textes_courants: number;
    codes: number;
    codes_en_vigueur: number;
    sections: number;
    listes_versions: number;
    par_nature: Record<string, number>;
    dernier_import: string | null;
  };
  jurisprudence: {
    decisions: number;
    decisions_distinctes: number;
    cass: { decisions: number; dernier_import: string | null };
    capp: { decisions: number; dernier_import: string | null };
  };
  judilibre: {
    decisions: number | null;
    par_juridiction: Record<string, number> | null;
    source: 'controle_distant' | 'copie_locale' | 'indisponible';
    date_reference: string | null;
  };
}

interface RuntimeConfig {
  apiUrl: string;
}

/** Un chiffre affiché : valeur formatée, label et note (ceux du contenu statique). */
export interface StatNumber {
  value: string;
  label: string;
  note: string;
}

/**
 * Les statistiques de la plateforme, lues au navigateur — jamais au pré-rendu.
 *
 * Comme {@link ApiStatus}, le conteneur sert `/config.json` avec l'URL de l'API ; on lit ensuite
 * `GET ${apiUrl}/stats` (cache HTTP 24 h côté API). Un seul fetch par session : le service est
 * `providedIn: 'root'` et `load()` est idempotent. Tant que la réponse n'est pas là (ou en cas d'erreur,
 * ou quand un champ est `null`), les pages retombent sur les chiffres statiques du contenu : le HTML
 * pré-rendu les conserve (SEO, pas de layout shift).
 */
@Injectable({ providedIn: 'root' })
export class StatsStore {
  private readonly http = inject(HttpClient);
  private readonly _stats = signal<Stats | null>(null);
  /** Le payload brut, ou `null` tant qu'il n'est pas chargé (repli statique). */
  readonly stats = this._stats.asReadonly();

  private readonly nf = new Intl.NumberFormat('fr-FR');
  private readonly df = new Intl.DateTimeFormat('fr-FR', {
    timeZone: 'UTC',
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
  });
  private started = false;

  constructor() {
    afterNextRender(() => void this.load());
  }

  /** Charge `/stats` une seule fois ; silencieux en cas d'erreur (repli statique). */
  async load(): Promise<void> {
    if (this.started) {
      return;
    }
    this.started = true;
    try {
      const config = await firstValueFrom(this.http.get<RuntimeConfig>('/config.json'));
      const payload = await firstValueFrom(this.http.get<Stats>(`${config.apiUrl}/stats`));
      this._stats.set(payload);
    } catch {
      this._stats.set(null);
    }
  }

  /** Les quatre chiffres de l'accueil, dynamiques avec repli sur `NUMBERS`. */
  readonly homeNumbers = computed<StatNumber[]>(() => {
    const s = this.stats();
    return NUMBERS.map((n) => ({ ...n, value: this.homeValue(s, n.label, n.value), note: this.homeNote(s, n.label, n.note) }));
  });

  /** Le nombre d'articles formaté, pour la prose de l'accueil (repli statique). */
  readonly articles = computed<string>(() => {
    const v = this.stats()?.legifrance?.articles;
    return v != null ? this.nf.format(v) : NUMBERS[0].value;
  });

  /** Les fiches de `/sources`, chiffres par fond dynamiques avec repli sur `DATASETS`. */
  readonly datasets = computed(() => {
    const s = this.stats();
    return DATASETS.map((d) => ({
      ...d,
      volume: d.volume.map((v) => ({ ...v, value: this.volumeValue(s, d.id, v.label, v.value) })),
    }));
  });

  /** L'inventaire de `/sources`, prose dynamique avec repli sur `CORPORA_SERVED`. */
  readonly corporaServed = computed(() => {
    const s = this.stats();
    return CORPORA_SERVED.map((c) => {
      if (s && c.code === 'LEGI' && s.legifrance?.articles != null) {
        return { ...c, what: this.replaceFirstNumber(c.what, this.nf.format(s.legifrance.articles)) };
      }
      if (s && c.code === 'CASS · CAPP' && s.jurisprudence?.decisions != null) {
        return { ...c, what: this.replaceFirstNumber(c.what, this.nf.format(s.jurisprudence.decisions)) };
      }
      return c;
    });
  });

  /** Accès aux chiffres de l'accueil par label (le contenu statique reste la source des labels/notes). */
  private readonly homeKeys: Record<string, (s: Stats) => number | null | undefined> = {
    'articles de codes et de textes': (s) => s.legifrance?.articles,
    'lois, ordonnances, décrets, arrêtés': (s) => s.legifrance?.textes,
    'arrêts sélectionnés': (s) => s.jurisprudence?.decisions,
    'décisions dans Judilibre': (s) => s.judilibre?.decisions,
  };

  private homeValue(s: Stats | null, label: string, fallback: string): string {
    const get = this.homeKeys[label];
    const v = s && get ? get(s) : null;
    return v != null ? this.nf.format(v) : fallback;
  }

  /** La note Judilibre s'adapte à la source et à la date du chiffre ; sinon note statique. */
  private homeNote(s: Stats | null, label: string, fallback: string): string {
    if (label !== 'décisions dans Judilibre' || !s || s.judilibre?.decisions == null) {
      return fallback;
    }
    const j = s.judilibre;
    if (j.source === 'controle_distant' && j.date_reference) {
      return `base officielle, contrôle du ${this.df.format(new Date(j.date_reference))}`;
    }
    if (j.source === 'copie_locale') {
      return 'copie locale synchronisée chaque nuit';
    }
    return fallback;
  }

  /** Accès aux chiffres par fond de `/sources` par `id:label`. */
  private readonly volumeKeys: Record<string, (s: Stats) => number | null | undefined> = {
    'judilibre:décisions dans la base officielle': (s) => s.judilibre?.decisions,
    'legi:articles': (s) => s.legifrance?.articles,
    'legi:textes': (s) => s.legifrance?.textes,
    'legi:sections': (s) => s.legifrance?.sections,
    'legi:listes de versions': (s) => s.legifrance?.listes_versions,
    'cass:décisions': (s) => s.jurisprudence?.cass?.decisions,
    'capp:décisions': (s) => s.jurisprudence?.capp?.decisions,
  };

  private volumeValue(s: Stats | null, id: string, label: string, fallback: string): string {
    const get = this.volumeKeys[`${id}:${label}`];
    const v = s && get ? get(s) : null;
    return v != null ? this.nf.format(v) : fallback;
  }

  /** Remplace le premier entier (groupé ou non) d'un texte par la valeur formatée. */
  private replaceFirstNumber(text: string, formatted: string): string {
    return text.replace(/\d[\d\u00a0\u202f ]*\d|\d/, formatted);
  }
}
