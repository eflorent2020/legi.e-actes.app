package app.eactes.legi;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * A fake PISTE for the JUDILIBRE proxy tests (the JDK's HttpServer on a loopback port): the OAuth token
 * endpoint (/api/oauth/token, grant client_credentials) plus routes served per path prefix, recording every
 * request the proxy forwards.
 */
public class FakePiste implements AutoCloseable {

    /** One request received: what the caller (the proxy) sent, raw. */
    public record Request(String method, String path, String query, Map<String, List<String>> headers, byte[] body) {

        /** The first value of a header, whatever its case; null when absent. */
        public String header(String name) {
            return headers.entrySet().stream()
                    .filter(e -> e.getKey().equalsIgnoreCase(name))
                    .map(e -> e.getValue().get(0))
                    .findFirst().orElse(null);
        }

        public String bodyText() {
            return new String(body, StandardCharsets.UTF_8);
        }
    }

    /** One canned answer (always served as application/json), with optional extra headers. */
    public record Response(int status, String body, Map<String, String> headers) {

        public static Response json(int status, String body) {
            return new Response(status, body, Map.of());
        }

        /** The same answer with one more header (x-rate-limit, Retry-After…). */
        public Response withHeader(String name, String value) {
            Map<String, String> h = new java.util.LinkedHashMap<>(headers);
            h.put(name, value);
            return new Response(status, body, Map.copyOf(h));
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final AtomicInteger tokenRequests = new AtomicInteger();
    private volatile int expiresIn = 3600;
    private volatile int tokenStatus = 200;

    public FakePiste() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/api/oauth/token", exchange -> serve(exchange, this::tokenAnswer));
        server.start();
    }

    /** The base URL to point the proxy at; the OAuth endpoint lives under it at /api/oauth/token. */
    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public String oauthUrl() {
        return url() + "/api/oauth/token";
    }

    /** Serves the path (a context prefix) with the answer computed per request; replaces a previous route. */
    public FakePiste route(String path, Function<Request, Response> answer) {
        server.createContext(path, exchange -> serve(exchange, answer));
        return this;
    }

    public FakePiste route(String path, Response answer) {
        return route(path, ignored -> answer);
    }

    /** Serves the path by closing the connection without an answer (exercises the proxy's 502). */
    public FakePiste dead(String path) {
        server.createContext(path, exchange -> {
            requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                    exchange.getRequestURI().getQuery(), Map.copyOf(exchange.getRequestHeaders()), new byte[0]));
            exchange.close();
        });
        return this;
    }

    /** The expires_in the token endpoint announces (0: the token is dead on arrival, every call refetches). */
    public FakePiste expiresIn(int seconds) {
        this.expiresIn = seconds;
        return this;
    }

    /** The status the token endpoint answers (anything but 200 breaks the fetch). */
    public FakePiste tokenStatus(int status) {
        this.tokenStatus = status;
        return this;
    }

    public int tokenRequests() {
        return tokenRequests.get();
    }

    public List<Request> requests() {
        return List.copyOf(requests);
    }

    /** Forgets the recorded requests and token count (the routes and the caller's state stay). */
    public void reset() {
        requests.clear();
        tokenRequests.set(0);
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private Response tokenAnswer(Request request) {
        tokenRequests.incrementAndGet();
        if (tokenStatus != 200) {
            return Response.json(tokenStatus, "{\"error\":\"invalid_client\"}");
        }
        return Response.json(200, "{\"access_token\":\"fake-token\",\"token_type\":\"Bearer\",\"expires_in\":"
                + expiresIn + ",\"scope\":\"openid resource.READ\"}");
    }

    private void serve(HttpExchange exchange, Function<Request, Response> answer) throws IOException {
        Request request = new Request(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
                exchange.getRequestURI().getQuery(), Map.copyOf(exchange.getRequestHeaders()),
                exchange.getRequestBody().readAllBytes());
        requests.add(request);
        Response res = answer.apply(request);
        byte[] body = res.body().getBytes(StandardCharsets.UTF_8);
        if (body.length == 0) {
            body = " ".getBytes(StandardCharsets.UTF_8); // sendResponseHeaders(…, 0) would mean chunked
        }
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        res.headers().forEach((k, v) -> exchange.getResponseHeaders().set(k, v));
        exchange.sendResponseHeaders(res.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
