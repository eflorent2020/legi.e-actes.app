import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { LegalShell } from '../ui/legal-shell';
import { LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';

export const routeMeta: RouteMeta = {
  title: 'Accessibilité : déclaration de conformité — mcp.e-actes.app',
  meta: [{ name: 'robots', content: 'noindex, follow' }],
};

@Component({
  selector: 'page-accessibilite',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, LegalShell],
  template: `
    <legi-legal-shell
      crumb="Accessibilité"
      eyebrow="Accessibilité numérique"
      [title]="'Accessibilité : où en est le service'"
      [lede]="'Déclaration établie conformément à l’article 47 de la loi n° 2005-102 et au référentiel général d’amélioration de l’accessibilité (RGAA 4.1). Le site est partiellement conforme : ce qui tient, ce qui coince, et la date de la prochaine correction.'"
      [chips]="['RGAA 4.1', 'Auto-évaluation + tests clavier', 'Signalement en 1 clic']"
    >
      <section>
        <h2>1. Résultats de test</h2>
        <p>
          Le site {{ site.domain }} est <strong>partiellement conforme</strong> au RGAA 4.1. Les critères non
          satisfaits sont listés au point 4. Aucun contenu essentiel n’est inaccessible : toutes les pages,
          toutes les données de l’API et tous les guides restent atteignables au clavier et au lecteur d’écran.
        </p>
        <dl class="kv">
          <dt>Méthode</dt>
          <dd>Vérification des gabarits, des contrastes, de la structure de titres, du focus visible, du zoom à 200 %, de la navigation sans pointeur ; lecture des pages avec un lecteur d’écran (NVDA / Firefox, VoiceOver / Safari).</dd>
          <dt>Pages testées</dt>
          <dd>Accueil, Fonctionnalités, Sources, Pour qui, Tarifs, Ressources et une fiche guide, Contact.</dd>
          <dt>Technologies</dt>
          <dd>Angular 22, AnalogJS (HTML pré-rendu), CSS natif. Le site fonctionne JavaScript désactivé pour la lecture du contenu, car les pages sont livrées en HTML statique.</dd>
          <dt>Date de test</dt>
          <dd>20 décembre 2026.</dd>
        </dl>
      </section>

      <section>
        <h2>2. Ce qui est garanti</h2>
        <ul class="ticks">
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Liens d’évitement</strong> en tête de page, structure de titres sans saut, régions <code class="inline-code">header</code>, <code class="inline-code">main</code>, <code class="inline-code">footer</code> et navigation intitulée.</span>
          </li>
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Focus visible</strong> sur tout élément interactif, ordre de tabulation logique, panneau mobile fermé par <kbd>Échap</kbd> et rendu <code class="inline-code">aria-expanded</code>.</span>
          </li>
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Icônes décoratives masquées</strong> (<code class="inline-code">aria-hidden</code>), icônes porteuses de sens accompagnées d’un libellé.</span>
          </li>
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Contrastes</strong> des textes courants au-dessus de 4,5:1, tailles en <code class="inline-code">rem</code>, mise en page utilisable jusqu’à 320 px de large et zoom 200 %.</span>
          </li>
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Mouvement réduit</strong> respecté : animations neutralisées quand le système le demande. Aucun son, aucune vidéo, aucun clignotement.</span>
          </li>
          <li>
            <legi-icon name="check" [size]="18" />
            <span><strong>Formulaires</strong> avec étiquettes persistantes, messages d’erreur textuels reliés au champ, indication de la valeur des champs désactivés.</span>
          </li>
        </ul>
      </section>

      <section>
        <h2>3. Contenu des tableaux et du code</h2>
        <p>
          Les tableaux du site — inventaire des corpus et couverture des fonds, sur la page Sources — sont
          de vrais tableaux : lignes d’en-tête, portées de groupe, version à défilement horizontal. Les blocs de code sont des <code class="inline-code">pre</code> textuels — un
          lecteur d’écran les lit, y compris les indentations. Les extraits d’API sont aussi publiés en JSON
          téléchargeable depuis la documentation, pour éviter de transcrire du code à l’oral.
        </p>
      </section>

      <section>
        <h2>4. Dérogations : ce qui reste à corriger</h2>
        <ul class="rule-list">
          <li>
            <legi-icon name="alert" [size]="18" />
            <span>
              <strong>Maquette d’interface de l’accueil</strong> — présentation en onglets non liée à son contenu
              au sens ARIA (<code class="inline-code">role="tablist"</code> sans liens
              <code class="inline-code">aria-controls</code> complets) ; le contenu reste lisible mais l’annonce
              du changement d’onglet n’est pas fiable.
              <em>Critère 7.3.</em>
            </span>
          </li>
          <li>
            <legi-icon name="alert" [size]="18" />
            <span>
              <strong>Textes courts en couleur faible</strong> — les sur-titres d’icônes et les mentions
              secondaires atteignent 4,5:1 en clair, pas toujours sur fond teinté.
              <em>Critère 3.3, relecture des pastilles en cours.</em>
            </span>
          </li>
          <li>
            <legi-icon name="alert" [size]="18" />
            <span>
              <strong>Déclaration et glossaire</strong> — cette page tient lieu de déclaration ; les termes
              techniques (RGAA, WCAG, ELI, NOR, DILA, PISTE) ne sont pas encore tous définis dans un glossaire
              dédié.
              <em>Critère 8.2 et 12.1.</em>
            </span>
          </li>
        </ul>
      </section>

      <section>
        <h2>5. Signaler un blocage, obtenir une version accessible</h2>
        <p>
          Si une page vous empêche d’accéder à une information, écrivez à
          <a [href]="'mailto:' + links.mail.support">{{ links.mail.support }}</a> en indiquant l’adresse de la
          page et le problème rencontré. Nous répondons sous quinze jours ouvrables et fournissons l’information
          par un moyen alternatif : texte brut, courriel, ou document au format demandé. Pour un usage
          professionnel lié à un dossier, la réponse prioritaire est de renvoyer directement la donnée depuis
          l’API, en texte simple.
        </p>
        <p>
          Vous pouvez aussi saisir le Défenseur des droits (article 78 de la loi du 11 février 2005) :
          7 rue Saint-Florentin, 75439 Paris cedex 08, ou <a href="https://www.defenseurdesdroits.fr" rel="noopener">defenseurdesdroits.fr</a>.
        </p>
      </section>

      <section>
        <h2>6. Amélioration continue</h2>
        <p>
          L’accessibilité est traitée comme un défaut : une non-conformité signalée entre dans la file du
          dépôt avec les autres anomalies. Prochaine revue complète du site : après l’ouverture de
          l’application de consultation, qui sera testée dès sa première version — un outil de travail pour des
          professionnels du droit n’a pas le droit d’être inégalitaire. Voir aussi la page
          <a [routerLink]="ROUTES.contact">Contact</a>.
        </p>
      </section>
    </legi-legal-shell>
  `,
})
export default class AccessibilitePage {
  protected readonly site = SITE;
  protected readonly links = LINKS;
  protected readonly ROUTES = ROUTES;
}
