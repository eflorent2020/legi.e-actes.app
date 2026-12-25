package fr.alex_app.mcp.piste;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.http.HttpClient;

import org.junit.jupiter.api.Test;

import fr.alex_app.mcp.FakePiste;
import tools.jackson.databind.json.JsonMapper;

/** The cached PISTE OAuth flow, against the fake PISTE (no Spring context). */
class PisteAuthTest {

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void fetchesWithTheClientCredentialsFlowAndCachesUntilExpiry() throws Exception {
        try (FakePiste fake = new FakePiste()) {
            PisteAuth auth = new PisteAuth(fake.oauthUrl(), "id", "secret", http, mapper);
            assertEquals("fake-token", auth.token());
            assertEquals("fake-token", auth.token());
            assertEquals(1, fake.tokenRequests());   // the second call used the cache

            FakePiste.Request sent = fake.requests().get(0);
            assertEquals("POST", sent.method());
            assertEquals("application/x-www-form-urlencoded", sent.header("Content-Type"));
            assertTrue(sent.bodyText().contains("grant_type=client_credentials"), sent.bodyText());
            assertTrue(sent.bodyText().contains("client_id=id"), sent.bodyText());
            assertTrue(sent.bodyText().contains("client_secret=secret"), sent.bodyText());
            assertTrue(sent.bodyText().contains("scope=openid"), sent.bodyText());

            fake.expiresIn(0);                       // dead on arrival: every call refetches
            auth.invalidate();
            auth.token();
            auth.token();
            assertEquals(3, fake.tokenRequests());
        }
    }

    @Test
    void failsWithoutCredentialsOrOnABrokenTokenEndpoint() throws Exception {
        try (FakePiste fake = new FakePiste()) {
            PisteAuth noCredentials = new PisteAuth(fake.oauthUrl(), "", " ", http, mapper);
            assertThrows(IOException.class, noCredentials::token);
            assertEquals(0, fake.tokenRequests());   // not even a call

            fake.tokenStatus(400);
            PisteAuth auth = new PisteAuth(fake.oauthUrl(), "id", "secret", http, mapper);
            IOException e = assertThrows(IOException.class, auth::token);
            assertTrue(e.getMessage().contains("400"), e.getMessage());
        }
    }
}
