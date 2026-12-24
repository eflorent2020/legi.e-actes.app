package app.eactes.legi.api;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.Locale;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import app.eactes.legi.piste.PisteAuth;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JUDILIBRE endpoints (the vendored contract openapi/judilibre.json): a generic pass-through proxy to the
 * live JUDILIBRE API on PISTE. Everything under /judilibre is forwarded as is — method, path, query, headers
 * and body — with our PISTE Bearer token ({@link PisteAuth}, cached; a 401 from the upstream retries once
 * with a fresh token) in place of any client credential, and the upstream answer (status, headers, body) is
 * returned unchanged. Our side has no authentication; without PISTE credentials, or when the token request
 * or the upstream fails, the answer is the proxy's 502.
 */
@RestController
public class JudilibreProxyController {

    private static final Logger log = LoggerFactory.getLogger(JudilibreProxyController.class);

    private static final String PREFIX = "/judilibre";
    /** Où la réponse a été calculée : live (JUDILIBRE en direct) ; plus tard shadow/local (JUDILIBRE-importer.md §11). */
    static final String BACKEND_HEADER = "X-Judilibre-Backend";
    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    /**
     * Hop-by-hop headers (RFC 9110 §7.6.1) plus what the proxy manages itself, never forwarded: our side's
     * Authorization is replaced by the PISTE token, the content length is recomputed on both legs, the CORS
     * headers of the upstream are dropped (our CorsConfig answers for this deployment).
     */
    private static final Set<String> SKIP_REQUEST = Set.of("host", "connection", "keep-alive", "proxy-authenticate",
            "proxy-authorization", "te", "trailer", "transfer-encoding", "upgrade", "content-length", "authorization");
    private static final Set<String> SKIP_RESPONSE = Set.of("connection", "keep-alive", "proxy-authenticate",
            "proxy-authorization", "te", "trailer", "transfer-encoding", "upgrade", "content-length");

    private final String upstream;   // normalized: no trailing slash
    private final PisteAuth auth;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public JudilibreProxyController(ObjectMapper mapper,
            @Value("${legi.judilibre.url:https://api.piste.gouv.fr/cassation/judilibre/v1.0}") String upstream,
            @Value("${legi.piste.oauth-url:https://oauth.piste.gouv.fr/api/oauth/token}") String oauthUrl,
            @Value("${legi.judilibre.client-id:}") String clientId,
            @Value("${legi.judilibre.client-secret:}") String clientSecret) {
        this.mapper = mapper;
        this.upstream = upstream.endsWith("/") ? upstream.substring(0, upstream.length() - 1) : upstream;
        this.auth = new PisteAuth(oauthUrl, clientId, clientSecret, http, mapper);
    }

    @RequestMapping(PREFIX + "/**")
    ResponseEntity<byte[]> proxy(HttpServletRequest request) {
        URI uri;
        byte[] body;
        try {
            uri = URI.create(upstream + request.getRequestURI().substring(PREFIX.length())
                    + (request.getQueryString() == null ? "" : "?" + request.getQueryString()));
            body = request.getInputStream().readAllBytes();
        } catch (IllegalArgumentException e) {
            return answer(400, "BAD_REQUEST", request, "unproxyable request URI (" + e.getMessage() + ")");
        } catch (IOException e) {
            return answer(400, "BAD_REQUEST", request, "unreadable request body");
        }
        try {
            HttpResponse<byte[]> res = forward(request, uri, body, auth.token());
            if (res.statusCode() == 401) {          // a stale or revoked token: one retry with a fresh one
                auth.invalidate();
                res = forward(request, uri, body, auth.token());
            }
            HttpHeaders headers = new HttpHeaders();
            res.headers().map().forEach((name, values) -> {
                String lower = name.toLowerCase(Locale.ROOT);
                if (!lower.startsWith(":") && !SKIP_RESPONSE.contains(lower) && !lower.startsWith("access-control-")) {
                    values.forEach(value -> headers.add(name, value));
                }
            });
            headers.set(BACKEND_HEADER, "live");
            return new ResponseEntity<>(res.body(), headers, HttpStatusCode.valueOf(res.statusCode()));
        } catch (IOException e) {
            log.warn("JUDILIBRE proxy: {} {} failed: {}", request.getMethod(), uri, e.toString());
            return answer(502, "BAD_GATEWAY", request, "the JUDILIBRE upstream did not answer (" + e.getMessage() + ")");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return answer(502, "BAD_GATEWAY", request, "interrupted while calling the JUDILIBRE upstream");
        }
    }

    private HttpResponse<byte[]> forward(HttpServletRequest request, URI uri, byte[] body, String token)
            throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(uri).timeout(TIMEOUT);
        for (String name : Collections.list(request.getHeaderNames())) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (SKIP_REQUEST.contains(lower) || lower.startsWith("access-control-")) {
                continue;
            }
            for (String value : Collections.list(request.getHeaders(name))) {
                b.header(name, value);
            }
        }
        b.header("Authorization", "Bearer " + token);
        b.method(request.getMethod(), body.length > 0 ? HttpRequest.BodyPublishers.ofByteArray(body)
                : HttpRequest.BodyPublishers.noBody());
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** The proxy's own answers, shaped like the contract's 501 ({@link ApiExceptionHandler}). */
    private ResponseEntity<byte[]> answer(int status, String error, HttpServletRequest request, String message) {
        ObjectNode doc = mapper.createObjectNode();
        doc.put("error", error);
        doc.put("operation", request.getMethod() + " " + request.getRequestURI());
        doc.put("message", message);
        return ResponseEntity.status(status)
                .header(BACKEND_HEADER, "live")
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapper.writeValueAsBytes(doc));
    }
}
