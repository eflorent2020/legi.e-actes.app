import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { LegalShell } from '../ui/legal-shell';
import { LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Confidentialité et données personnelles — mcp.alex-app.fr',
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

@Component({
  selector: 'page-confidentialite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, LegalShell],
  template: `
    <alex-mcp-legal-shell
      crumb="Confidentialité"
      eyebrow="Données personnelles"
      title="Ce que le site sait de vous : presque rien"
      [lede]="'Aucun cookie de mesure d’audience, aucun traceur publicitaire, aucune police chargée depuis un tiers. Le serveur ne stocke pas les recherches de votre assistant : il ne garde que votre volume d’utilisation. Le code est ouvert, vous pouvez le vérifier.'"
      [chips]="['Zéro cookie publicitaire', 'Polices auto-hébergées', 'RGPD — règlement (UE) 2016/679']"
    >
      <section>
        <h2>1. Responsables des traitements</h2>
        <p>
          Le site {{ site.domain }} et l’API {{ links.api.replace('https://', '') }} sont exploités par
          l’éditeur du site, dont les coordonnées figurent dans les
          <a [routerLink]="ROUTES.mentionsLegales">mentions légales</a>. Interlocuteur protection des données :
          <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a>.
        </p>
      </section>

      <section>
        <h2>2. Ce que le site vitrine ne fait pas</h2>
        <ul class="ticks">
          <li>
            <alex-mcp-icon name="check" [size]="18" />
            <span>Il ne dépose <strong>aucun cookie</strong> de mesure d’audience, de session publicitaire ou de profilage.</span>
          </li>
          <li>
            <alex-mcp-icon name="check" [size]="18" />
            <span>Il n’appelle <strong>aucun tiers</strong> : ni Google Fonts, ni CDN, ni widget de réseau social, ni régie.</span>
          </li>
          <li>
            <alex-mcp-icon name="check" [size]="18" />
            <span>Les liens « Nous écrire » <strong>n’envoient rien à un serveur</strong> : ils préparent un courriel dans votre logiciel de messagerie. Rien n’est enregistré de notre côté.</span>
          </li>
          <li>
            <alex-mcp-icon name="check" [size]="18" />
            <span>Les pages sont pré-rendues : aucun traitement côté serveur ne dépend de votre navigation.</span>
          </li>
        </ul>
      </section>

      <section>
        <h2>3. Les recherches de votre assistant</h2>
        <p>
          Quand votre assistant interroge le serveur MCP, il transmet des références et des questions de
          droit : un article, une notion, une période. Le serveur y répond, puis les oublie.
        </p>
        <dl class="kv">
          <dt>Ce qui est conservé</dt>
          <dd>le volume d’utilisation de votre compte (le nombre de requêtes), pour appliquer votre quota.</dd>
          <dt>Ce qui n’est pas conservé</dt>
          <dd>le contenu des recherches, les textes et les décisions consultés. Aucune recherche n’est stockée.</dd>
          <dt>Ce qui n’est pas transmis</dt>
          <dd>aucune donnée personnelle n’est transmise à un tiers par le serveur.</dd>
          <dt>Vérifiable</dt>
          <dd>
            le logiciel est open source : son
            <a [href]="links.code" rel="noopener">code</a> montre ce que le serveur conserve, et ce qu’il ne
            conserve pas.
          </dd>
          <dt>Base légale</dt>
          <dd>exécution du contrat (quota de l’abonnement).</dd>
        </dl>
      </section>

      <section>
        <h2>4. Données juridiques diffusées</h2>
        <p>
          Les décisions de justice servies par l’API sont <strong>pseudonymisées à la source</strong> : les noms
          des parties sont retirés par la Cour de cassation avant publication. Le service n’ajoute aucune donnée de
          personnalité et ne constitue aucun fichier de personnes : nous redistribuons des documents publics,
          nous ne construisons pas de profils.
        </p>
        <p>
          Lorsqu’un relais est demandé à l’API JUDILIBRE officielle, la requête part vers la Cour de cassation
          dans les conditions de ce service public ; notre cache interne conserve la réponse sept jours pour
          économiser le quota partagé.
        </p>
      </section>

      <section>
        <h2>5. Votre compte alex-app.fr</h2>
        <p>
          L’accès au serveur MCP passe par un compte alex-app.fr et sa clé d’accès, qui sert à réguler
          l’accès au service. Le compte regroupe : identité de l’abonné (nom, courriel, structure,
          coordonnées de facturation), clé d’accès, et volume d’utilisation. Il ne contient aucun dossier ni
          aucune recherche. Base légale : exécution du contrat.
          Durées : trois ans après la fin de la relation commerciale pour les pièces de facturation,
          suppression sur demande pour le reste. Aucun paiement n’est traité par le site : un prestataire de
          paiement héberge les données cartes, nous n’y avons jamais accès.
        </p>
      </section>

      <section>
        <h2>6. Vos droits</h2>
        <p>
          Accès, rectification, effacement, limitation, opposition, portabilité, directives post-mortem :
          <a [href]="'mailto:' + links.mail.privacy">{{ links.mail.privacy }}</a>, réponse sous trente jours,
          copie d’un justificatif d’identité si un doute subsiste. Vous pouvez saisir la CNIL
          (3 place de Fontenoy, TSA 80715, 75334 Paris cedex 07) sans nous prévenir auparavant.
        </p>
        <p>
          Sur le site vitrine, exercer ces droits est simple : nous ne conservons rien à supprimer.
        </p>
      </section>

      <section>
        <h2>7. Sécurité</h2>
        <ul>
          <li>Chiffrement TLS de bout en bout, certificants automatiques, redirection forcée vers HTTPS.</li>
          <li>Serveurs de données (PostgreSQL, Elasticsearch) isolés sur un réseau privé interne, jamais exposés.</li>
          <li>Secrets hors du dépôt, dans un fichier d’environnement sur l’hôte ; images conteneurisées sans secret embarqué.</li>
          <li>Sauvegardes chiffrées, tests de restauration périodiques.</li>
        </ul>
      </section>

      <section>
        <h2>8. Sous-traitants</h2>
        <p>
          Un hébergeur pour la machine, un bureau d’enregistrement pour les noms de domaine, un autorité de
          certification (Let’s Encrypt), et — pour les abonnements — un prestataire de paiement. Liste tenue à
          jour sur demande, y compris pour un contrat en cours.
        </p>
      </section>

      <section>
        <h2>9. Version du document</h2>
        <p>
          Dernière révision : 20 décembre 2026. Les changements materiels sont annoncés sur cette page et, pour
          les abonnés, par courriel trente jours avant entrée en vigueur.
        </p>
      </section>
    </alex-mcp-legal-shell>
  `,
})
export default class ConfidentialitePage {
  protected readonly site = SITE;
  protected readonly links = LINKS;
  protected readonly ROUTES = ROUTES;
}
