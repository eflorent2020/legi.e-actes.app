import { ChangeDetectionStrategy, Component } from '@angular/core';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { LegalShell } from '../ui/legal-shell';
import { LINKS } from '../content/site';
import licenseText from '../../content/licence-agplv3.txt?raw';

export const routeMeta: RouteMeta = {
  title: 'Licence AGPLv3 du code source — mcp.alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        'Le code source de mcp.alex-app.fr est un logiciel libre publié sous GNU Affero GPL v3. Texte officiel intégral de la licence et lien vers le dépôt du serveur MCP.',
    },
  ],
};

/**
 * Licence du code source, même présentation que www.alex-app.fr/licence. Le texte est la version
 * officielle verbatim de gnu.org (src/content/licence-agplv3.txt) ; public/licence/LICENSE.md en est
 * la copie téléchargeable. Les deux fichiers doivent rester identiques, caractère pour caractère.
 */
@Component({
  selector: 'page-licence',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [LegiIcon, LegalShell],
  template: `
    <alex-mcp-legal-shell
      crumb="Licence"
      eyebrow="Code source"
      title="Licence AGPLv3"
      [lede]="
        'Le serveur MCP est un logiciel libre : vous pouvez l’utiliser, l’étudier, le modifier et le redistribuer. Le texte officiel ci-dessous fait foi.'
      "
    >
      <section>
        <h2>AGPL-3.0-only</h2>
        <p>
          Le dépôt du serveur MCP est publié sous licence GNU Affero General Public License v3,
          sans clause « or later » (AGPL-3.0-only), avec son fichier
          <a [href]="links.code + '/blob/HEAD/LICENSE'" rel="noopener">LICENSE</a>. La marque
          alex-app.fr et les contenus rédactionnels de ce site ne sont pas couverts par cette
          licence.
        </p>
        <p class="cluster">
          <a class="btn btn--secondary" [href]="links.code" rel="noopener">
            Code source <alex-mcp-icon name="external" [size]="13" />
          </a>
          <a class="btn btn--secondary" href="/licence/LICENSE.md" download>
            Télécharger LICENSE.md
          </a>
          <a class="btn btn--secondary" href="https://www.gnu.org/licenses/agpl-3.0.html" rel="noopener">
            Texte officiel sur gnu.org <alex-mcp-icon name="external" [size]="13" />
          </a>
        </p>
      </section>

      <section>
        <h2>Texte intégral — anglais, version officielle</h2>
        <pre class="licence__text">{{ licenseText }}</pre>
      </section>
    </alex-mcp-legal-shell>
  `,
})
export default class LicencePage {
  protected readonly links = LINKS;
  protected readonly licenseText = licenseText;
}
