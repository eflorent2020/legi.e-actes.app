import {
  ChangeDetectionStrategy,
  Component,
  Injector,
  afterNextRender,
  effect,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { injectQuery, type RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList } from '../ui/blocks';
import { parseLink } from '../ui/link';
import { LINKS, SITE } from '../content/site';
import { ROUTES } from '../content/routes';
import { PLANS } from '../content/plans';
import { TECH_FAQ } from '../content/faq';

/** Les motifs proposés par le formulaire. `?s=` reprend l'une de ces valeurs. */
type Reason = 'support' | 'devis' | 'correction' | 'autre';

interface Option {
  value: Reason;
  label: string;
  hint: string;
}

interface Channel {
  icon: string;
  title: string;
  text: string;
  mail: string;
  to?: string;
  toLabel?: string;
}

interface TechLink {
  label: string;
  href: string;
  code?: string;
  note: string;
}

const OPTIONS: Option[] = [
  {
    value: 'support',
    label: 'Brancher mon assistant',
    hint: 'Vous déclarez le serveur dans votre assistant, ou une réponse ne correspond pas à ce que vous attendiez.',
  },
  {
    value: 'devis',
    label: 'Devis — cabinet, éditeur, instance dédiée',
    hint: 'Plusieurs utilisateurs, un quota particulier, une instance dédiée, un accord de traitement des données.',
  },
  {
    value: 'correction',
    label: 'Signaler une erreur de donnée',
    hint: 'Un article, une version ou une décision qui ne correspond pas à la publication officielle.',
  },
  {
    value: 'autre',
    label: 'Demander un accès, ou autre demande',
    hint: 'Un accès à ouvrir, l’enseignement, la presse, un partenariat, ou toute autre question.',
  },
] as const;

/** Un paramètre peut arriver répété (`?s=a&s=b`) : on garde la première valeur. */
function first(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

/** Canaux directs, affichés en colonne : le formulaire n'est pas le seul chemin. */
const CHANNELS: Channel[] = [
  {
    icon: 'spark',
    title: 'Brancher votre assistant',
    text: 'La configuration de votre assistant, une réponse inattendue, une question sur votre quota. Réponse sous un jour ouvré.',
    mail: LINKS.mail.support,
    to: `${ROUTES.ressources}/connecter-un-assistant-ia-au-droit-francais`,
    toLabel: 'Lire le guide de branchement',
  },
  {
    icon: 'briefcase',
    title: 'Devis',
    text: 'Pour un cabinet de plusieurs avocats, un éditeur de logiciel ou une instance dédiée (à partir de 490 € par mois). Dites-nous le nombre d’utilisateurs et le calendrier.',
    mail: LINKS.mail.contact,
    to: ROUTES.tarifs,
    toLabel: 'Relire les offres',
  },
  {
    icon: 'flag',
    title: 'Erreur de donnée',
    text: 'Le signalement qui compte le plus. Donnez la référence en cause, la publication officielle que vous comparez et ce qui diffère : nous vérifions sous 48 heures et corrigeons à la mise à jour suivante.',
    mail: LINKS.mail.contact,
  },
];

const TECH_LINKS: TechLink[] = [
  { label: 'Contrat Légifrance', href: LINKS.legifranceContract, code: 'legifrance-v2.json', note: 'API, pour les développeurs' },
  { label: 'Contrat Judilibre', href: LINKS.judilibreContract, code: 'judilibre.json', note: 'API, pour les développeurs' },
  { label: 'Serveur MCP', href: LINKS.mcp, code: '/mcp', note: 'avec un compte e-actes.app' },
  { label: 'Code du service', href: LINKS.code, code: 'GitHub', note: 'import, API, site, conteneurs' },
];

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const MESSAGE_MIN = 20;
const MESSAGE_MAX = 4000;

export const routeMeta: RouteMeta = {
  title: 'Contact · Accès, support, devis — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        'Demandez un accès, faites-vous aider pour brancher votre assistant, demandez un devis ou signalez une erreur. Réponse sous un jour ouvré. Le formulaire prépare un courriel : le site n’envoie ni ne stocke rien.',
    },
    { property: 'og:title', content: 'Contact — mcp.e-actes.app' },
    {
      property: 'og:description',
      content:
        'Accès, support, devis et signalement d’erreur. Réponse sous un jour ouvré, sans engagement.',
    },
    { property: 'og:type', content: 'website' },
    { property: 'og:url', content: 'https://mcp.e-actes.app/contact' },
    { name: 'twitter:card', content: 'summary_large_image' },
  ],
  jsonLd: {
    '@context': 'https://schema.org',
    '@type': 'ContactPage',
    url: 'https://mcp.e-actes.app/contact',
    name: 'Contact — mcp.e-actes.app',
    description:
      'Support technique, devis pour une instance dédiée, signalement d’une erreur de donnée.',
    mainEntity: {
      '@type': 'Organization',
      name: SITE.legalName,
      url: 'https://mcp.e-actes.app',
      contactPoint: [
        {
          '@type': 'ContactPoint',
          contactType: 'sales',
          email: LINKS.mail.contact,
          availableLanguage: ['French'],
          areaServed: 'FR',
        },
        {
          '@type': 'ContactPoint',
          contactType: 'technical support',
          email: LINKS.mail.support,
          availableLanguage: ['French'],
        },
      ],
    },
  },
};

