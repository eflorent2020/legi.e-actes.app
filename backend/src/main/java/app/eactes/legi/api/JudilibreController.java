package app.eactes.legi.api;

import org.springframework.web.bind.annotation.RestController;

import app.eactes.legi.generated.judilibre.api.DefaultApi;

/**
 * The JUDILIBRE contract (Cour de cassation, openapi/judilibre.json): its vendored paths carry the /judilibre
 * prefix (GET /judilibre/search, …), like the légifrance ones carry /legifrance. Every operation answers
 * 501 Not Implemented through the generated default methods until the proxy to the live JUDILIBRE API lands,
 * operation by operation.
 */
@RestController
public class JudilibreController implements DefaultApi {
}
