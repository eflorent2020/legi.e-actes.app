/**
 * Adresses internes du site. Une même donnée peut porter une ancre
 * (`/fonctionnalites#mcp`) ou une requête (`/ressources?c=Guide`) : `routerLink`
 * n’interprète ni `#` ni `?` — ils finissent encodés dans le chemin
 * (`/fonctionnalites%23mcp`, page introuvable). Le fragment et les paramètres se
 * passent séparément, ce que fait ce découpage.
 */

import { LINKS } from '../content/site';

export interface ParsedLink {
  /** Une URL complète (http(s) ou mailto) pointe hors du site : elle se rend avec `href`. */
  external: boolean;
  route: string;
  fragment?: string;
  queryParams?: Record<string, string>;
}

export function parseLink(path: string): ParsedLink {
  if (/^(https?:\/\/|mailto:)/i.test(path)) return { external: true, route: path };

  const [beforeFragment, fragment] = path.split('#');
  const [route, search] = beforeFragment.split('?');
  const params = search ? Object.fromEntries(new URLSearchParams(search).entries()) : {};

  return {
    external: false,
    route: route || '/',
    fragment: fragment || undefined,
    queryParams: Object.keys(params).length ? params : undefined,
  };
}

/** Un lien « nous écrire » : ouvre la messagerie du visiteur, objet pré-rempli. */
export function mailHref(subject: string): string {
  return `mailto:${LINKS.mail.contact}?subject=${encodeURIComponent(subject)}`;
}
