package fr.alex_app.mcp.api;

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

import fr.alex_app.mcp.judilibre.local.JudilibreBackend;
import fr.alex_app.mcp.judilibre.local.JudilibreModeConfig;
import fr.alex_app.mcp.judilibre.local.LocalJudilibreSource;
import fr.alex_app.mcp.piste.PisteAuth;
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
 *
 * <p>By mode (ALEX_MCP_JUDILIBRE_BACKEND, docs/JUDILIBRE-importer.md §11): {@code local} answers the GETs of
 * /search, /decision, /taxonomy, /stats and /healthcheck from the copy (live when the copy is stale or fails,
 * or lacks the decision); {@code shadow} forwards, then hands the live answer to the background comparison.
 * {@code X-Judilibre-Backend} says who computed the answer served: live or local.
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
    private final org.springframework.beans.factory.ObjectProvider<JudilibreModeConfig.Routing> routing;

    public JudilibreProxyController(ObjectMapper mapper,
            @Value("${alex.alex_mcp.judilibre.url:https://api.piste.gouv.fr/cassation/judilibre/v1.0}") String upstream,
            @Value("${alex.alex_mcp.piste.oauth-url:https://oauth.piste.gouv.fr/api/oauth/token}") String oauthUrl,
            @Value("${alex.alex_mcp.judilibre.client-id:}") String clientId,
            @Value("${alex.alex_mcp.judilibre.client-secret:}") String clientSecret,
            org.springframework.beans.factory.ObjectProvider<JudilibreModeConfig.Routing> routing) {
        this.routing = routing;
        this.mapper = mapper;
        this.upstream = upstream.endsWith("/") ? upstream.substring(0, upstream.length() - 1) : upstream;
        this.auth = new PisteAuth(oauthUrl, clientId, clientSecret, http, mapper);
    }

    @RequestMapping(PREFIX + "/**")
    ResponseEntity<byte[]> proxy(HttpServletRequest request) {
        JudilibreModeConfig.Routing r = routing.getIfAvailable();
        String path = request.getRequestURI().substring(PREFIX.length());
        boolean get = "GET".equals(request.getMethod());
        if (r != null && get && r.backend() == JudilibreBackend.LOCAL && LocalJudilibreSource.PATHS.contains(path)
                && !r.freshness().stale()) {
            ResponseEntity<byte[]> local = local(r, path, request);
            if (local != null) {
                return local;
            }
        }
        ResponseEntity<byte[]> live = forward(request);
        if (r != null && get && r.backend() == JudilibreBackend.SHADOW) {
            int status = live.getHeaders().containsHeader(PROXY_ERROR) ? 0 : live.getStatusCode().value();
            byte[] body = live.getBody();
            r.shadow().submit(path, params(request), status, () -> mapper.readTree(body));
        }
        return live;
    }

    /** The copy's answer, or null to ask the live API (path not served, decision missing, local failure). */
    private ResponseEntity<byte[]> local(JudilibreModeConfig.Routing r, String path, HttpServletRequest request) {
        try {
            return ResponseEntity.ok().header(BACKEND_HEADER, "local").contentType(MediaType.APPLICATION_JSON)
                    .body(mapper.writeValueAsBytes(r.local().get(path, params(request))));
        } catch (LocalJudilibreSource.LocalError e) {
            if (e.status() == 404 && path.equals("/decision")) {
                return null;   // published since the last sync
            }
            return answer(e.status(), e.status() == 404 ? "NOT_FOUND" : "BAD_REQUEST", request, e.getMessage(), "local");
        } catch (RuntimeException e) {
            log.warn("JUDILIBRE local {} failed, live fallback: {}", path, e.toString());
            return null;
        }
    }

    /** The request's parameters, each as the list of its values. */
    static java.util.Map<String, java.util.List<String>> params(HttpServletRequest request) {
        java.util.Map<String, java.util.List<String>> out = new java.util.LinkedHashMap<>();
        request.getParameterMap().forEach((k, v) -> out.put(k, java.util.List.of(v)));
        return out;
    }

    private ResponseEntity<byte[]> forward(HttpServletRequest request) {
        URI uri;
        byte[] body;
        try {
            uri = URI.create(upstream + request.getRequestURI().substring(PREFIX.length())
                    + (request.getQueryString() == null ? "" : "?" + request.getQueryString()));
            body = request.getInputStream().readAllBytes();
        } catch (IllegalArgumentException e) {
            return answer(400, "BAD_REQUEST", request, "unproxyable request URI (" + e.getMessage() + ")", "live");
        } catch (IOException e) {
            return answer(400, "BAD_REQUEST", request, "unreadable request body", "live");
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
            return answer(502, "BAD_GATEWAY", request, "the JUDILIBRE upstream did not answer (" + e.getMessage() + ")",
                    "live");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return answer(502, "BAD_GATEWAY", request, "interrupted while calling the JUDILIBRE upstream", "live");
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
    /** Marks the proxy's own error answers (no upstream answer: a live error for the shadow comparison). */
    static final String PROXY_ERROR = "X-Judilibre-Proxy-Error";

    private ResponseEntity<byte[]> answer(int status, String error, HttpServletRequest request, String message,
            String backend) {
        ObjectNode doc = mapper.createObjectNode();
        doc.put("error", error);
        doc.put("operation", request.getMethod() + " " + request.getRequestURI());
        doc.put("message", message);
        ResponseEntity.BodyBuilder b = ResponseEntity.status(status).header(BACKEND_HEADER, backend);
        if (status == 502) {
            b.header(PROXY_ERROR, "true");
        }
        return b
                .contentType(MediaType.APPLICATION_JSON)
                .body(mapper.writeValueAsBytes(doc));
    }
}
