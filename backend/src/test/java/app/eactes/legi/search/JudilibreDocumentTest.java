package app.eactes.legi.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The ES document of a JUDILIBRE decision: text cut by zone, rest in hors_zone, headnotes, visas, rank. */
class JudilibreDocumentTest {

    static final JsonMapper M = JsonMapper.builder().build();

    @Test
    void leTexteEstDecoupeParZoneEtLeResteVaDansHorsZone() {
        String text = "INTRO texte. EXPOSE des faits. ENTRE-DEUX. MOTIFS. DISPOSITIF.";
        JsonNode zones = M.readTree("""
                {"introduction":[{"start":0,"end":12}],"expose":[{"start":13,"end":30}],
                 "motivations":[{"start":43,"end":50}],"dispositif":[{"start":51,"end":62}]}""");

        Map<String, String> z = JudilibreDocument.zones(text, zones);

        assertThat(z).containsEntry("introduction", "INTRO texte.").containsEntry("expose", "EXPOSE des faits.")
                .containsEntry("motivations", "MOTIFS.").containsEntry("dispositif", "DISPOSITIF.")
                .containsEntry("hors_zone", "ENTRE-DEUX.").doesNotContainKey("moyens");
    }

    @Test
    void decalagesHorsTexteRognesChevauchementsEtSegmentsMultiples() {
        String text = "abcdefghij";
        JsonNode zones = M.readTree("""
                {"introduction":[{"start":-5,"end":3},{"start":8,"end":99}],
                 "expose":[{"start":2,"end":5}],
                 "moyens":[{"start":7,"end":7}]}""");

        Map<String, String> z = JudilibreDocument.zones(text, zones);

        assertThat(z).containsEntry("introduction", "abc\n\nij").containsEntry("expose", "cde")
                .containsEntry("hors_zone", "fgh").doesNotContainKey("moyens");
    }

    @Test
    void sansZoneToutLeTexteVaDansHorsZone() {
        assertThat(JudilibreDocument.zones("  Texte seul.  ", M.readTree("{}")))
                .containsExactly(Map.entry("hors_zone", "Texte seul."));
    }

    @Test
    void rangDePublication() {
        assertThat(JudilibreDocument.pubRank(List.of("c", "b"))).isEqualTo(4);
        assertThat(JudilibreDocument.pubRank(List.of("r"))).isEqualTo(3);
        assertThat(JudilibreDocument.pubRank(List.of("l", "c"))).isEqualTo(2);
        assertThat(JudilibreDocument.pubRank(List.of("n"))).isZero();
        assertThat(JudilibreDocument.pubRank(List.of())).isZero();
    }

    @Test
    void documentCompletDepuisUneVraieDecision() throws Exception {
        ObjectNode api = (ObjectNode) M.readTree(Files.readString(Path.of("src/test/resources/judilibre/judilibre-decision.json")));
        String text = api.remove("text").asString();
        Map<String, Object> columns = new HashMap<>();
        columns.put("id", api.path("id").asString());
        columns.put("jurisdiction", "cc");
        columns.put("numbers", List.of("18-19.080"));
        columns.put("ecli", null);
        columns.put("es_key", api.path("id").asString());

        Map<String, Object> doc = JudilibreDocument.of(columns, text, api);

        assertThat(doc).containsEntry("jurisdiction", "cc").containsKey("es_key").doesNotContainKey("ecli")
                .containsEntry("pub_rank", 0)   // from the publication column (keys), absent here
                // the fixture's text stops at 3001 characters, its zones go on to 26150: later zones are empty
                .containsKeys("introduction", "expose", "moyens").doesNotContainKeys("motivations", "dispositif");
        @SuppressWarnings("unchecked")
        List<String> visa = (List<String>) doc.get("visa");
        // kept raw, as JUDILIBRE indexes it (its ranking depends on the link tokens)
        assertThat(visa).isNotEmpty().anySatisfy(v -> assertThat(v).contains("<a href=\"https://www.legifrance"));
        @SuppressWarnings("unchecked")
        List<String> titles = (List<String>) doc.get("titlesAndSummaries");
        assertThat(titles.getFirst()).startsWith("SECURITE SOCIALE, ACCIDENT DU TRAVAIL");
        int indexed = JudilibreDocument.ZONES.stream().mapToInt(zn -> ((String) doc.getOrDefault(zn, "")).length()).sum()
                + ((String) doc.getOrDefault("hors_zone", "")).length();
        assertThat(indexed).as("the text is indexed once, minus blanks between zones")
                .isBetween(text.strip().length() - 400, text.length());
    }
}
