package app.eactes.legi.auth;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/**
 * Le endpoint JWKS de l'émetteur simulé (le {@code /.well-known/jwks.json} de l'API e-actes) sur port de
 * bouclage : les clés qu'il publie, les requêtes qu'il a reçues et l'état de son service — de quoi vérifier le
 * rythme de chargement du cache ({@link JwkKeys}) plutôt que de le supposer.
 */
final class FakeJwks implements AutoCloseable {

    private final HttpServer server;
    private final AtomicInteger hits = new AtomicInteger();
    private volatile String body = json(List.of());
    private volatile int status = 200;

    FakeJwks() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/.well-known/jwks.json", this::serve);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/.well-known/jwks.json";
    }

    /** Le nombre de fois où le service a été interrogé. */
    int hits() {
        return hits.get();
    }

    /** Publie ces clés (leur moitié publique seulement, comme l'API). */
    FakeJwks publish(JWK... keys) {
        return publishRaw(json(Arrays.asList(keys)));
    }

    /** Publie ce texte brut : ni du JSON, ni un JWKSet — l'émetteur simulé répond n'importe quoi. */
    FakeJwks publishRaw(String body) {
        this.body = body;
        return this;
    }

    FakeJwks status(int httpStatus) {
        this.status = httpStatus;
        return this;
    }

    /** Une réponse qui dépasse la taille que le cache accepte d'analyser. */
    FakeJwks huge() {
        return publishRaw("{\"keys\":[" + "\"x\"".repeat(40_000) + "]}");
    }

    private static String json(List<JWK> keys) {
        return new JWKSet(keys).toString(true);   // JSON, moitiés publiques seulement
    }

    private void serve(HttpExchange exchange) throws IOException {
        hits.incrementAndGet();
        byte[] answer = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/jwk-set+json");
        exchange.sendResponseHeaders(status, status == 200 ? answer.length : -1);
        if (status == 200) {
            exchange.getResponseBody().write(answer);
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
