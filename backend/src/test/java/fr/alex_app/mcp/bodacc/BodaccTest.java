package fr.alex_app.mcp.bodacc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.FakePiste;
import fr.alex_app.mcp.bodacc.RetablissementPersonnel.Categorie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * BODACC : fragments ODSQL, classement du rétablissement personnel, mise en forme d'une annonce, client de
 * l'API (sur un faux serveur). Annonces de test anonymisées (structure réelle, noms fictifs).
 */
class BodaccTest {

    static final ObjectMapper M = new ObjectMapper();

    static JsonNode fixture(String name) throws IOException {
        try (InputStream in = BodaccTest.class.getResourceAsStream("/bodacc/" + name)) {
            return M.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    // ------------------------------------------------------------------ ODSQL

    @Test
    void odsqlEchappeEtValide() {
        assertEquals("\"a \\\"b\\\" \\\\ c\"", Odsql.quote("a \"b\" \\ c"));
        assertEquals("date'2026-01-31'", Odsql.date("2026-01-31"));
        assertThrows(IllegalArgumentException.class, () -> Odsql.date("2026-1-31' or 1=1"));
        assertEquals("06", Odsql.departement("6"));
        assertEquals("2A", Odsql.departement("2a"));
        assertEquals("974", Odsql.departement(" 974 "));
        assertThrows(IllegalArgumentException.class, () -> Odsql.departement("84\" or \"1"));
        assertEquals("a", Odsql.and(List.of("a", " ")));
        assertEquals("(a) and (b)", Odsql.and(List.of("a", "b")));
        assertEquals("(a) or (b)", Odsql.or(List.of("a", "b")));
    }

    @Test
    void identifiantDAnnonceOuUrl() {
        assertEquals("A202602384036", Odsql.annonceId(" a202602384036 "));
        assertEquals("A202602384036", Odsql.annonceId(
                "https://www.bodacc.fr/pages/annonces-commerciales-detail/?q.id=id:A202602384036"));
        assertThrows(IllegalArgumentException.class, () -> Odsql.annonceId("A2026\" or id like \"*"));
        assertThrows(IllegalArgumentException.class, () -> Odsql.annonceId("LEGIARTI000006419292"));
    }

    // ------------------------------------------------------------------ rétablissement personnel

    @Test
    void classementDesJugements() {
        assertEquals(Categorie.RP_SANS_LJ, RetablissementPersonnel.classer(
                "Prononce le rétablissement personnel sans LJ - N° RG : 26/01019", "collective"));
        assertEquals(Categorie.RP_SANS_LJ, RetablissementPersonnel.classer(
                "PRONONCE LE RETABLISSEMENT PERSONNEL SANS LIQUIDATION JUDICIAIRE", "collective"));
        assertEquals(Categorie.RP_AVEC_LJ_CLOTURE, RetablissementPersonnel.classer(
                "Prononce la clôture du rétablissement personnel avec LJ pour insuffisance d'actif", "collective"));
        assertEquals(Categorie.RP_AVEC_LJ_CLOTURE, RetablissementPersonnel.classer(
                "Jugement de clôture de la procédure de rétablissement personnel avec liquidation judiciaire",
                "collective"));
        assertEquals(Categorie.RP_AVEC_LJ_OUVERTURE, RetablissementPersonnel.classer(
                "Prononce le rétablissement personnel avec liquidation judiciaire", "collective"));
        assertEquals(Categorie.AUTRE_RP, RetablissementPersonnel.classer(
                "Jugement statuant sur le rétablissement personnel : désignation du mandataire", "collective"));
        assertEquals(Categorie.SURENDETTEMENT, RetablissementPersonnel.classer(
                "Jugement disant n’y avoir lieu à ouverture de procédure collective et renvoi vers la commission "
                        + "de surendettement", "collective"));
        assertEquals(Categorie.RETABLISSEMENT_PROFESSIONNEL, RetablissementPersonnel.classer(
                "Jugement prononçant la clôture de la procédure.", "retablissement_professionnel"));
        assertEquals(Categorie.RETABLISSEMENT_PROFESSIONNEL, RetablissementPersonnel.classer(
                "Prononce la liquidation judiciaire sur conversion de la procédure de rétablissement professionnel",
                "collective"));
        assertNull(RetablissementPersonnel.classer(
                "Ouvre la procédure de redressement - patrimoine personnel et professionnel réunis", "collective"));
        assertNull(RetablissementPersonnel.classer(null, "collective"));
    }

    @Test
    void motifEtNumeroRg() {
        assertEquals("insuffisance d'actif", RetablissementPersonnel.motifCloture("… pour insuffisance d’actif"));
        assertEquals("extinction du passif", RetablissementPersonnel.motifCloture("… pour extinction du passif"));
        assertEquals("", RetablissementPersonnel.motifCloture("Prononce le rétablissement personnel sans LJ"));
        assertEquals("26/01019", RetablissementPersonnel.numeroRg("… sans LJ - N° RG : 26/01019"));
        assertEquals("25/611", RetablissementPersonnel.numeroRg("RG n° 25 / 611, audience"));
        assertEquals("", RetablissementPersonnel.numeroRg("sans numéro"));
        assertEquals("", RetablissementPersonnel.numeroRg(null));
    }

    @Test
    void filtreNomMotAMot() {
        assertTrue(RetablissementPersonnel.contientMots("TEODORE, Carole", "TEODORE Carole"));
        assertTrue(RetablissementPersonnel.contientMots("TEODORE, Carole", "carole teodore"));
        assertTrue(RetablissementPersonnel.contientMots("Greffe du Tribunal Judiciaire d'Avignon", "avignon"));
        assertTrue(RetablissementPersonnel.contientMots("DUPONT, Jeanne", "dupont"));
        assertFalse(RetablissementPersonnel.contientMots("DUPONT, Jeanne", "Jeanne MARTIN"));
        assertTrue(RetablissementPersonnel.contientMots("x", ", "), "rien à chercher");
    }

    @Test
    void sourcesDeLaRecherche() {
        String perso = RetablissementPersonnel.sourceClause(false);
        assertTrue(perso.contains("search(jugement, \"rétablissement personnel\")") && perso.contains("surendettement"));
        assertTrue(!perso.contains("retablissement_professionnel"));
        assertTrue(RetablissementPersonnel.sourceClause(true).contains("familleavis = \"retablissement_professionnel\""));
    }

    // ------------------------------------------------------------------ mise en forme

    @Test
    void annonceCompleteDeVente() throws IOException {
        Annonce a = new Annonce(fixture("annonce-vente.json").path("results").get(0), M);
        String t = AnnonceFormat.complete(a);
        assertTrue(t.startsWith("BODACC A n° 1 du 2026-12-22 — Ventes et cessions\nid : A202602450001\n"), t);
        assertTrue(t.contains("Tribunal : Greffe du Tribunal de Commerce de Saint-Quentin"), t);
        assertTrue(t.contains("Lieu : 02300 Viry-Noureuil (02 Aisne)"), t);
        assertTrue(t.contains("  Type : personne morale\n"), t);
        assertTrue(t.contains("Immatriculation : RCS Saint-Quentin 123 456 789"), t);
        assertTrue(t.contains("Capital : 10000 EUR"), t);
        assertTrue(t.contains("Siège social : 443 Réserve de l'Abbaye, 02300 Viry-Noureuil"), t);
        assertTrue(t.contains("Adresse : 3 rue de l'Église, 02290 Morsain"), t);
        assertTrue(t.contains("Acte :\n  Descriptif : Date de l'acte : 20/07/2026\n  Vente :\n    Catégorie :"), t);
        assertTrue(t.contains("Précédent propriétaire :\n  Personne :\n    Type : personne morale"), t);
        assertTrue(!t.contains("\n\n\n") && !t.endsWith("\n"), "blocs séparés par une seule ligne vide");
        assertTrue(t.contains("url : https://www.bodacc.fr/"), t);
    }

    @Test
    void annonceCompleteDeRetablissement() throws IOException {
        Annonce a = new Annonce(fixture("annonce-rp.json").path("results").get(0), M);
        String t = AnnonceFormat.complete(a);
        assertTrue(t.contains("Procédures collectives\nid : A202602384036"), t);
        assertTrue(t.contains("Adresse : 7 rue des Lilas, 84300 CAVAILLON"), t);
        assertTrue(!t.contains("Non inscrit"), t);
        assertTrue(t.contains("Jugement :\n  Type : initial\n  Famille : Extrait de jugement\n"), t);
        assertTrue(t.contains("Texte : Prononce le rétablissement personnel sans LJ - N° RG : 26/01019"), t);
        assertEquals("Prononce le rétablissement personnel sans LJ - N° RG : 26/01019", a.complementJugement());
    }

    @Test
    void blocIllisibleIgnore() {
        Annonce a = new Annonce(M.readTree("{\"id\":\"A1\",\"jugement\":\"pas du json\",\"depot\":null}"), M);
        assertTrue(a.bloc("jugement").isMissingNode());
        assertTrue(a.bloc("depot").isMissingNode());
        assertEquals("", a.complementJugement());
        assertEquals("RM 88 351 105 663", AnnonceFormat.compact("inscriptionRM", M.readTree(
                "{\"numeroIdentificationRM\":\"351 105 663\",\"codeRM\":\"RM\",\"numeroDepartement\":\"88\"}")));
        assertEquals("Date effet", AnnonceFormat.libelle("dateEffetInconnue").substring(0, 10));
    }

    // ------------------------------------------------------------------ client

    @Test
    void clientCacheEtErreurs() {
        try (FakePiste ods = new FakePiste()) {
            ods.route("/ods/records", FakePiste.Response.json(200, "{\"total_count\":0,\"results\":[]}"));
            ods.route("/ods/exports/json", FakePiste.Response.json(400,
                    "{\"error_code\":\"ODSQLError\",\"message\":\"ODSQL query is malformed\"}"));
            BodaccClient c = new BodaccClient(M, ods.url() + "/ods/",
                    Clock.fixed(Instant.parse("2027-01-01T00:00:00Z"), ZoneOffset.UTC));
            Map<String, String> q = new LinkedHashMap<>();
            q.put("where", "id = \"A1\"");
            q.put("vide", "");
            assertEquals(0, c.records(q).path("total_count").asInt());
            c.records(q);
            assertEquals(1, ods.requests().size(), "seconde réponse servie par le cache");
            assertEquals("/ods/records", ods.requests().get(0).path());
            assertEquals("?where=id+%3D+%22A1%22", BodaccClient.url("", "", q), "valeurs vides omises");
            ods.route("/glossaire/exports/json", FakePiste.Response.json(200, "[]"));
            assertEquals(0, c.exportDataset("glossaire", Map.of()).size());
            assertEquals("/glossaire/exports/json", ods.requests().get(1).path(), "jeu voisin du même catalogue");
            assertThrows(IllegalArgumentException.class, () -> c.exportDataset("../x", Map.of()));
            BodaccClient.BodaccException e = assertThrows(BodaccClient.BodaccException.class, () -> c.export(q));
            assertEquals("BODACC : requête refusée (400) : ODSQL query is malformed", e.getMessage());
        }
    }

    @Test
    void messagesDErreur() {
        BodaccClient c = new BodaccClient(M, "http://x", Clock.systemUTC());
        assertTrue(c.errorMessage(429, "").contains("quota"));
        assertTrue(c.errorMessage(503, "<html>").contains("indisponible (503)"));
        assertTrue(c.errorMessage(404, "").contains("introuvable"));
        assertEquals("BODACC : requête refusée (400).", c.errorMessage(400, "pas du json"));
    }
}
