package app.eactes.legi.consult;

import org.springframework.http.ResponseEntity;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Public entry to {@link Piste#ok} for the controllers. */
public final class Responses {

    private Responses() {
    }

    public static <T> ResponseEntity<T> ok(JsonNode body) {
        return Piste.ok(body);
    }

    /**
     * 400 with PISTE's validation body — what the live API answers for consult parameters it cannot
     * resolve (unknown text id, unusable date; recorded in legiPart-unknown-textid.json).
     */
    public static <T> ResponseEntity<T> invalid() {
        ObjectNode body = Piste.object();
        body.put("timestamp", System.currentTimeMillis());
        body.put("error", 400);
        body.put("status", "Bad Request");
        body.put("message", "L'expression à valider est fausse.");
        body.putNull("errorCode");
        body.putNull("exceptionDetails");
        return Piste.status(400, body);
    }
}
