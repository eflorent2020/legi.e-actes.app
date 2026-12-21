import { describe, expect, it } from 'vitest';

import { parseLink } from './link';

/**
 * `parseLink` est la seule fonction de `ui/` dont les tests sont justifiés par la règle
 * de complexité (voir `docs/FRONTEND.md`) : complexité cognitive 5 — donc sous le seuil —
 * mais elle contient une expression rationnelle, ce qui la rend éligible.
 *
 * Les balayages statiques du dépôt (icônes dessinées, balises déclarées dans `imports[]`,
 * backticks dans les gabarits, adresses internes résolues) ont été retirés : ils ne testent
 * aucune fonction.
 */
describe('parseLink', () => {
  it('l’ancre et la requête sortent du chemin', () => {
    expect(parseLink('/fonctionnalites#mcp')).toEqual({ external: false, route: '/fonctionnalites', fragment: 'mcp' });
    expect(parseLink('/ressources?c=Guide')).toEqual({ external: false, route: '/ressources', queryParams: { c: 'Guide' } });
    expect(parseLink('/ressources?c=Guide#ancre')).toEqual({
      external: false,
      route: '/ressources',
      fragment: 'ancre',
      queryParams: { c: 'Guide' },
    });
  });

  it('une URL complète sort du routage interne', () => {
    expect(parseLink('https://api.legi.e-actes.app/swagger-ui.html')).toEqual({
      external: true,
      route: 'https://api.legi.e-actes.app/swagger-ui.html',
    });
    expect(parseLink('http://exemple.fr/x?a=1#y').external).toBe(true);
  });

  it('la racine et les cas limites ne cassent pas', () => {
    expect(parseLink('/').route).toBe('/');
    expect(parseLink('/').fragment).toBeUndefined();
    expect(parseLink('').route).toBe('/');
    expect(parseLink('#mcp')).toMatchObject({ route: '/', fragment: 'mcp' });
  });
});
