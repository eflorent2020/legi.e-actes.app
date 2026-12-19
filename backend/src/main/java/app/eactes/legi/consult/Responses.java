package app.eactes.legi.consult;

import org.springframework.http.ResponseEntity;

import tools.jackson.databind.JsonNode;

/** Public entry to {@link Piste#ok} for the controllers. */
public final class Responses {

    private Responses() {
    }

    public static <T> ResponseEntity<T> ok(JsonNode body) {
        return Piste.ok(body);
    }
}
