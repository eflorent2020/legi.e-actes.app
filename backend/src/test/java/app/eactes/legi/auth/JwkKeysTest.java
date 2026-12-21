package app.eactes.legi.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;

/**
 * Le rythme de chargement du JWKS (e-actes.app/DESIGN.md §2.3) : le jeu de clés est gardé dix minutes au plus,
 * un {@code kid} inconnu déclenche une relecture — une par minute seulement, les clés tournant à l'heure et non
 * à la seconde — et une panne de l'émetteur ne fait jamais sauter les clés déjà connues.
 */
class JwkKeysTest {

    private final TestClock clock = new TestClock();
    private final Eactes eactes = new Eactes(clock);
    private FakeJwks jwks;

    @BeforeEach
    void startIssuer() {
        jwks = new FakeJwks().publish(eactes.idpKey().toPublicJWK());
    }

    @AfterEach
    void stopIssuer() {
        jwks.close();
    }

    @Test
    void loadsTheKeySetOnceAndKeepsItTenMinutes() {
        JwkKeys keys = eactes.keys(jwks, clock);
        String kid = eactes.idpKey().getKeyID();

        assertNotNull(keys.get(kid));
        assertNotNull(keys.get(kid));
        assertEquals(1, jwks.hits(), "la deuxième lecture sert le cache");

        clock.advance(Duration.ofMinutes(9));
        assertNotNull(keys.get(kid));
        assertEquals(1, jwks.hits(), "dix minutes pas encore écoulées");

        clock.advance(Duration.ofMinutes(3));
        assertNotNull(keys.get(kid));
        assertEquals(2, jwks.hits(), "le cache a expiré : relecture");
    }

    @Test
    void refetchesOnAnUnknownKidAtMostOncePerMinute() {
        JwkKeys keys = eactes.keys(jwks, clock);

        assertNull(keys.get("kid-pas-encore-publie"), "la première lecture inconnu recharge, puis cherche");
        assertEquals(1, jwks.hits());
        assertNull(keys.get("kid-pas-encore-publie"));
        clock.advance(Duration.ofSeconds(30));
        assertNull(keys.get("kid-pas-encore-publie"));
        assertEquals(1, jwks.hits(), "moins d'une minute : pas de relecture pour un kid inconnu");

        // l'API a redémarré avec une clé neuve, publiée depuis
        var rotated = Eactes.key("kid-rotation", Curve.P_256);
        jwks.publish(rotated.toPublicJWK());
        clock.advance(Duration.ofSeconds(31));
        assertNotNull(keys.get(rotated.getKeyID()), "la clé tournante est retrouvée à la minute suivante");
        assertEquals(2, jwks.hits());
    }

    @Test
    void keepsCachedKeysAndRefusesUnknownOnesWhenTheIssuerIsDown() {
        JwkKeys keys = eactes.keys(jwks, clock);
        String kid = eactes.idpKey().getKeyID();
        assertNotNull(keys.get(kid));

        jwks.status(503);
        clock.advance(Duration.ofMinutes(11));
        assertNotNull(keys.get(kid), "l'ancienne clé reste servie pendant une panne de l'émetteur");
        assertNull(keys.get("kid-inconnu"));
        assertEquals(2, jwks.hits(), "une tentative de relecture, pas davantage");

        clock.advance(Duration.ofMinutes(11));
        assertNotNull(keys.get(kid));
        assertEquals(3, jwks.hits(), "la minute passée, le cache expiré réessaie");
    }

    @Test
    void servesAStaleKeyAtOnceAndRefreshesInTheBackgroundOnlyOnce() {
        List<Runnable> queued = new ArrayList<>();
        JwkKeys keys = eactes.keys(jwks, clock, queued::add);
        String kid = eactes.idpKey().getKeyID();
        assertNotNull(keys.get(kid));   // kid inconnu au départ : relecture sur place
        assertEquals(1, jwks.hits());

        clock.advance(Duration.ofMinutes(11));
        assertNotNull(keys.get(kid), "périmée, la clé connue est servie sans attendre l'émetteur");
        assertNotNull(keys.get(kid));
        assertEquals(1, queued.size(), "une seule relecture en arrière-plan à la fois");
        assertEquals(1, jwks.hits(), "la requête n'a pas attendu la relecture");

        queued.getFirst().run();
        assertEquals(2, jwks.hits());
        assertNotNull(keys.get(kid));
        assertEquals(1, queued.size(), "jeu relu : plus rien à relire avant dix minutes");
    }

    @Test
    void ignoresAnythingThatIsNotAPublicP256Key() throws Exception {
        JwkKeys keys = eactes.keys(jwks, clock);

        // une partie privée publiée par erreur : la clé ne doit pas entrer dans le cache
        jwks.publishRaw("{\"keys\":[" + eactes.idpKey().toJSONString() + "]}");
        clock.advance(Duration.ofMinutes(11));
        assertNull(keys.get(eactes.idpKey().getKeyID()), "une clé privée n'est jamais une clé de vérification");

        var rsa = new RSAKeyGenerator(2048).keyID("rsa-1").generate();
        clock.advance(Duration.ofMinutes(11));
        jwks.publish(rsa.toPublicJWK());
        assertNull(keys.get("rsa-1"), "seules les P-256 (ES256) sont retenues");
    }

    @Test
    void toleratesAJunkOrOversizedKeySet() {
        JwkKeys keys = eactes.keys(jwks, clock);
        String kid = eactes.idpKey().getKeyID();
        assertNotNull(keys.get(kid));

        clock.advance(Duration.ofMinutes(11));
        jwks.publishRaw("ce n'est pas du json");
        assertNotNull(keys.get(kid), "une réponse invalide conserve le dernier jeu");

        clock.advance(Duration.ofMinutes(11));
        jwks.huge();
        assertNotNull(keys.get(kid), "une réponse trop volumineuse non plus n'ouvre ni ne vide le cache");

        clock.advance(Duration.ofMinutes(11));
        jwks.publishRaw("{\"keys\":[]}");
        assertNull(keys.get(kid), "un jeu vide publié est cru : la clé n'est plus là");
    }
}
