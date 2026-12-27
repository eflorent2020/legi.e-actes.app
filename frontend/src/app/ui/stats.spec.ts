import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { describe, expect, it } from 'vitest';

import { StatsStore, type Stats } from './stats';
import { NUMBERS } from '../content/site';
import { CORPORA_SERVED, DATASETS } from '../content/sources';

/** Le payload mesuré en production (docs/STATS.md §4). */
const PAYLOAD: Stats = {
  genere_le: '2026-12-27T18:00:00Z',
  legifrance: {
    articles: 1856641,
    articles_courants: 1842364,
    textes: 156751,
    textes_courants: 155880,
    codes: 111,
    codes_en_vigueur: 79,
    sections: 250950,
    listes_versions: 415011,
    par_nature: { ARRETE: 93010, DECRET: 57211, LOI: 3728, ORDONNANCE: 1493, CODE: 111 },
    dernier_import: '2026-12-26T22:49:50Z',
  },
  jurisprudence: {
    decisions: 219804,
    decisions_distinctes: 219791,
    cass: { decisions: 146754, dernier_import: '2026-12-20T11:02:31Z' },
    capp: { decisions: 73050, dernier_import: '2026-12-21T22:49:31Z' },
  },
  judilibre: {
    decisions: 2304623,
    par_juridiction: { cc: 572753, ca: 668940, tj: 826547, tcom: 233893, cph: 2490 },
    source: 'controle_distant',
    date_reference: '2026-12-26T23:10:43Z',
  },
};

const NF = new Intl.NumberFormat('fr-FR');
const tick = () => new Promise<void>((resolve) => setTimeout(resolve, 0));

function setup(): { store: StatsStore; http: HttpTestingController } {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  return { store: TestBed.inject(StatsStore), http: TestBed.inject(HttpTestingController) };
}

/** Déroule le fetch unique : /config.json puis /stats (ou une erreur réseau). */
async function charge(store: StatsStore, http: HttpTestingController, payload: Stats = PAYLOAD, erreur = false) {
  const fin = store.load();
  http.expectOne('/config.json').flush({ apiUrl: 'https://api.test' });
  await tick();
  const req = http.expectOne('https://api.test/stats');
  if (erreur) {
    req.error(new ErrorEvent('network'));
  } else {
    req.flush(payload);
  }
  await fin;
}

