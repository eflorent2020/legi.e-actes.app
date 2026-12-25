package fr.alex_app.mcp.judilibre;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/** Une décision JUDILIBRE mise en colonnes : dates (y compris aberrantes), version, caractère NUL retiré. */
class DecisionRowTest {

    static final ObjectMapper M = new ObjectMapper();

    @Test
    void colonnesDateEtVersion() {
        DecisionRow r = DecisionRow.of(M.readTree("{\"id\":\"a1\",\"jurisdiction\":\"ca\",\"decision_date\":"
                + "\"0201-02-24\",\"update_date\":\"2026-12-23\",\"update_datetime\":\"2026-12-23T09:14:06.887Z\","
                + "\"publication\":[\"b\"],\"numbers\":[\"21-10.123\"],\"files\":[{\"type\":\"prep_rapp\"}],"
                + "\"text\":\"T\",\"particularInterest\":true}"));
        assertThat(r.decisionDate()).isEqualTo(LocalDate.of(201, 2, 24));
        assertThat(r.version()).isEqualTo(Instant.parse("2026-12-23T09:14:06.887Z"));
        assertThat(r.fileTypes()).containsExactly("prep_rapp");
        assertThat(r.particularInterest()).isTrue();
        assertThat(r.doc()).doesNotContain("\"text\"");
        assertThat(DecisionRow.of(M.readTree("{\"id\":\"b\",\"update_date\":\"2026-01-02\",\"decision_date\":"
                + "\"pas-une-date\"}")).version()).isEqualTo(Instant.parse("2026-01-02T00:00:00Z"));
    }

    @Test
    void caractereNulRetireDuTexteEtDuDocument() {
        DecisionRow r = DecisionRow.of(M.readTree("{\"id\":\"n1\",\"jurisdiction\":\"cc\",\"text\":\"avant\\u0000"
                + "apres\",\"summary\":\"s\\u0000\",\"visa\":[{\"title\":\"art\\u0000 1\"}]}"));
        assertThat(r.text()).isEqualTo("avantapres");
        assertThat(r.summary()).isEqualTo("s");
        assertThat(r.doc()).doesNotContain("\\u0000").contains("art 1");
    }
}
