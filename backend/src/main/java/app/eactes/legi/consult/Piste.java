package app.eactes.legi.consult;

import java.time.LocalDate;
import java.time.ZoneOffset;

import org.springframework.http.ResponseEntity;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Conventions of the live Légifrance API (PISTE) where they differ from its swagger, measured on the reference
 * responses (backend/src/test/resources/piste): dates are epoch milliseconds (UTC midnight), DILA's open end
 * 2999-01-01 included; some fields keep PISTE's Java bean names (isMultipleVersions).
 */
final class Piste {

    static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    static final LocalDate END = LocalDate.of(2999, 1, 1);
    static final long END_MS = ms(END);

    private Piste() {
    }

    static long ms(LocalDate d) {
        return d.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
    }

    /** Epoch ms of an ISO date, null when absent or malformed. */
    static Long ms(String iso) {
        if (iso == null || iso.length() != 10) {
            return null;
        }
        try {
            return ms(LocalDate.parse(iso));
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    static ObjectNode object() {
        return JSON.objectNode();
    }

    /**
     * Our body in place of the generated response type: the answer follows the live API, not the swagger
     * model (see class comment). The generic type is erased at runtime; Jackson writes the node as is.
     */
    @SuppressWarnings("unchecked")
    static <T> ResponseEntity<T> ok(JsonNode body) {
        return (ResponseEntity<T>) (ResponseEntity<?>) ResponseEntity.ok(body);
    }

    /** An arbitrary status with our body in place of the generated response type (see {@link #ok}). */
    @SuppressWarnings("unchecked")
    static <T> ResponseEntity<T> status(int status, JsonNode body) {
        return (ResponseEntity<T>) (ResponseEntity<?>) ResponseEntity.status(status).body(body);
    }

    /** {"executionTime": 0, "dereferenced": false, …}: the envelope of every consult answer. */
    static ObjectNode envelope() {
        ObjectNode n = object();
        n.put("executionTime", 0);
        n.put("dereferenced", false);
        return n;
    }
}