describe('StatsStore', () => {
  it('formate les chiffres en fr-FR et superpose les valeurs dynamiques', async () => {
    const { store, http } = setup();
    await charge(store, http);

    expect(store.homeNumbers().map((n) => n.value)).toEqual([
      NF.format(1856641),
      NF.format(156751),
      NF.format(219804),
      NF.format(2304623),
    ]);
    expect(store.articles()).toBe(NF.format(1856641));
    // les labels/notes du contenu statique sont conservés
    expect(store.homeNumbers().map((n) => n.label)).toEqual(NUMBERS.map((n) => n.label));
    http.verify();
  });

  it('retombe sur les chiffres statiques quand l’API est injoignable', async () => {
    const { store, http } = setup();
    await charge(store, http, PAYLOAD, true);

    expect(store.stats()).toBeNull();
    expect(store.homeNumbers().map((n) => n.value)).toEqual(NUMBERS.map((n) => n.value));
    expect(store.articles()).toBe(NUMBERS[0].value);
    // le contenu de /sources reste verbatim (pas de superposition sans payload)
    expect(store.corporaServed()).toEqual(CORPORA_SERVED);
    expect(store.datasets().map((d) => d.volume)).toEqual(DATASETS.map((d) => d.volume));
    http.verify();
  });

  it('retombe sur le chiffre statique de Judilibre quand decisions est null', async () => {
    const { store, http } = setup();
    await charge(store, http, {
      ...PAYLOAD,
      judilibre: { decisions: null, par_juridiction: null, source: 'indisponible', date_reference: null },
    });

    expect(store.homeNumbers()[3].value).toBe(NUMBERS[3].value);
    expect(store.homeNumbers()[3].note).toBe(NUMBERS[3].note);
    // les autres chiffres restent dynamiques
    expect(store.homeNumbers()[0].value).toBe(NF.format(1856641));
    http.verify();
  });

  it('adapte la note Judilibre à la source et à la date', async () => {
    const { store, http } = setup();
    await charge(store, http);
    expect(store.homeNumbers()[3].note).toBe('base officielle, contrôle du 26/12/2026');
    http.verify();
  });

  it('adapte la note Judilibre en mode copie locale', async () => {
    const { store, http } = setup();
    await charge(store, http, {
      ...PAYLOAD,
      judilibre: { ...PAYLOAD.judilibre, source: 'copie_locale' },
    });
    expect(store.homeNumbers()[3].note).toBe('copie locale synchronisée chaque nuit');
    http.verify();
  });

  it('ne fait qu’un seul fetch par session (load idempotent)', async () => {
    const { store, http } = setup();
    await charge(store, http);
    await store.load();
    await store.load();
    // aucune requête supplémentaire ouverte : le garde-fou a bloqué les rechargements
    http.verify();
  });

  it('superpose les chiffres par fond de /sources, sans toucher aux champs non mappés', async () => {
    const { store, http } = setup();
    await charge(store, http);

    const ds = store.datasets();
    const legi = ds.find((d) => d.id === 'legi')!;
    expect(legi.volume.find((v) => v.label === 'articles')!.value).toBe(NF.format(1856641));
    expect(legi.volume.find((v) => v.label === 'textes')!.value).toBe(NF.format(156751));
    expect(legi.volume.find((v) => v.label === 'sections')!.value).toBe(NF.format(250950));
    expect(legi.volume.find((v) => v.label === 'listes de versions')!.value).toBe(NF.format(415011));
    const judi = ds.find((d) => d.id === 'judilibre')!;
    expect(judi.volume.find((v) => v.label === 'décisions dans la base officielle')!.value).toBe(NF.format(2304623));
    expect(judi.volume.find((v) => v.label === 'paramètres de recherche')!.value).toBe('20');
    const cass = ds.find((d) => d.id === 'cass')!;
    expect(cass.volume.find((v) => v.label === 'décisions')!.value).toBe(NF.format(146754));
    const capp = ds.find((d) => d.id === 'capp')!;
    expect(capp.volume.find((v) => v.label === 'décisions')!.value).toBe(NF.format(73050));
    http.verify();
  });

  it('superpose la prose de l’inventaire (premier entier remplacé)', async () => {
    const { store, http } = setup();
    await charge(store, http);

    const served = store.corporaServed();
    const legi = served.find((c) => c.code === 'LEGI')!;
    expect(legi.what.startsWith(NF.format(1856641))).toBe(true);
    expect(legi.what).toContain('articles de codes et de textes');
    const casscapp = served.find((c) => c.code === 'CASS · CAPP')!;
    expect(casscapp.what).toContain(`${NF.format(219804)} décisions`);
    // JUDILIBRE n'a pas de nombre dans sa prose : inchangé
    expect(served.find((c) => c.code === 'JUDILIBRE')!.what).toBe(
      CORPORA_SERVED.find((c) => c.code === 'JUDILIBRE')!.what,
    );
    http.verify();
  });

  it('déclenche le fetch via afterNextRender au rendu (jamais au prérendu)', async () => {
    @Component({
      selector: 'alex-mcp-stats-host',
      changeDetection: ChangeDetectionStrategy.OnPush,
      template: '',
    })
    class Host {
      readonly store = inject(StatsStore);
    }

    TestBed.configureTestingModule({
      imports: [Host],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();

    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/config.json').flush({ apiUrl: 'https://api.test' });
    await fixture.whenStable();
    http.expectOne('https://api.test/stats').flush(PAYLOAD);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.componentInstance.store.stats()).not.toBeNull();
    http.verify();
  });
});
