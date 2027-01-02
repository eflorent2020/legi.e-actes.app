import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { LegalShell } from '../ui/legal-shell';
import { EDITOR, HOST, LICENSE, LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Mentions légales — mcp.alex-app.fr',
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

@Component({
  selector: 'page-mentions-legales',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, LegalShell],
  template: `
    <alex-mcp-legal-shell
      crumb="Mentions légales"
      eyebrow="Informations légales"
      title="Mentions légales"
      [lede]="
        'Site édité à l’adresse ' +
        site.domain +
        ' — service indépendant de diffusion des données publiques du droit français. Document en date du 21 décembre 2026.'
      "
    >
      <section>
        <h2>1. Éditeur du site</h2>
        <dl class="kv">
          <dt>Éditeur</dt>
          <dd>{{ editor.name }}, {{ editor.profession }}</dd>
          <dt>Adresse</dt>
          <dd>{{ editor.address }}</dd>
          <dt>E-mail</dt>
          <dd><a [href]="'mailto:' + editor.email">{{ editor.email }}</a></dd>
          <dt>Identification</dt>
          <dd>
            SIREN {{ editor.siren }} — TVA intracommunautaire {{ editor.vat }}
          </dd>
          <dt>Directeur de la publication</dt>
          <dd>{{ editor.director }}</dd>
          <dt>Service</dt>
          <dd>
            <code class="inline-code">{{ site.domain }}</code> (site et application),
            <code class="inline-code">api.mcp.alex-app.fr</code> (API et contrats)
          </dd>
        </dl>
        <p>
          La publication est celle d’un professionnel : l’éditeur est un avocat inscrit au Barreau de Lyon,
          exerçant à titre individuel. L’adresse ci-dessus répond aussi aux demandes techniques ; celle
          consacrée aux données personnelles et aux signalements est
          <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a>.
        </p>
      </section>

      <section>
        <h2>2. Hébergement</h2>
        <dl class="kv">
          <dt>Hébergeur</dt>
          <dd>{{ host.name }}, {{ host.form }}</dd>
          <dt>Capital social</dt>
          <dd>{{ host.capital }}</dd>
          <dt>Siège et adresse d’hébergement</dt>
          <dd>{{ host.address }}</dd>
        </dl>
        <p>
          Les données sont stockées et traitées dans l’Union européenne. Le service ne recourt à aucun CDN
          tiers, à aucun service d’analyse d’audience et à aucun réseau publicitaire : les polices sont servies
          par le site lui-même. Le site ne dépose pas de cookie, à l’exception d’éventuels cookies strictement
          nécessaires si un espace de compte est ouvert.
        </p>
      </section>

      <section>
        <h2>3. Exploitation technique</h2>
        <p>
          Le site et l’API sont déployés et exploités par l’éditeur : conteneurs Docker (une application
          Spring Boot, PostgreSQL, Elasticsearch), serveur Caddy en bordure pour le terminal TLS et les
          certificats Let’s Encrypt, sauvegardes sur disque hôte. Le détail figure dans
          <code class="inline-code">DEPLOY.md</code> du dépôt
          <a [href]="links.code" rel="noopener">eflorent2020/legi.e-actes.app</a>, dont le code est ouvert.
        </p>
      </section>

      <section>
        <h2>4. Nature des données diffusées</h2>
        <p>
          Les textes proviennent des archives ouvertes publiées par la <strong>Direction de l’information
          légale et administrative (DILA)</strong> au titre de la licence ouverte Etalab, et les décisions de
          la <strong>Cour de cassation</strong> via l’API JUDILIBRE et les fonds CASS/CAPP. Ces données sont
          publiques.
        </p>
        <ul>
          <li>Le service ne produit pas le droit : il le transporte, le conserve et le rend consultable par logiciel.</li>
          <li>La version faisant foi demeure celle publiée dans ses conditions officielles par la DILA et Légifrance.</li>
          <li>Le service ne délivre <strong>aucun conseil juridique</strong> et ne se substitue pas à un professionnel.</li>
        </ul>
      </section>

      <section>
        <h2>5. Absence de lien institutionnel</h2>
        <p>
          {{ site.name }} est un service indépendant. Il n’est ni édité, ni validé, ni sponsorisé par la
          Direction de l’information légale et administrative, Légifrance, le Gouvernement, la Cour de
          cassation ou le Conseil d’État. Les marques et dénominations citées appartiennent à leurs
          titulaires et ne sont mentionnées que pour décrire la source et la compatibilité des formats.
        </p>
      </section>

      <section>
        <h2>6. Propriété intellectuelle</h2>
        <p>
          Les contenus de source publique (textes, décisions, métadonnées) ne sont pas protégés par un
          droit d’auteur de notre fait. La création du site — rédaction, identité visuelle, code — est
          protégée. Le code du site et du serveur est un logiciel libre, publié
          <a [href]="links.code" rel="noopener">sur GitHub</a> sous la
          <a [href]="license.url" rel="noopener"
            ><abbr title="GNU Affero General Public License">licence publique générale GNU Affero</abbr>, version 3</a
          >
          (AGPLv3) : chacun peut l’utiliser, l’étudier, le modifier et le redistribuer, à condition que toute
          version redistribuée — modifiée ou non — reste publiée sous la même licence, avec son code source.
          La même obligation de source s’applique aux versions modifiées exploitées en service sur un réseau
          (section 13).
          Le texte de la licence fait foi ; il figure dans le fichier
          <a [href]="links.code + '/blob/HEAD/LICENSE'" rel="noopener"><code>LICENSE</code></a> du dépôt.
        </p>
      </section>

      <section>
        <h2>7. Responsabilité</h2>
        <ul>
          <li>Le service est fourni avec une exigence d’exactitude, sans garantie absolue : une indisponibilité, un retard d’import ou une divergence avec la source reste possible.</li>
          <li>Sont exclus les dommages indirects résultant d’un usage professionnel des données (décision, rédaction d’un acte, dépôt de mémoire) sans vérification auprès de la source officielle.</li>
          <li>Les opérations non encore implémentées répondent <code class="inline-code">501 Not Implemented</code> : aucune réponse ne vaut opération servie.</li>
          <li>Tout signalement d’inexactitude est traité via <a [href]="'mailto:' + links.mail.contact">{{ links.mail.contact }}</a>.</li>
        </ul>
      </section>

      <section>
        <h2>8. Abonnements et facturation</h2>
        <p>
          Les conditions générales de vente et de service seront publiées à l’ouverture des comptes payants.
          Les tarifs affichés sur la page
          <a [routerLink]="ROUTES.tarifs">Tarifs</a> sont des tarifs de lancement présentés comme tels.
          Aucun médiateur de la consommation n’est désigné à ce jour : la désignation figurera dans ces
          conditions. Loi applicable : droit français. Juridiction : tribunaux compétents du lieu du siège de
          l’éditeur, à Lyon.
        </p>
      </section>

      <section>
        <h2>9. Signalement</h2>
        <p>
          Contenu illicite, erreur de donnée, demande de retrait d’une décision qui ne devrait plus être
          diffusée : écrivez à <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a> ou à
          <a [href]="'mailto:' + editor.email">{{ editor.email }}</a> en précisant l’identifiant (par exemple
          <code class="inline-code">LEGIARTI…</code> ou <code class="inline-code">JURITEXT…</code>). Accusé de
          réception sous 72 heures ouvrées.
        </p>
      </section>
    </alex-mcp-legal-shell>
  `,
})
export default class MentionsLegalesPage {
  protected readonly site = SITE;
  protected readonly links = LINKS;
  protected readonly license = LICENSE;
  protected readonly editor = EDITOR;
  protected readonly host = HOST;
  protected readonly ROUTES = ROUTES;
}
