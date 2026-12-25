package fr.alex_app.mcp.judilibre.local;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The verdict of the shadow block: null until decision and texte have their minimum sample (no traffic never
 * validates the copy), then true only if every measured category and the global limits pass.
 */
class ShadowReportTest {

    static ShadowReport.Sums sums(long compared, double rateNumerator) {
        // found / firstEqual / totalEqual / overlapSum all set from the same numerator
        long n = Math.round(rateNumerator);
        return new ShadowReport.Sums(compared, compared, 0, 0, 0, 0, 0, 0, compared * 10, 0, 0, rateNumerator, n, n, n);
    }

    @Test
    void sansTraficLeVerdictEstNonMesure() {
        Map<String, Object> v = ShadowReport.verdict(Map.of(), "shadow", null, 0);
        assertThat(v.get("valide")).isNull();
        assertThat(v.get("version_traduction")).isEqualTo(SearchTranslation.VERSION);
        assertThat(v.get("actif")).isEqualTo(true);
    }

    @Test
    void lesCategoriesObligatoiresDoiventEtreMesurees() {
        Map<String, ShadowReport.Sums> s = new HashMap<>();
        s.put("decision", sums(500, 500));
        s.put("texte", sums(199, 199));   // one short of the sample
        assertThat(ShadowReport.verdict(s, "shadow", "2026-12-25", 3).get("valide")).isNull();
        s.put("texte", sums(200, 160));   // overlap 0.8 ≥ 0.7
        assertThat(ShadowReport.verdict(s, "shadow", "2026-12-25", 3).get("valide")).isEqualTo(true);
    }

    @Test
    void uneCategorieMesureeSousSonSeuilInvalide() {
        Map<String, ShadowReport.Sums> s = new HashMap<>();
        s.put("decision", sums(500, 500));
        s.put("texte", sums(300, 270));
        s.put("visa", sums(60, 30));      // overlap 0.5 < 0.8
        assertThat(ShadowReport.verdict(s, "shadow", null, 1).get("valide")).isEqualTo(false);
        s.put("visa", sums(10, 0));       // below its sample: not measured, does not block
        assertThat(ShadowReport.verdict(s, "shadow", null, 1).get("valide")).isEqualTo(true);
    }

    @Test
    void limitesGlobales() {
        Map<String, ShadowReport.Sums> s = new HashMap<>();
        s.put("decision", new ShadowReport.Sums(1000, 500, 20, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 500));   // 2 % dropped
        s.put("texte", sums(300, 270));
        Map<String, Object> v = ShadowReport.verdict(s, "live", null, 1);
        assertThat(v.get("valide")).isEqualTo(false);
        assertThat(v.get("actif")).isEqualTo(false);
    }
}
