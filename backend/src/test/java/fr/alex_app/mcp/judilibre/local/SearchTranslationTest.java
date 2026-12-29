package fr.alex_app.mcp.judilibre.local;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * The /search translation follows the query JUDILIBRE runs (its searchQuery, captured from live answers on
 * 2026-12-24): fields and weights, operators, default jurisdiction, number filter, theme, ranking, sorts.
 */
class SearchTranslationTest {

    static Map<String, List<String>> p(String... kv) {
        Map<String, List<String>> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.computeIfAbsent(kv[i], k -> new java.util.ArrayList<>()).add(kv[i + 1]);
        }
        return m;
    }

    @Test
    void assouplissementAndEnOrCommeJudilibre() {
        Map<String, List<String>> and = p("query", "obligation de conseil prestataire profane", "operator", "AND",
                "jurisdiction", "cc", "publication", "b");
        Map<String, List<String>> or = SearchTranslation.relaxed(and);
        assertThat(or).containsEntry("operator", List.of("or"))
                .containsEntry("query", List.of("obligation de conseil prestataire profane"))
                .containsEntry("publication", List.of("b"));
        assertThat(and).containsEntry("operator", List.of("AND"));   // the request as asked is kept
        assertThat(bool(SearchTranslation.of(or)).toString()).contains("\"operator\":\"or\"");
        // nothing to relax: OR already (default), or an exact phrase
        assertThat(SearchTranslation.relaxed(p("query", "faute inexcusable"))).isNull();
        assertThat(SearchTranslation.relaxed(p("query", "faute inexcusable", "operator", "or"))).isNull();
        assertThat(SearchTranslation.relaxed(p("query", "faute inexcusable", "operator", "exact"))).isNull();
    }

    static JsonNode bool(SearchTranslation.Translation t) {
        return t.body().path("query").path("function_score").path("query").path("bool");
    }

    @Test
    void texteSurToutLeTexteOuParDefautEtCourDeCassationParDefaut() {
        SearchTranslation.Translation t = SearchTranslation.of(p("query", "bail commercial", "page_size", "3"));
        // v2: the whole text scored as one field (BM25F over the zones), like JUDILIBRE's single text field
        JsonNode cf = bool(t).path("must").path("combined_fields");
        assertThat(cf.path("query").asString()).isEqualTo("bail commercial");
        assertThat(cf.path("operator").asString()).isEqualTo("or");
        assertThat(cf.path("fields")).hasSize(7);   // the zones + hors_zone: the whole text, indexed once
        assertThat(bool(t).path("filter").toString()).contains("{\"terms\":{\"jurisdiction\":[\"cc\"]}}");
        assertThat(t.body().path("query").path("function_score").path("functions")).hasSize(9);
        assertThat(t.body().path("sort").toString()).isEqualTo("[{\"_score\":{\"order\":\"desc\"}},{\"decision_date\":{\"order\":\"desc\"}}]");
        assertThat(t.body().path("size").asInt()).isEqualTo(3);
        assertThat(t.highlights()).containsValue("text");
        assertThat(t.category()).isEqualTo("texte");
        assertThat(t.echo().toString()).contains("\"query\":\"bail commercial\"").contains("\"page_size\":3")
                .contains("\"jurisdiction\":[]").contains("\"field\":[]");
    }

    @Test
    void exactEtAnd() {
        JsonNode exact = bool(SearchTranslation.of(p("query", "bail commercial", "operator", "exact")))
                .path("must").path("simple_query_string");
        assertThat(exact.path("query").asString()).isEqualTo("\"bail commercial\"");
        assertThat(exact.path("default_operator").asString()).isEqualTo("AND");
        // v3: the whole text in one field, like JUDILIBRE's text.exact; highlighted in the zones
        assertThat(exact.path("fields").toString()).isEqualTo("[\"text_exact\"]");
        assertThat(exact.path("fuzzy_max_expansions").asInt()).isZero();
        SearchTranslation.Translation t = SearchTranslation.of(p("query", "bail commercial", "operator", "exact"));
        assertThat(t.highlights()).containsKey("motivations.exact");
        assertThat(t.body().path("highlight").path("highlight_query").path("simple_query_string").path("fields")
                .toString()).contains("motivations.exact");
        assertThat(bool(SearchTranslation.of(p("query", "x", "operator", "and"))).path("must")
                .path("combined_fields").path("operator").asString()).isEqualTo("and");
    }

    @Test
    void champsPonderesCommeJudilibre() {
        SearchTranslation.Translation t = SearchTranslation.of(p("query", "article 1240", "field", "visa"));
        assertThat(bool(t).path("must").path("simple_query_string").path("fields").toString()).isEqualTo("[\"visa^10\"]");
        assertThat(t.highlights()).containsEntry("visa", "visa");
        assertThat(t.category()).isEqualTo("visa");
        JsonNode zones = bool(SearchTranslation.of(p("query", "x", "field", "motivations", "field", "dispositif",
                "field", "introduction"))).path("must").path("simple_query_string").path("fields");
        assertThat(zones.toString()).isEqualTo("[\"motivations^6\",\"dispositif^6\",\"introduction^2\"]");
    }

    @Test
    void numeroDePourvoiFiltreSurSesChiffres() {
        SearchTranslation.Translation t = SearchTranslation.of(p("query", "21-14.567"));
        assertThat(bool(t).has("must")).isFalse();
        assertThat(bool(t).path("filter").toString()).contains("{\"wildcard\":{\"number_digits\":{\"value\":\"*2114567\"}}}");
        assertThat(t.category()).isEqualTo("numero");
        assertThat(SearchTranslation.of(p("query", "26/02610")).category()).isEqualTo("numero");
        assertThat(SearchTranslation.of(p("query", "bail 2024")).category()).isEqualTo("texte");
    }

    @Test
    void themeAjouteALaRequeteEtCherchedansLesTitres() {
        JsonNode sqs = bool(SearchTranslation.of(p("query", "licenciement", "theme", "x")))
                .path("must").path("simple_query_string");
        assertThat(sqs.path("query").asString()).isEqualTo("licenciement x");
        assertThat(sqs.path("fields").toString()).isEqualTo("[\"themes^10\"]");
    }

    @Test
    void filtresSeulsTriParDateSansPonderation() {
        SearchTranslation.Translation t = SearchTranslation.of(p("jurisdiction", "ca", "location", "ca_paris",
                "date_start", "2024-01-01", "date_end", "2024-01-31", "sort", "date", "order", "asc",
                "particularInterest", "true", "withFileOfType", "prep_rapp"));
        assertThat(t.body().path("query").path("function_score").has("functions")).isFalse();
        assertThat(t.body().path("sort").toString()).isEqualTo("[{\"decision_date\":{\"order\":\"asc\"}}]");
        assertThat(bool(t).path("filter").toString())
                .contains("{\"terms\":{\"jurisdiction\":[\"ca\"]}}", "{\"terms\":{\"location\":[\"ca_paris\"]}}",
                        "{\"range\":{\"decision_date\":{\"gte\":\"2024-01-01\",\"lte\":\"2024-01-31\"}}}",
                        "{\"term\":{\"particular_interest\":true}}", "{\"terms\":{\"file_types\":[\"prep_rapp\"]}}");
        assertThat(t.category()).isEqualTo("filtres");
        assertThat(t.highlights()).isEmpty();
    }

    @Test
    void exactSelonLeChamp() {
        // zones and text: a phrase on .exact, no weights; visa, summary, themes: a plain AND, weighted (live)
        JsonNode zone = bool(SearchTranslation.of(p("query", "bail commercial", "field", "motivations", "operator", "exact")))
                .path("must").path("simple_query_string");
        assertThat(zone.path("query").asString()).isEqualTo("\"bail commercial\"");
        assertThat(zone.path("fields").toString()).isEqualTo("[\"motivations.exact\"]");
        JsonNode visa = bool(SearchTranslation.of(p("query", "article L. 452-1", "field", "visa", "operator", "exact")))
                .path("must").path("simple_query_string");
        assertThat(visa.path("query").asString()).isEqualTo("article L. 452-1");
        assertThat(visa.path("fields").toString()).isEqualTo("[\"visa^10\"]");
        assertThat(visa.path("default_operator").asString()).isEqualTo("AND");
        assertThat(visa.path("fuzzy_max_expansions").asInt()).isZero();
    }

    @Test
    void syntaxeEtChampsMelanges() {
        assertThat(bool(SearchTranslation.of(p("query", "bail -commercial"))).path("must").has("simple_query_string"))
                .as("simple_query_string operators keep simple_query_string").isTrue();
        assertThat(bool(SearchTranslation.of(p("query", "sous-traitant"))).path("must").has("combined_fields"))
                .as("a hyphenated word is not an operator").isTrue();
        JsonNode mixed = bool(SearchTranslation.of(p("query", "bail", "field", "summary", "field", "text"))).path("must");
        assertThat(mixed.path("dis_max").path("queries")).hasSize(2);
    }

    @Test
    void triParDateSeulementAvecUnOrdreEtRienSansTexte() {
        assertThat(SearchTranslation.of(p("query", "x", "sort", "date")).body().path("sort").toString())
                .as("JUDILIBRE: sort=date without order sorts by score").contains("_score");
        assertThat(SearchTranslation.of(p("query", "x", "sort", "date", "order", "desc")).body().path("sort").toString())
                .isEqualTo("[{\"decision_date\":{\"order\":\"desc\"}}]");
        assertThat(SearchTranslation.of(p("jurisdiction", "tcom")).empty()).isTrue();
        assertThat(SearchTranslation.of(p("query", "21-14.567")).empty()).isFalse();
        assertThat(SearchTranslation.of(p("theme", "x")).empty()).isFalse();
        assertThat(SearchTranslation.VERSION).isEqualTo(4);
    }

    @Test
    void limitesDePagination() {
        assertThatThrownBy(() -> SearchTranslation.of(p("page_size", "51")))
                .isInstanceOfSatisfying(SearchTranslation.Rejected.class, e -> assertThat(e.status()).isEqualTo(400));
        assertThatThrownBy(() -> SearchTranslation.of(p("page_size", "50", "page", "200")))
                .isInstanceOfSatisfying(SearchTranslation.Rejected.class, e -> assertThat(e.status()).isEqualTo(416));
        assertThatThrownBy(() -> SearchTranslation.of(p("page", "x")))
                .isInstanceOfSatisfying(SearchTranslation.Rejected.class, e -> assertThat(e.status()).isEqualTo(400));
        assertThat(SearchTranslation.of(p("page_size", "50", "page", "199")).body().path("from").asInt()).isEqualTo(9950);
    }
}
