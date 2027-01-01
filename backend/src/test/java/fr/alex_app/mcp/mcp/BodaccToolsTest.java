package fr.alex_app.mcp.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import fr.alex_app.mcp.bodacc.BodaccClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Outils MCP BODACC sur un client simulé : requêtes envoyées à la DILA, filtres locaux, mise en forme. */
class BodaccToolsTest {

    static final ObjectMapper M = new ObjectMapper();

    BodaccClient client;
    BodaccTools tools;

    static JsonNode fixture(String name) throws IOException {
        try (InputStream in = BodaccToolsTest.class.getResourceAsStream("/bodacc/" + name)) {
            return M.readTree(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @BeforeEach
    void setUp() throws IOException {
        client = mock(BodaccClient.class);
        when(client.export(anyMap())).thenReturn(fixture("export-rp.json"));
        tools = new BodaccTools(M, client);
    }

    private String call(String tool, String json) throws Exception {
        return tools.tools().stream().filter(t -> t.name().equals(tool)).findFirst().orElseThrow()
                .run(M.readTree(json));
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> sentQuery(boolean export) {
        ArgumentCaptor<Map<String, String>> q = ArgumentCaptor.forClass(Map.class);
        if (export) {
            verify(client).export(q.capture());
        } else {
            verify(client).records(q.capture());
        }
        return q.getValue();
    }

    // ------------------------------------------------------------------ bodacc_annonce

    @Test
    void annonceParIdentifiant() throws Exception {
        when(client.records(anyMap())).thenReturn(fixture("annonce-rp.json"));
        String t = call("bodacc_annonce", "{\"id\":\"https://www.bodacc.fr/pages/annonces-commerciales-detail/?q.id=id:A202602384036\"}");
        assertEquals("id = \"A202602384036\"", sentQuery(false).get("where"));
        assertTrue(t.startsWith("BODACC A n° 4036 du 2026-12-11 — Procédures collectives"), t);
        assertTrue(t.contains("Prononce le rétablissement personnel sans LJ"), t);
    }

    @Test
    void annonceIntrouvableOuInvalide() throws Exception {
        when(client.records(anyMap())).thenReturn(M.readTree("{\"total_count\":0,\"results\":[]}"));
        ToolError e = assertThrows(ToolError.class, () -> call("bodacc_annonce", "{\"id\":\"B202600010001\"}"));
        assertTrue(e.getMessage().contains("introuvable : B202600010001"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> call("bodacc_annonce", "{\"id\":\"x\\\" or 1=1\"}"));
    }

    // ------------------------------------------------------------------ bodacc_retablissement_personnel

    @Test
    void retablissementParDefaut() throws Exception {
        String t = call("bodacc_retablissement_personnel", "{}");
        Map<String, String> q = sentQuery(true);
        assertTrue(q.get("where").contains("rétablissement personnel") && !q.get("where").contains("professionnel"),
                q.get("where"));
        assertEquals("dateparution desc, id desc", q.get("order_by"));
        // 6 annonces reçues : le redressement (faux positif) et le rétablissement professionnel sont écartés
        assertTrue(t.startsWith("4 annonce(s) au BODACC, les plus récentes d'abord (rangs 1 à 4)."), t);
        assertTrue(t.contains("Répartition : rp_sans_lj 1, rp_avec_lj_cloture 1, rp_avec_lj_ouverture 1, surendettement 1."), t);
        assertTrue(t.contains("1. 2026-12-11 · Rétablissement personnel sans liquidation judiciaire\n"
                + "   DUPONT, Jeanne (84300 CAVAILLON)\n"
                + "   Greffe du Tribunal Judiciaire d'Avignon · jugement du 2026-07-01 · RG 26/01019\n"
                + "   « Prononce le rétablissement personnel sans LJ - N° RG : 26/01019 »\n"
                + "   id : A202602384036 · url : https://www.bodacc.fr/"), t);
        assertTrue(t.contains("Clôture du rétablissement personnel avec liquidation judiciaire (insuffisance d'actif)"), t);
        assertFalse(t.contains("LEROY") || t.contains("MOREAU"), t);
        assertTrue(t.endsWith(BodaccTools.COUVERTURE), t);
    }

    @Test
    void retablissementFiltresEtPages() throws Exception {
        String t = call("bodacc_retablissement_personnel", "{\"departement\":\"84\",\"tribunal\":\"avignon\","
                + "\"nom\":\"petit\",\"date_min\":\"2026-01-01\",\"date_max\":\"2026-12-31\"}");
        String where = sentQuery(true).get("where");
        assertTrue(where.contains("(dateparution >= date'2026-01-01')") && where.contains("(dateparution <= date'2026-12-31')")
                && where.contains("(numerodepartement = \"84\")"), where);
        assertFalse(where.toLowerCase().contains("petit"), "le nom n'est jamais envoyé à la DILA : " + where);
        assertTrue(t.startsWith("1 annonce(s)") && t.contains("PETIT, Anne"), t);
        assertTrue(t.contains("Rétablissement personnel avec liquidation judiciaire (ouverture)"), t);
    }

    @Test
    void retablissementProfessionnelEtSuite() throws Exception {
        String t = call("bodacc_retablissement_personnel", "{\"categorie\":[\"retablissement_professionnel\"]}");
        assertTrue(sentQuery(true).get("where").contains("familleavis = \"retablissement_professionnel\""));
        assertTrue(t.startsWith("1 annonce(s)") && t.contains("MOREAU, Jean"), t);

        setUp();
        String page = call("bodacc_retablissement_personnel", "{\"inclure_professionnel\":true,\"limite\":2,\"debut\":2}");
        assertTrue(page.startsWith("5 annonce(s) au BODACC, les plus récentes d'abord (rangs 3 à 4)."), page);
        assertTrue(page.contains("\n3. 2026-10-04") && page.contains("\n4. 2026-08-02") && !page.contains("\n5. "), page);
        assertTrue(page.contains("[Suite : rappeler l'outil avec debut=4.]"), page);
    }

    @Test
    void retablissementAucuneAnnonce() throws Exception {
        String t = call("bodacc_retablissement_personnel", "{\"nom\":\"inconnu\"}");
        assertTrue(t.startsWith("Aucune annonce"), t);
        assertThrows(IllegalArgumentException.class,
                () -> call("bodacc_retablissement_personnel", "{\"categorie\":[\"faillite\"]}"));
        assertThrows(IllegalArgumentException.class,
                () -> call("bodacc_retablissement_personnel", "{\"departement\":\"Vaucluse\"}"));
    }

    // ------------------------------------------------------------------ bodacc_rechercher

    @Test
    void rechercheMulticritere() throws Exception {
        when(client.records(anyMap())).thenReturn(M.createObjectNode().put("total_count", 1)
                .set("results", M.createArrayNode().add(fixture("export-entreprise.json").get(3))));
        String t = call("bodacc_rechercher", "{\"texte\":\"menuiserie\",\"expression_exacte\":true,"
                + "\"famille\":[\"modification\",\"collective\"],\"type_avis\":\"rectificatif\",\"bulletin\":\"b\","
                + "\"siren\":\"123 456 789\",\"nom\":\"exemple\",\"departement\":\"13\",\"code_postal\":\"13001\","
                + "\"ville\":\"Marseille\",\"tribunal\":\"Marseille\",\"date_min\":\"2025-01-01\",\"tri\":\"ancien\",\"limite\":5}");
        Map<String, String> q = sentQuery(false);
        assertEquals("(search(\"\\\"menuiserie\\\"\")) and ((familleavis = \"modification\") or (familleavis = \"collective\")) "
                + "and (typeavis = \"rectificatif\") and (publicationavis = \"B\") and (registre = \"123456789\") "
                + "and ((search(commercant, \"exemple\")) or (search(listepersonnes, \"exemple\"))) "
                + "and (numerodepartement = \"13\") and (cp = \"13001\") and (ville like \"Marseille\") "
                + "and (tribunal like \"Marseille\") and (dateparution >= date'2025-01-01')", q.get("where"));
        assertEquals("dateparution asc, id asc", q.get("order_by"));
        assertEquals("5", q.get("limit"));
        assertEquals("0", q.get("offset"));
        assertTrue(t.startsWith("1 annonce(s) au BODACC pour ces critères ; les 1 premières :\n\n1. 2025-04-01 · BODACC B"), t);
        assertFalse(t.contains("[Suite"), t);
    }

    @Test
    void rechercheAvecCurseur() throws Exception {
        JsonNode rows = fixture("export-entreprise.json");
        when(client.records(anyMap())).thenReturn(M.createObjectNode().put("total_count", 40)
                .set("results", M.createArrayNode().add(rows.get(0)).add(rows.get(1))));
        String t = call("bodacc_rechercher", "{\"limite\":2,\"curseur\":\"2026-11-02:4\"}");
        Map<String, String> q = sentQuery(false);
        assertEquals("dateparution <= date'2026-11-02'", q.get("where"));
        assertEquals("4", q.get("offset"));
        assertTrue(t.startsWith("40 annonce(s) à partir du curseur 2026-11-02:4 ; les 2 suivantes :"), t);
        assertTrue(t.endsWith("[Suite : rappeler l'outil avec les mêmes critères et curseur=2026-06-15:1.]"), t);
    }

    @Test
    void rechercheRefusEtVide() throws Exception {
        when(client.records(anyMap())).thenReturn(M.readTree("{\"total_count\":0,\"results\":[]}"));
        assertEquals("Aucune annonce BODACC ne correspond à ces critères.", call("bodacc_rechercher", "{}"));
        assertThrows(IllegalArgumentException.class, () -> call("bodacc_rechercher", "{\"code_postal\":\"13\"}"));
        assertThrows(IllegalArgumentException.class, () -> call("bodacc_rechercher", "{\"siren\":\"abc\"}"));
        assertThrows(ToolError.class, () -> call("bodacc_rechercher", "{\"curseur\":\"2026-01-01:9990\",\"limite\":20}"));
    }

    // ------------------------------------------------------------------ bodacc_entreprise

    @Test
    void entrepriseSyntheseEtChronologie() throws Exception {
        when(client.export(anyMap())).thenReturn(fixture("export-entreprise.json"));
        String t = call("bodacc_entreprise", "{\"siren\":\"123 456 789\",\"limite\":2}");
        Map<String, String> q = sentQuery(true);
        assertEquals("registre = \"123456789\"", q.get("where"));
        assertTrue(t.startsWith("EXEMPLE BOIS — SIREN 123 456 789\n"), t);
        assertTrue(t.contains("Chronologie, les plus récentes d'abord (hors 2 dépôts des comptes : inclure_depots=true "
                + "pour les voir) — rangs 1 à 2 sur 4 :\n"
                + "- 2026-11-02 · Radiations · Radiation du registre du commerce et des sociétés. · id B202602000003\n"
                + "- 2026-06-15 · Procédures collectives · Jugement d'ouverture de liquidation judiciaire"), t);
        assertTrue(t.endsWith("[Suite : rappeler l'outil avec debut=2.]"), t);

        setUp();
        when(client.export(anyMap())).thenReturn(fixture("export-entreprise.json"));
        String tout = call("bodacc_entreprise", "{\"siren\":\"123456789\",\"inclure_depots\":true,\"debut\":2}");
        assertTrue(tout.contains("Chronologie, les plus récentes d'abord — rangs 3 à 6 sur 6 :\n- 2026-05-20 · Dépôts des comptes"), tout);
        assertTrue(tout.contains("· Modifications diverses · Avis rectificatif ·"), tout);
        assertFalse(tout.contains("[Suite"), tout);
    }

    @Test
    void entrepriseInconnue() throws Exception {
        when(client.export(anyMap())).thenReturn(M.createArrayNode());
        assertTrue(call("bodacc_entreprise", "{\"siren\":\"999999999\"}").startsWith("Aucune annonce BODACC pour le SIREN 999999999"));
        assertThrows(IllegalArgumentException.class, () -> call("bodacc_entreprise", "{}"));
    }
}
