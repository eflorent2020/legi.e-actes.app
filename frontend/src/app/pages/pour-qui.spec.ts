import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, RouterOutlet } from '@angular/router';
import { describe, expect, it } from 'vitest';

import PourQuiPage from './pour-qui.page';
import { PLANS } from '../content/plans';

/**
 * Seule la fonction au-dessus du seuil est testée ici (règle de complexité, voir
 * `docs/FRONTEND.md`) : le constructeur des paliers de consommation, complexité
 * cognitive 7 — il résout chaque palier vers une offre de `content/plans.ts`, calcule
 * le prix selon la périodicité, et lève si un palier ne correspond plus à aucune offre.
 *
 * Les tests des onglets ouverts par l’ancre ont été retirés : leur sujet (l’initialisation
 * d’un signal depuis le fragment) est sous le seuil et ne contient aucune expression
 * rationnelle.
 */
@Component({
  selector: 'alex-mcp-test-host',
  imports: [RouterOutlet],
  template: '<router-outlet />',
})
class TestHost {}

async function visit(): Promise<HTMLElement> {
  TestBed.configureTestingModule({
    imports: [TestHost],
    providers: [provideRouter([{ path: 'pour-qui', component: PourQuiPage }])],
  });
  const fixture = TestBed.createComponent(TestHost);
  fixture.detectChanges();
  await TestBed.inject(Router).navigate(['/pour-qui']);
  await fixture.whenStable();
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('paliers de consommation (complexité cognitive 7)', () => {
  it('chaque palier rend l’offre correspondante, jamais un identifiant brut', async () => {
    const root = await visit();
    const cards = [...root.querySelectorAll<HTMLElement>('.volumes .card')];
    expect(cards.length, 'aucun palier rendu').toBeGreaterThan(0);

    const names = PLANS.map((plan) => plan.name);
    for (const card of cards) {
      const name = card.querySelector('.card__meta.mono')?.textContent?.trim() ?? '';
      expect(names, `palier « ${name} » : ce n’est pas une offre de content/plans.ts`).toContain(name);

      const plan = PLANS.find((candidate) => candidate.name === name);
      const price = card.querySelector('.price')?.textContent?.trim() ?? '';
      expect(price, `palier « ${name} » : prix incohérent avec l’offre`).toBe(
        plan?.monthly === 0 ? 'Gratuit' : `${plan?.monthly} €`,
      );
      expect(card.querySelector('.textlink')?.textContent, `palier « ${name} » : sans action`).toBeTruthy();
    }
  });
});