@Component({
  selector: 'page-contact',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero, SectionHead, FaqList],
  styles: `
    /* Le motif est un <select> natif : on lui ajoute seulement le conseil qui
       change selon l'option choisie. */
    .hint {
      font-size: var(--fs-200);
      color: var(--ink-2);
      background: var(--paper-2);
      border-left: 2px solid var(--brand-soft-2);
      border-radius: 0 var(--r-sm) var(--r-sm) 0;
      padding: 0.5rem 0.75rem;
    }

    .check {
      display: grid;
      grid-template-columns: 20px 1fr;
      gap: 0.65rem;
      align-items: start;
      font-size: var(--fs-200);
      color: var(--ink-2);
      line-height: 1.55;
    }
    .check input {
      inline-size: 18px;
      block-size: 18px;
      margin-block-start: 0.15rem;
      accent-color: var(--brand);
    }
    .check label {
      font-weight: 450;
      letter-spacing: 0;
      text-transform: none;
      color: var(--ink-2);
      cursor: pointer;
    }

    .count {
      font-family: var(--font-mono);
      font-size: var(--fs-100);
      color: var(--ink-3);
    }

    /* L'adresse visée, et le courriel pré-rempli tel qu'il sera composé. */
    .target {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.6rem 1rem;
      padding: 0.85rem 1rem;
      border: 1px dashed var(--line-strong);
      border-radius: var(--r-md);
      background: var(--paper-2);
      font-size: var(--fs-200);
      color: var(--ink-2);
    }
    .draft {
      margin-block-start: 0.9rem;
      border: 1px solid var(--line);
      border-radius: var(--r-md);
      background: var(--card);
      padding: 0.85rem 1rem;
      font-family: var(--font-mono);
      font-size: 0.76rem;
      line-height: 1.6;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      max-height: 15rem;
      overflow: auto;
    }
    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.6rem;
      margin-block-start: 1rem;
    }

    .chan {
      display: grid;
      gap: 0.4rem;
      padding-block: 1.05rem;
      border-top: 1px solid var(--line);
    }
    .chan:first-child {
      border-top: 0;
      padding-block-start: 0;
    }
    .chan__head {
      display: flex;
      align-items: center;
      gap: 0.6rem;
    }
    .chan__head legi-icon {
      color: var(--brand);
      flex: none;
    }
    .chan h4 {
      font-family: var(--font-sans);
      font-size: var(--fs-400);
      font-weight: 650;
      margin: 0;
    }
    .chan p {
      color: var(--ink-2);
      font-size: var(--fs-300);
      line-height: 1.6;
    }
    .chan__mail {
      font-family: var(--font-mono);
      font-size: var(--fs-200);
      display: inline-flex;
      align-items: center;
      gap: 0.4rem;
    }
    .links {
      list-style: none;
      padding: 0;
      display: grid;
      gap: 0.6rem;
      font-size: var(--fs-300);
    }
    .links li {
      display: grid;
      gap: 0.15rem;
    }
    .links small {
      font-size: var(--fs-100);
      color: var(--ink-3);
    }
  `,
  template: `
    <legi-page-hero
      crumb="Contact"
      eyebrow="Contact"
      title="Un accès, une aide, un devis"
      lede="Dites-nous ce que vous cherchez à faire. Nous ouvrons votre accès, vous aidons à brancher votre assistant et corrigeons ce qui est faux. Réponse sous un jour ouvré, du lundi au vendredi."
      [chips]="['réponse sous 1 jour ouvré', 'sans engagement']"
    >
      <a class="btn btn--primary" [routerLink]="ROUTES.tarifs">
        Voir les offres
        <legi-icon name="arrow-right" [size]="16" />
      </a>
      <a class="btn btn--secondary" [href]="mailToSupport" rel="noopener">
        <legi-icon name="mail" [size]="16" />
        Écrire directement au support
      </a>
    </legi-page-hero>

    <!-- Formulaire ------------------------------------------------------------->
    <section class="section--flush section" aria-labelledby="contact-form">
      <div class="wrap">
        <div class="grid grid--sidebar grid--sidebar--reverse">
          <!-- Colonne principale : le formulaire -->
          <div>
            <div class="card">
              <legi-section-head
                headingId="contact-form"
                title="Votre demande"
                text="Trois champs suffisent. Le formulaire ne part nulle part : il prépare un courriel pré-rempli, que vous relisez avant d’envoyer depuis votre propre messagerie."
              />

              <form class="form" (submit)="onSubmit($event)">
                <div class="form-row">
                  <div class="field" [class.field--error]="hasError('email')">
                    <label for="f-email">Courriel professionnel</label>
                    <input
                      id="f-email"
                      name="email"
                      type="email"
                      inputmode="email"
                      autocomplete="email"
                      placeholder="prenom.nom@cabinet.fr"
                      [value]="email()"
                      (input)="email.set($any($event.target).value); clearError('email')"
                    />
                    @if (hasError('email')) {
                      <p class="field__error" role="alert">{{ errorText('email') }}</p>
                    } @else {
                      <small>C’est à cette adresse que nous répondons.</small>
                    }
                  </div>

                  <div class="field">
                    <label for="f-org">Cabinet, service ou projet <span class="mute-3">(facultatif)</span></label>
                    <input
                      id="f-org"
                      name="organisation"
                      type="text"
                      autocomplete="organization"
                      placeholder="Cabinet, direction juridique, faculté, logiciel…"
                      [value]="org()"
                      (input)="org.set($any($event.target).value)"
                    />
                    <small>Nous adaptons la réponse à votre contexte.</small>
                  </div>
                </div>

                <div class="field">
                  <label for="f-reason">Motif</label>
                  <select
                    id="f-reason"
                    name="motif"
                    [value]="reason()"
                    (change)="reason.set($any($event.target).value)"
                  >
                    @for (o of options; track o.value) {
                      <option [value]="o.value">{{ o.label }}</option>
                    }
                  </select>
                  <p class="hint">{{ reasonHint() }}</p>
                </div>

                @if (planName()) {
                  <p class="notice">
                    Vous venez de l’offre <strong>{{ planName() }}</strong> (page Tarifs). Elle est reprise dans
                    le courriel — utile pour que la réponse arrive avec le bon chiffre.
                  </p>
                }

                <div class="field" [class.field--error]="hasError('message')">
                  <label for="f-message">Ce que vous cherchez à faire</label>
                  <textarea
                    id="f-message"
                    name="message"
                    rows="7"
                    maxlength="4000"
                    placeholder="Un article ou une décision de référence, ce qui bloque aujourd’hui, le calendrier si vous en avez un…"
                    [value]="message()"
                    (input)="message.set($any($event.target).value); clearError('message')"
                  ></textarea>
                  @if (hasError('message')) {
                    <p class="field__error" role="alert">{{ errorText('message') }}</p>
                  } @else {
                    <span class="count">{{ messageLength() }} / {{ messageMax }} caractères</span>
                  }
                </div>

                <div class="check" [class.field--error]="hasError('consent')">
                  <input
                    id="f-consent"
                    name="consent"
                    type="checkbox"
                    [checked]="consent()"
                    (change)="consent.set($any($event.target).checked); clearError('consent')"
                  />
                  <label for="f-consent">
                    J’ai lu la <a [routerLink]="ROUTES.confidentialite">politique de confidentialité</a> : ce
                    courriel est composé dans mon navigateur, le site n’envoie et ne conserve rien.
                  </label>
                </div>
                @if (hasError('consent')) {
                  <p class="field__error" role="alert">{{ errorText('consent') }}</p>
                }

                <div class="actions">
                  <button class="btn btn--primary btn--lg" type="submit">
                    Préparer le courriel
                    <legi-icon name="arrow-right" [size]="18" />
                  </button>
                  @if (draft()) {
                    <button class="btn btn--ghost" type="button" (click)="reset()">Repartir de zéro</button>
                  }
                </div>

                @if (draft(); as d) {
                  <div class="notice notice--ok" role="status">
                    <h4>Votre courriel est prêt.</h4>
                    <p style="margin:0">
                      Il va s’ouvrir dans votre logiciel de messagerie, adressé à
                      <strong>{{ d.to }}</strong>, avec l’objet et le corps ci-dessous. Relisez-le, complétez-le,
                      envoyez-le : c’est vous qui l’expédiez. <strong>Aucune donnée n’est transmise ni stockée par
                      ce site</strong> — il n’y a pas de serveur de formulaire, et rien n’est conservé quand vous
                      fermez la page.
                    </p>

                    <div class="target">
                      <span class="mono">{{ d.to }}</span>
                      <button type="button" class="btn btn--secondary btn--sm" (click)="copyAddress()">
                        <legi-icon name="copy" [size]="14" />
                        {{ copied() ? 'Adresse copiée' : 'Copier l’adresse' }}
                      </button>
                      @if (copied() === false && clipboardFailed()) {
                        <span class="xs">Sélectionnez l’adresse ci-dessus pour la copier à la main.</span>
                      }
                    </div>

                    <div class="draft" aria-live="polite">
Objet : {{ d.subject }}

{{ d.body }}</div>

                    <div class="actions">
                      <a class="btn btn--primary" [href]="d.href">
                        <legi-icon name="mail" [size]="16" />
                        Ouvrir mon logiciel de messagerie
                      </a>
                    </div>
                  </div>
                } @else {
                  <p class="notice">
                    <strong>Ce formulaire n’envoie rien.</strong> Il prépare un courriel à partir de ce que
                    vous avez écrit, et c’est votre messagerie qui l’envoie : le site ne garde aucune trace de
                    votre message. Vous pouvez aussi écrire directement à
                    <a [href]="'mailto:' + LINKS.mail.contact">{{ LINKS.mail.contact }}</a>.
                  </p>
                  @if (queryNote()) {
                  <p class="xs mute-3" style="margin-top:-0.4rem">
                    Le lien que vous avez suivi portait
                    <span class="mono">{{ fromQuery }}</span> : le motif et l’offre sont déjà
                    remplis pour vous, rien à corriger.
                  </p>
                  }
                }
              </form>
            </div>
          </div>

          <!-- Colonne latérale : les autres chemins -->
          <aside aria-label="Autres façons de nous joindre">
            <div class="card">
              <h3>Trois chemins, selon ce qu’il vous faut</h3>
              @for (c of channels; track c.title) {
                <div class="chan">
                  <div class="chan__head">
                    <legi-icon [name]="c.icon" [size]="18" />
                    <h4>{{ c.title }}</h4>
                  </div>
                  <p>{{ c.text }}</p>
                  <a class="chan__mail" [href]="'mailto:' + c.mail">
                    <legi-icon name="mail" [size]="14" />
                    {{ c.mail }}
                  </a>
                  @if (c.to) {
                    <a class="textlink" [routerLink]="parse(c.to).route" [fragment]="parse(c.to).fragment">
                      {{ c.toLabel }}
                    </a>
                  }
                </div>
              }
            </div>

            <div class="card" style="margin-top:var(--gap)">
              <h3>Liens techniques</h3>
              <p class="small muted">Souvent, la réponse est là et vous n’avez pas besoin d’écrire.</p>
              <ul class="links" style="margin-top:1rem">
                @for (l of techLinks; track l.label) {
                  <li>
                    <a [href]="l.href" rel="noopener">{{ l.label }}</a>
                    @if (l.code) {
                      <span class="inline-code">{{ l.code }}</span>
                    }
                    <small>{{ l.note }}</small>
                  </li>
                }
              </ul>
            </div>

            <div class="card" style="margin-top:var(--gap)">
              <h3>Horaires et état du service</h3>
              <dl class="kv" style="margin-top:1rem">
                <dt>Horaires</dt>
                <dd>Lundi au vendredi, 9 h – 18 h. Réponse sous un jour ouvré ; les week-ends aussi, mais plus tard.</dd>
                <dt>Délais</dt>
                <dd>Une erreur signalée est vérifiée sous 48 h et corrigée à la mise à jour suivante.</dd>
                <dt>Statut</dt>
                <dd>
                  <a [href]="statusHref" rel="noopener">État du service en direct</a>
                </dd>
              </dl>
            </div>
          </aside>
        </div>
      </div>
    </section>

    <!-- Ce qui se passe après -------------------------------------------------->
    <section class="band section" aria-labelledby="contact-apres">
      <div class="wrap">
        <legi-section-head
          headingId="contact-apres"
          eyebrow="Après votre message"
          title="Ce que vous recevez"
          text="Pas de séquence automatique, pas de relance commerciale : une réponse écrite par la personne qui maintient le service."
        />
        <div class="grid grid--3">
          @for (p of pillars; track p.title) {
            <article class="card card--flat">
              <span class="card__icon">
                <legi-icon [name]="p.icon" [size]="22" />
              </span>
              <h3>{{ p.title }}</h3>
              <p>{{ p.text }}</p>
            </article>
          }
        </div>
      </div>
    </section>

    <!-- Questions -------------------------------------------------------------->
    <section class="section">
      <div class="wrap wrap--narrow">
        <legi-section-head eyebrow="Questions" title="Avant d’écrire, ces trois-là" />
        <legi-faq [items]="faq" />
      </div>
    </section>

    <!-- Appel final ------------------------------------------------------------>
    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Le plus court chemin</p>
            <h2>Dix minutes sur une question de votre pratique.</h2>
            <p class="lede" style="margin-top:.75rem">
              Donnez-nous un article ou une décision qui vous occupe : nous vous montrons ce que votre
              assistant en lit et ce qu’il vous rend. Si cela ne sert pas votre pratique, vous le saurez
              avant de dépenser quoi que ce soit.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="mailToContact" rel="noopener">
              <legi-icon name="mail" [size]="16" />
              Écrire à l’équipe
            </a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class ContactPage {
  protected readonly ROUTES = ROUTES;
  protected readonly LINKS = LINKS;
  protected readonly options = OPTIONS;
  protected readonly channels = CHANNELS;
  protected readonly techLinks = TECH_LINKS;
  /** Ce que reçoit la personne qui écrit. */
  protected readonly pillars = [
    {
      icon: 'pen',
      title: 'Une réponse écrite',
      text: 'Par la personne qui maintient le service, sous un jour ouvré, avec un exemple sur votre question quand c’est utile.',
    },
    {
      icon: 'key',
      title: 'Un accès ouvert',
      text: 'Votre compte e-actes.app, et l’aide pour déclarer le serveur dans votre assistant.',
    },
    {
      icon: 'shield',
      title: 'Aucune relance',
      text: 'Pas de séquence commerciale, pas de lettre d’information : votre adresse ne sert qu’à vous répondre.',
    },
  ];
  protected readonly faq = TECH_FAQ.slice(0, 3);
  protected readonly messageMax = MESSAGE_MAX;

  protected readonly mailToSupport = `mailto:${LINKS.mail.support}`;
  protected readonly mailToContact = `mailto:${LINKS.mail.contact}`;

  /** Les canaux directs peuvent viser une ancre : route et fragment séparés. */
  protected readonly parse = parseLink;
  /** L'endroit où l'on voit, en direct, que l'API répond. */
  protected readonly statusHref = `${LINKS.api}${LINKS.readiness}`;

  // Les champs du formulaire : des signaux, rien d'autre. Aucune valeur n'est
  // lue depuis le DOM au rendu, donc le pré-rendu produit un gabarit vide valide.
  protected readonly email = signal('');
  protected readonly org = signal('');
  protected readonly message = signal('');
  protected readonly consent = signal(false);
  protected readonly reason = signal<Reason>('support');

  /** Le motif venu de `?plan=`, pour le rappeler dans le corps du courriel. */
  protected readonly planParam = signal<string | null>(null);

  protected readonly errors = signal<Record<string, string>>({});
  protected readonly copied = signal(false);
  protected readonly clipboardFailed = signal(false);

  /** Le courriel composé, une fois la validation passée. */
  protected readonly draft = signal<{ to: string; subject: string; body: string; href: string } | null>(null);

  private readonly query = injectQuery();
  private readonly injector = inject(Injector);

  /** Ce que le lien portait, pour le dire au visiteur (`?s=support&plan=cabinet`). */
  protected fromQuery = '';

  /** Vrai quand le visiteur arrive depuis un lien pré-paramétré : on le lui confirme. */
  protected queryNote(): boolean {
    return this.fromQuery.length > 0;
  }

  constructor() {
    // `?s=support|devis|correction|autre` et `?plan=cabinet|equipe|volume` viennent des liens du
    // pied de page et de la page Tarifs. `injectQuery()` lit l'ActivatedRoute : aucune
    // trace de `window` ni de `location`. On applique le paramètre après l'hydratation,
    // et on reste à l'écoute des navigations suivantes vers /contact.
    afterNextRender(() => {
      this.applyQuery(this.query());
      effect(() => this.applyQuery(this.query()), { injector: this.injector });
    });
  }

  private applyQuery(query: Record<string, string | string[] | undefined>): void {
    const value = first(query['s']);
    if (OPTIONS.some((o) => o.value === value)) this.reason.set(value as Reason);

    const plan = first(query['plan']);
    this.planParam.set(plan ?? null);

    const marks = [value ? `s=${value}` : '', plan ? `plan=${plan}` : ''].filter(Boolean);
    this.fromQuery = marks.join('&');
  }

  protected reasonLabel(): string {
    return OPTIONS.find((o) => o.value === this.reason())?.label ?? OPTIONS[0].label;
  }

  protected reasonHint(): string {
    return OPTIONS.find((o) => o.value === this.reason())?.hint ?? '';
  }

  protected planName(): string | null {
    const param = this.planParam();
    if (!param) return null;
    return PLANS.find((p) => p.id === param)?.name ?? param;
  }

  protected messageLength(): number {
    return this.message().trim().length;
  }

  protected hasError(field: string): boolean {
    return field in this.errors();
  }

  protected errorText(field: string): string {
    return this.errors()[field] ?? '';
  }

  protected clearError(field: string): void {
    if (!(field in this.errors())) return;
    const next = { ...this.errors() };
    delete next[field];
    this.errors.set(next);
    this.draft.set(null);
  }

  protected onSubmit(event: Event): void {
    // Aucun backend : on ne laisse pas le navigateur envoyer le <form>.
    event.preventDefault();

    const email = this.email().trim();
    const message = this.message().trim();
    const found: Record<string, string> = {};

    if (!email) {
      found['email'] = 'Indiquez une adresse de réponse.';
    } else if (!EMAIL_RE.test(email)) {
      found['email'] = 'Cette adresse n’a pas la forme d’un courriel (il manque @ ou le domaine).';
    }

    if (message.length === 0) {
      found['message'] = 'Décrivez en une phrase ce que vous cherchez à faire.';
    } else if (message.length < MESSAGE_MIN) {
      found['message'] = `Encore ${MESSAGE_MIN - message.length} caractères : un détail concret nous fait gagner un aller-retour.`;
    } else if (message.length > MESSAGE_MAX) {
      found['message'] = `Le message dépasse ${MESSAGE_MAX} caractères : coupez, ou envoyez deux courriels.`;
    }

    if (!this.consent()) {
      found['consent'] = 'Cochez la case pour confirmer que vous avez lu comment ce site traite (peu) vos données.';
    }

    this.errors.set(found);
    if (Object.keys(found).length > 0) {
      this.draft.set(null);
      return;
    }

    this.draft.set(this.buildDraft(email, message));
  }

  /** Composition du courriel : objet, corps, et le lien `mailto:` prêt à ouvrir. */
  private buildDraft(email: string, message: string): { to: string; subject: string; body: string; href: string } {
    const to = LINKS.mail.contact;
    const parts = [this.reasonLabel(), this.planName() ? `offre ${this.planName()}` : null].filter(
      (p): p is string => p !== null,
    );
    const subject = `mcp.e-actes.app — ${parts.join(' · ')}`;

    const lines = [
      message,
      '',
      `—`,
      `Motif : ${this.reasonLabel()}`,
      this.planName() ? `Offre évoquée : ${this.planName()}` : null,
      this.org().trim() ? `Structure : ${this.org().trim()}` : null,
      `Courriel de réponse : ${email}`,
      ``,
      `Composé sur ${SITE.domain}${ROUTES.contact} (s=${this.reason()}${this.planParam() ? `, plan=${this.planParam()}` : ''}) — le site n’a envoyé aucune donnée.`,
    ].filter((line): line is string => line !== null);

    const body = lines.join('\n');
    const href = `mailto:${to}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`;
    return { to, subject, body, href };
  }

  protected reset(): void {
    this.draft.set(null);
    this.errors.set({});
    this.copied.set(false);
    this.clipboardFailed.set(false);
  }

  /** Repli si le lien `mailto:` ne déclenche rien (messagerie non configurée). */
  protected async copyAddress(): Promise<void> {
    const to = this.draft()?.to ?? LINKS.mail.contact;
    try {
      await navigator.clipboard.writeText(to);
      this.copied.set(true);
      this.clipboardFailed.set(false);
      setTimeout(() => this.copied.set(false), 2000);
    } catch {
      // Pas de droit, pas de contexte sécurisé : on l'assume, la copie est
      // possible à la main puisque l'adresse est affichée en clair.
      this.copied.set(false);
      this.clipboardFailed.set(true);
    }
  }
}
