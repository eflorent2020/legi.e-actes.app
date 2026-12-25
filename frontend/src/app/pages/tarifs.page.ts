import { ChangeDetectionStrategy, Component, computed, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import type { RouteMeta } from '@analogjs/router';

import { LegiIcon } from '../ui/icon';
import { PageHero } from '../ui/page-hero';
import { SectionHead } from '../ui/section';
import { FaqList, PlanCard } from '../ui/blocks';
import { mailHref } from '../ui/link';
import { BILLING_FAQ, PLANS } from '../content/plans';
import { LINKS } from '../content/site';
import { ROUTES } from '../content/routes';

type Period = 'monthly' | 'yearly';

/** Les noms d’offres pour les métadonnées : dérivés de `PLANS`, jamais recopiés. */
const OFFER_NAMES = PLANS.map((plan) => `${plan.name}${plan.monthly === 0 ? ' (gratuite)' : ''}`).join(', ');

export const routeMeta: RouteMeta = {
  title: 'Tarifs — offres et abonnements — mcp.alex-app.fr',
  meta: [
    {
      name: 'description',
      content:
        `Les offres : ${OFFER_NAMES}. Trois mois gratuits pour essayer, puis un abonnement par utilisateur. Ce que chacune inclut, quotas et questions de facturation.`,
    },
    { property: 'og:title', content: 'Tarifs de mcp.alex-app.fr' },
    {
      property: 'og:description',
      content: 'Trois mois gratuits pour essayer sur vos propres questions, puis 12 € par mois et par utilisateur.',
    },
    { property: 'og:url', content: 'https://mcp.alex-app.fr/tarifs' },
  ],
  jsonLd: [
    {
      '@context': 'https://schema.org',
      '@type': 'Product',
      name: 'mcp.alex-app.fr',
      description: 'API du droit français : textes consolidés, jurisprudence, serveur MCP.',
      offers: PLANS.filter((plan) => plan.monthly !== null).map((plan) => ({
        '@type': 'Offer',
        name: plan.name,
        price: plan.monthly as number,
        priceCurrency: 'EUR',
        category: 'Subscription',
        url: `https://mcp.alex-app.fr/tarifs#${plan.id}`,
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
    <alex-mcp-page-hero
      crumb="Tarifs"
      eyebrow="Tarifs"
      title="Trois mois pour essayer, puis un prix simple"
      lede="Un compte gratuit pour juger sur vos propres questions, sans engagement. Ensuite, un abonnement par utilisateur, résiliable à tout moment."
      [chips]="[
        'Sans carte bancaire pour essayer',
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
      <a class="btn btn--secondary" [href]="volumeHref">
        Parler d’un volume particulier
        <alex-mcp-icon name="arrow-right" [size]="16" />
      </a>
    </alex-mcp-page-hero>

    <!-- Offres ---------------------------------------------------------------- -->
    <section class="section" [attr.data-period]="period()" aria-label="Offres">
      <div class="wrap">
        <div class="plans">
          @for (plan of plans; track plan.id) {
            <div [id]="plan.id" class="stack--sm" style="scroll-margin-top:calc(var(--header-h) + 1.5rem)">
              <alex-mcp-plan-card [plan]="plan" [period]="period()" />
            </div>
          }
        </div>

        <div class="notice notice--warn" style="margin-top:2.25rem">
          <h4>Des tarifs de lancement</h4>
          <p>
            Les montants ci-dessus ne monteront pas pour les abonnés qui entrent pendant le lancement. La
            page <a [routerLink]="ROUTES.sources">Sources</a> distingue, source par source, ce qui est servi
            aujourd’hui et ce qui est à venir.
          </p>
        </div>
      </div>
    </section>

    <!-- Facturation ------------------------------------------------------------- -->
    <section class="band section" aria-labelledby="facturation">
      <div class="wrap">
        <div class="grid grid--sidebar">
          <div class="sticky-side">
            <alex-mcp-section-head
              headingId="facturation"
              eyebrow="Facturation"
              title="Les questions qu’on pose avant de signer"
            />
            <ul class="rule-list">
              <li>
                <alex-mcp-icon name="file" [size]="18" />
                <span>Facture avec numéro de commande, SIRET et mentions de TVA.</span>
              </li>
              <li>
                <alex-mcp-icon name="target" [size]="18" />
                <span>Gratuité maintenue pour les étudiants et l’enseignement.</span>
              </li>
              <li>
                <alex-mcp-icon name="shield" [size]="18" />
                <span>Aucune donnée n’est revendue : nous servons des données publiques, et nous ne gardons pas vos questions.</span>
              </li>
            </ul>
            <p style="margin-top:1.5rem">
              <a class="textlink" [href]="'mailto:' + links.mail.contact">
                Demander une offre écrite pour un marché public
                <alex-mcp-icon name="arrow-up-right" [size]="15" />
              </a>
            </p>
          </div>
          <alex-mcp-faq [items]="faq" />
        </div>
      </div>
    </section>

    <section class="band band--ink section--tight">
      <div class="wrap">
        <div class="cta">
          <div>
            <p class="eyebrow">Choisir</p>
            <h2>Essayez sur vos dossiers, décidez ensuite.</h2>
            <p class="lede" style="margin-top:.75rem">
              Trois mois pour poser à votre assistant les questions de votre pratique et vérifier ce qu’il
              vous rend. Ensuite, l’offre Cabinet, l’offre Intégrale, ou rien.
            </p>
          </div>
          <div class="cta__actions">
            <a class="btn btn--primary btn--lg" [href]="accessHref">Demander un accès</a>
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

  protected readonly volumeHref = mailHref('mcp.alex-app.fr — Un volume particulier');
  protected readonly accessHref = mailHref('mcp.alex-app.fr — Demander un accès');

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
