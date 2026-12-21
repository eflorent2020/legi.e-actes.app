import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { LegiIcon } from './icon';

type Tab = 'article' | 'decision' | 'mcp';

interface Result {
  title: string;
  text: string;
  ids: string[];
}

const RESULTS: Record<Tab, { query: string; meta: string; results: Result[]; foot: string }> = {
  article: {
    query: 'code civil · article 1240',
    meta: 'vig. au 20/12/2026',
    results: [
      {
        title: 'Article 1240 — Code civil',
        text: 'Tout fait quelconque de l’homme, qui cause à autrui un dommage, oblige celui par la faute duquel il est arrivé à le réparer.',
        ids: ['LEGIARTI000032041571', 'eli/fr/j_or/Code_civil_04-05-2023'],
      },
      {
        title: 'Article 1241 — Code civil',
        text: 'Chacun est responsable du dommage qu’il a causé non seulement par son fait, mais encore par sa négligence ou par son imprudence.',
        ids: ['LEGIARTI000032041569'],
      },
      {
        title: 'Loi n° 2016-1547 du 18 nov. 2016',
        text: 'Texte porteur de la renumérotation : 17 articles modifiés, version consolidée au 1ᵉʳ octobre 2016.',
        ids: ['LEGITEXT000033389597'],
      },
    ],
    foot: 'POST /legifrance/consult/getArticle · 200 · 11 ms',
  },
  decision: {
    query: 'choses sans vie · responsabilité · 2018 → 2026',
    meta: 'chambre civile 2',
    results: [
      {
        title: 'Cass. 2ᵉ civ. — solution de rejet',
        text: 'Réponse sur le fondement de l’article 1243 (ancien 1385) : la garde de la chose sans vie et le lien de causalité.',
        ids: ['JURITEXT0000…', 'chamber=civ2', 'sort=date desc'],
      },
      {
        title: 'C. app. Paris — pôle 5, 2ᵉ ch.',
        text: 'Confirme : le défendeur n’avait pas la garde de la chose, la charge de la preuve reste au demandeur.',
        ids: ['JURITEXT0000…', 'publication=b'],
      },
      {
        title: 'Textes appliqués par la décision',
        text: 'Deux visas, dont l’article 1240 du Code civil — accessibles par la zone « textes appliqués » de Judilibre.',
        ids: ['resolve_references=true'],
      },
    ],
    foot: 'GET /judilibre/search · 200 · cache 7 j',
  },
  mcp: {
    query: '« Quelle jurisprudence sur la garde des choses sans vie ? »',
    meta: '7 outils',
    results: [
      {
        title: 'jurisprudence_question',
        text: 'Deux appels dédupliqués : les décisions publiées les plus pertinentes, puis les plus récentes — avec chambre, date, solution.',
        ids: ['tools/call', 'judilibre'],
      },
      {
        title: 'legifrance_consulter',
        text: 'Le texte de l’article à la date demandée, découpé si nécessaire, curseur de reprise à la fin du morceau.',
        ids: ['id=LEGIARTI…', 'debut=4200'],
      },
      {
        title: 'Réponse formatée en français',
        text: '« Article 1243 du code civil, version en vigueur au 1ᵉʳ octobre 2016 (LEGIARTI000032041559)… » — la référence voyage avec la réponse.',
        ids: ['texte', 'référence', 'date'],
      },
    ],
    foot: 'POST /mcp · tools/list · aucune authentification',
  },
};

/**
 * La maquette du produit, en accueil : même écran que l'application, trois
 * usages. Contenu d'exemple, posé sur le vrai contrat.
 */
@Component({
  selector: 'legi-console',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [LegiIcon],
  template: `
    <div class="console">
      <div class="console__bar">
        <span class="console__dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span class="console__url">mcp.e-actes.app · application &amp; API</span>
      </div>

      <div class="console__tabs" role="tablist" aria-label="Usages illustrés">
        @for (tab of tabs; track tab.id) {
          <button
            type="button"
            role="tab"
            class="console__tab"
            [class.is-active]="active() === tab.id"
            [attr.aria-selected]="active() === tab.id"
            (click)="active.set(tab.id)"
          >
            {{ tab.label }}
          </button>
        }
      </div>

      <div class="console__body">
        <p class="console__query">
          <span aria-hidden="true">›</span>
          <span>{{ current().query }}</span>
          <em>{{ current().meta }}</em>
        </p>
        <ul class="console__list">
          @for (result of current().results; track result.title; let first = $first) {
            <li class="console__item" [attr.data-active]="first ? 'true' : 'false'">
              <h5>{{ result.title }}</h5>
              <p>{{ result.text }}</p>
              <span class="console__ids">
                @for (id of result.ids; track id) {
                  <span class="console__id">{{ id }}</span>
                }
              </span>
            </li>
          }
        </ul>
      </div>

      <div class="console__foot">
        <span><b>200</b> {{ current().foot }}</span>
        <span>écran de démonstration</span>
      </div>
    </div>
  `,
})
export class ConsoleMock {
  protected readonly tabs: { id: Tab; label: string }[] = [
    { id: 'article', label: 'Un article' },
    { id: 'decision', label: 'Une décision' },
    { id: 'mcp', label: 'Un assistant' },
  ];

  protected readonly active = signal<Tab>('article');
  protected readonly current = () => RESULTS[this.active()];
}
