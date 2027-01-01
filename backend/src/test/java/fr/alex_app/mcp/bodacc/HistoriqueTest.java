package fr.alex_app.mcp.bodacc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** Synthèse d'un historique d'entreprise, résumé et carte d'une annonce, curseur de pagination, SIREN. */
class HistoriqueTest {

    static final ObjectMapper M = BodaccTest.M;

    static List<Annonce> entreprise() throws IOException {
        List<Annonce> out = new ArrayList<>();
        BodaccTest.fixture("export-entreprise.json").forEach(r -> out.add(new Annonce(r, M)));
        return out;
    }

    @Test
    void syntheseDUneEntreprise() throws IOException {
        String s = Historique.synthese("123 456 789", entreprise());
        assertEquals("""
                EXEMPLE BOIS — SIREN 123 456 789
                Forme juridique : Société par actions simplifiée
                Activité : Menuiserie
                Adresse : 1 rue du Port, 13001 Marseille
                Annonces : 6 (immatriculation 1, collective 1, modification 1, radiation 1, dpc 2)
                Première annonce : 2020-01-15 — Immatriculations
                Immatriculation ou création publiée : 2020-01-15
                Dernier dépôt des comptes : exercice clos le 2025-12-31, publié le 2026-05-20
                Procédures : 1 annonce(s) ; la plus récente : 2026-06-15, jugement du 2026-06-10 — Jugement d'ouverture de \
                liquidation judiciaire : Jugement prononçant la liquidation judiciaire, date de cessation des paiements le \
                1er mai 2026.
                Radiation publiée : 2026-11-02
                """ + Historique.AVERTISSEMENT, s);
    }

    @Test
    void resumeParFamille() throws IOException {
        List<Annonce> a = entreprise();
        assertEquals("Radiation du registre du commerce et des sociétés.", AnnonceFormat.resume(a.get(0)));
        assertEquals("Comptes annuels et rapports — exercice clos le 2025-12-31", AnnonceFormat.resume(a.get(2)));
        assertEquals("modification survenue sur le capital (augmentation)", AnnonceFormat.resume(a.get(3)));
        assertEquals("Immatriculation d'une personne morale", AnnonceFormat.resume(a.get(5)));
        Annonce vente = new Annonce(BodaccTest.fixture("annonce-vente.json").path("results").get(0), M);
        assertEquals("Achat d'un fonds par une personne morale", AnnonceFormat.resume(vente));
        Annonce longue = new Annonce(M.readTree("{\"jugement\":\"{\\\"nature\\\":\\\"N\\\",\\\"complementJugement\\\":\\\""
                + "x".repeat(400) + "\\\"}\"}"), M);
        assertEquals(AnnonceFormat.RESUME + 1, AnnonceFormat.resume(longue).length());
        assertEquals("", AnnonceFormat.resume(new Annonce(M.readTree("{}"), M)));
    }

    @Test
    void carteDAnnonce() throws IOException {
        Annonce modif = entreprise().get(3);
        assertEquals("""
                2025-04-01 · BODACC B · Modifications diverses · Avis rectificatif
                   EXEMPLE BOIS — SIREN 123 456 789 — 13001 Marseille
                   Greffe du Tribunal de Commerce de Marseille
                   modification survenue sur le capital (augmentation)
                   id : B202500900004 · url : https://www.bodacc.fr/pages/annonces-commerciales-detail/?q.id=id:B202500900004""",
                AnnonceFormat.carte(modif));
        assertEquals("", AnnonceFormat.siren(new Annonce(M.readTree("{\"registre\":null}"), M)));
        assertEquals("EXEMPLE BOIS", AnnonceFormat.nom(modif.personne()));
        assertEquals("DUPONT Jeanne", AnnonceFormat.nom(M.readTree("{\"nom\":\"DUPONT\",\"prenom\":\"Jeanne\"}")));
    }

    @Test
    void curseurDePagination() {
        Curseur c = Curseur.parse(" 2026-12-11:3 ");
        assertEquals("2026-12-11:3", c.toString());
        assertEquals("dateparution <= date'2026-12-11'", c.clause(true));
        assertEquals("dateparution >= date'2026-12-11'", c.clause(false));
        assertThrows(IllegalArgumentException.class, () -> Curseur.parse("3"));
        assertThrows(IllegalArgumentException.class, () -> Curseur.parse("2026-12-11:3' or 1=1"));
        // première page : n annonces de la dernière date vue
        assertEquals("2026-12-10:2", Curseur.suivant(null, List.of("2026-12-11", "2026-12-10", "2026-12-10")).toString());
        // page entière à la date du curseur : on avance dans cette date
        assertEquals("2026-12-11:6", Curseur.suivant(c, List.of("2026-12-11", "2026-12-11", "2026-12-11")).toString());
        // la page change de date : on repart de la nouvelle
        assertEquals("2026-12-09:1", Curseur.suivant(c, List.of("2026-12-11", "2026-12-09")).toString());
    }

    @Test
    void sirenEtRecherche() {
        assertEquals("552032534", Odsql.siren("552 032 534"));
        assertEquals("552032534", Odsql.siren("55203253400017"));
        assertThrows(IllegalArgumentException.class, () -> Odsql.siren("55203253"));
        assertEquals("search(\"boulangerie\")", Odsql.search(null, "boulangerie", false));
        assertEquals("search(commercant, \"\\\"la gare\\\"\")", Odsql.search("commercant", "la \"gare", true)
                .replace("la  gare", "la gare"));
    }
}
