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
}
