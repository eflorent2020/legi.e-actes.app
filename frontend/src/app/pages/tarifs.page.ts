import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList, PlanCard } from '../ui/blocks';
import { BILLING_FAQ, PLANS } from '../content/plans';
import { LINKS } from '../content/site';
import { ROUTES } from '../content/routes';

type Period = 'monthly' | 'yearly';

/** Les noms d’offres pour les métadonnées : dérivés de `PLANS`, jamais recopiés. */
const OFFER_NAMES = PLANS.map((plan) => `${plan.name}${plan.monthly === 0 ? ' (gratuite)' : ''}`).join(', ');

export const routeMeta: RouteMeta = {
  title: 'Tarifs — offres et abonnements — mcp.e-actes.app',
  meta: [
    {
      name: 'description',
      content:
        `Les offres : ${OFFER_NAMES} — et l’instance dédiée, chiffrée sur devis. Ce que chacune inclut, quotas, assistance et questions de facturation. Tarifs de lancement pendant la bêta publique.`,
    },
    { property: 'og:title', content: 'Tarifs de mcp.e-actes.app — de gratuit à l’instance dédiée' },
    {
      property: 'og:description',
      content: 'Consulter est gratuit. Les offres payantes portent sur le quota, le débit, l’assistance et l’instance dédiée.',
    },
    { property: 'og:url', content: 'https://mcp.e-actes.app/tarifs' },
  ],
  jsonLd: [
    {
      '@context': 'https://schema.org',
      '@type': 'Product',
      name: 'mcp.e-actes.app',
      description: 'API du droit français : textes consolidés, jurisprudence, serveur MCP.',
      offers: PLANS.filter((plan) => plan.monthly !== null).map((plan) => ({
        '@type': 'Offer',
        name: plan.name,
        price: plan.monthly as number,
        priceCurrency: 'EUR',
        category: 'Subscription',
        url: `https://mcp.e-actes.app/tarifs#${plan.id}`,
      })),
    },
    {
      '@context': 'https://schema.org',
      '@type': 'FAQPage',
      mainEntity: BILLING_FAQ.map((item) => ({
        '@type': 'Question',
        name: item.q,
        acceptedAnswer: { '@type': 'Answer', text: item.a },
      })),
    },
  ],
};

@Component({
  selector: 'page-tarifs',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LegiIcon, PageHero, SectionHead, FaqList, PlanCard],
  template: `
    <legi-page-hero
      crumb="Tarifs"
      eyebrow="Tarifs"
      title="Gratuit pour lire, payant pour consommer"
      lede="La consultation individuelle et l'usage non commercial ne sont pas facturés. Ce qui coûte — quota, débit garanti, assistance, instance dédiée — a un prix clair, affiché avant l'ouverture des comptes."
      [chips]="[
        'Sans carte bancaire',
        'Annuel : deux mois offerts',
        'Tarifs de lancement garantis',
      ]"
    >
      <div class="toggle" role="group" aria-label="Période de facturation">
        <button
          type="button"
          [class.is-active]="period() === 'monthly'"
          [attr.aria-pressed]="period() === 'monthly'"
          (click)="period.set('monthly')"
        >
          Mensuel
        </button>
        <button
          type="button"
          [class.is-active]="period() === 'yearly'"
          [attr.aria-pressed]="period() === 'yearly'"
          (click)="period.set('yearly')"
        >
          Annuel
          <span class="save">2 mois offerts</span>
        </button>
      </div>
      <a class="btn btn--secondary" [routerLink]="ROUTES.contact">
        Parler d’un volume particulier
        <legi-icon name="arrow-right" [size]="16" />
      </a>
    </legi-page-hero>

    <!-- Offres ---------------------------------------------------------------- -->
    <section class="section" [attr.data-period]="period()" aria-label="Offres">
      <div class="wrap">
        <div class="plans">
          @for (plan of plans; track plan.id) {
            <div [id]="plan.id" class="stack--sm" style="scroll-margin-top:calc(var(--header-h) + 1.5rem)">
              <legi-plan-card [plan]="plan" [period]="period()" />
            </div>
          }
        </div>

        <div class="notice notice--warn" style="margin-top:2.25rem">
          <h4>Pourquoi des prix alors que l’API est ouverte&nbsp;?</h4>
          <p>
            Le service est en bêta publique : tout se teste sans clé ni compte. Les montants ci-dessus sont des
            <strong>tarifs de lancement</strong>, qui deviennent contractuels à l’ouverture des comptes et ne
            augmenteront pas pour les abonnés entrés pendant la bêta. La page
            <a [routerLink]="ROUTES.sources">Sources juridiques</a> distingue, corpus par corpus, ce qui répond
            aujourd’hui et ce qui est en attente.
          </p>
        </div>
      </div>
    </section>

    <!-- Facturation ------------------------------------------------------------- -->
    <section class="band section" aria-labelledby="facturation">
      <div class="wrap">
        <div class="grid grid--sidebar">
          <div class="sticky-side">
            <legi-section-head
              headingId="facturation"
              eyebrow="Facturation"
              title="Les questions qu’on pose avant de signer"
            />
            <ul class="rule-list">
              <li>
                <legi-icon name="file" [size]="18" />
                <span>Facture avec numéro de commande, SIRET et mentions TVA — service de données, taux réduit non applicable.</span>
              </li>
              <li>
                <legi-icon name="target" [size]="18" />
                <span>Gratuité maintenue pour l’usage non commercial, les étudiants et l’enseignement.</span>
              </li>
              <li>
                <legi-icon name="shield" [size]="18" />
                <span>Aucune donnée judiciaire n’est revendue : nous distribons des données publiques, pas un fichier client.</span>
              </li>
            </ul>
            <p style="margin-top:1.5rem">
              <a class="textlink" [href]="'mailto:' + links.mail.contact">
                Demander une offre écrite pour un marché public
                <legi-icon name="arrow-up-right" [size]="15" />
              </a>
            </p>
          </div>
          <legi-faq [items]="faq" />
        </div>
      </div>
    </section>

    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Choisir</p>
            <h2>Commencez gratuitement, décidez avec les chiffres.</h2>
            <p class="lede" style="margin-top:.75rem">
              Branchez l’API ou l’assistant sur un cas réel, mesurez vos appels pendant deux semaines, puis
              prenez l’offre qui correspond à la consommation constatée — ou aucune.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [routerLink]="ROUTES.contact">Nous écrire</a>
          </div>
        </div>
      </div>
    </section>
  `,
})
export default class TarifsPage {
  protected readonly ROUTES = ROUTES;
  protected readonly links = LINKS;
  protected readonly plans = PLANS;
  protected readonly faq = BILLING_FAQ;

  protected readonly period = signal<Period>('monthly');


  protected priceLabel(plan: (typeof PLANS)[number]): string {
    if (plan.monthly === null) {
      return 'sur devis';
    }
    if (plan.monthly === 0) {
      return 'gratuit';
    }
    return this.period() === 'yearly' ? `${plan.yearly} € / an` : `${plan.monthly} € / mois`;
  }
}
