package fr.alex_app.mcp.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.jwk.ECKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/**
 * Ce que vérifie un service sur chaque requête (e-actes.app/DESIGN.md §2), dans l'ordre des sept contrôles :
 *
 * <ol>
 * <li>un jeton présenté comme {@code Authorization: DPoP <jwt>} ; en {@code Bearer} seulement pour un client sans clé
 * ({@code eactes-assistant} : les assistants MCP comme Claude Code ne peuvent pas signer une preuve par requête), jeton sans {@code cnf} — un jeton
 * lié à une clé n'est jamais accepté en Bearer ;</li>
 * <li>l'en-tête JOSE : {@code alg} exactement ES256, {@code typ} exactement {@code at+jwt}, un {@code kid} —
 * contrôlé <em>avant</em> toute lecture de clé, donc {@code none}, {@code HS256} et les clés embarquées
 * ({@code jwk}, {@code jku}, {@code x5u}) sont ignorés, jamais suivis ;</li>
 * <li>la signature, par l'entrée du JWKS portant ce {@code kid} ({@link JwkKeys}) ;</li>
 * <li>les claims : {@code iss}, {@code aud} contenant cette ressource, {@code exp} / {@code nbf} (60 s de
 * décalage d'horloge au plus), {@code client_id} ;</li>
 * <li>la preuve DPoP de la requête ({@link DpopProofs}) et son empreinte de clé, liée au {@code cnf.jkt} du
 * jeton (pas de preuve pour un jeton Bearer) ;</li>
 * <li>l'autorisation : le scope de cette ressource et un rôle admis — sinon {@code 403} ;</li>
 * <li>l'identité pour les journaux et les quotas : {@code sub} (l'utilisateur) et {@code sid} (l'appareil).</li>
 * </ol>
 *
 * Un refus ne dit jamais au client lequel des contrôles a échoué : le motif n'est gardé que dans l'exception,
 * pour le journal. Ni le jeton ni la preuve ne sont journalisés.
 */
final class DpopAuthorizer {

    /** Ce que le service est : son URI de ressource (l'audience), son scope, ses rôles admis. */
    record Config(String issuer, String resource, String clientId, String scope, List<String> roles,
            List<String> bearerClientIds) {

        Config {
            bearerClientIds = bearerClientIds == null ? List.of() : List.copyOf(bearerClientIds);
        }

        Config(String issuer, String resource, String clientId, String scope, List<String> roles) {
            this(issuer, resource, clientId, scope, roles, List.of());
        }
    }

    /** Le jeton présenté et son schéma ({@code DPoP} ou {@code Bearer}). */
    private record Presented(String token, boolean bearer) {
    }

    private static final JOSEObjectType ACCESS_TOKEN = new JOSEObjectType("at+jwt");
    private static final String SCHEME = "DPoP";
    private static final String BEARER = "Bearer";
    /** Décalage d'horloge accepté sur exp / nbf (design §2.4) : 60 s au plus. */
    private static final Duration SKEW = Duration.ofSeconds(60);
    private static final int MAX_TOKEN_LENGTH = 8192;

    private final JwkKeys keys;
    private final DpopProofs proofs;
    private final Config config;
    private final Set<String> allowedRoles;
    private final Clock clock;

    DpopAuthorizer(JwkKeys keys, DpopProofs proofs, Config config, Clock clock) {
        this.keys = keys;
        this.proofs = proofs;
        this.config = config;
        this.allowedRoles = Set.copyOf(config.roles());
        this.clock = clock;
    }

    /** Le scope dont ce service exige la présence. */
    String scope() {
        return config.scope();
    }

    /**
     * @param authorization la valeur de l'en-tête {@code Authorization}
     * @param proofHeaders  les valeurs de l'en-tête {@code DPoP}
     * @param method        la méthode HTTP (majuscules)
     * @param url           l'URL externe de la requête, sans query ni fragment
     */
    AuthPrincipal authenticate(String authorization, List<String> proofHeaders, String method, String url) {
        Presented presented = accessToken(authorization);
        if (presented.bearer() && config.bearerClientIds().isEmpty()) {
            throw AccessDeniedException.invalidToken("Bearer non admis sur ce service");
        }
        String token = presented.token();
        SignedJWT jwt = signed(token);
        JWTClaimsSet claims = claims(jwt);
        if (presented.bearer()) {
            // tri avant toute clé (comme §2.2) : client admis en Bearer et jeton sans cnf, revérifiés signés ensuite
            checkBearerShape(claims);
        }
        checkSignature(jwt);
        checkClaims(claims, presented.bearer());
        if (presented.bearer()) {
            checkBearerShape(claims);
        } else {
            proofs.verify(proofHeaders, method, url, sha256(token), boundKey(claims));
        }
        checkScopeAndRoles(claims);
        return new AuthPrincipal(text(claims, "sub"), text(claims, "sid"));
    }

    /**
     * §2.1 — le schéma {@code DPoP}, ou {@code Bearer} (contrôlé ensuite : client sans clé, jeton sans
     * {@code cnf}).
     */
    private static Presented accessToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            throw AccessDeniedException.invalidToken("en-tête Authorization absent");
        }
        int space = authorization.indexOf(' ');
        String scheme = space < 0 ? authorization.trim() : authorization.substring(0, space);
        boolean bearer = BEARER.equalsIgnoreCase(scheme);
        if (!SCHEME.equalsIgnoreCase(scheme) && !bearer) {
            throw AccessDeniedException.invalidToken("schéma " + scheme);
        }
        String token = space < 0 ? "" : authorization.substring(space + 1).trim();
        if (token.isEmpty() || token.length() > MAX_TOKEN_LENGTH) {
            throw AccessDeniedException.invalidToken("jeton absent ou trop long");
        }
        return new Presented(token, bearer);
    }

    /** §2.2 — l'en-tête JOSE du jeton, avant toute clé. */
    private static SignedJWT signed(String token) {
        SignedJWT jwt;
        try {
            jwt = SignedJWT.parse(token);
        } catch (ParseException e) {
            throw AccessDeniedException.invalidToken("jeton illisible");
        }
        if (!JWSAlgorithm.ES256.equals(jwt.getHeader().getAlgorithm())) {
            throw AccessDeniedException.invalidToken("alg différent de ES256");
        }
        if (!ACCESS_TOKEN.equals(jwt.getHeader().getType())) {
            throw AccessDeniedException.invalidToken("typ différent de at+jwt");
        }
        String kid = jwt.getHeader().getKeyID();
        if (kid == null || kid.isBlank() || kid.length() > 256) {
            throw AccessDeniedException.invalidToken("kid absent");
        }
        return jwt;
    }

    /** §2.3 — la signature par la clé publique que l'émetteur publie sous ce {@code kid}. */
    private void checkSignature(SignedJWT jwt) {
        ECKey key = keys.get(jwt.getHeader().getKeyID());
        if (key == null) {
            throw AccessDeniedException.invalidToken("clé inconnue du JWKS");
        }
        try {
            if (!jwt.verify(new ECDSAVerifier(key))) {
                throw AccessDeniedException.invalidToken("signature du jeton invalide");
            }
        } catch (JOSEException e) {
            throw AccessDeniedException.invalidToken("signature du jeton invalide");
        }
    }

    /** §2.4 — émetteur, audience, fenêtres de validité, client (DPoP : l'app de bureau ; Bearer : la liste admise). */
    private void checkClaims(JWTClaimsSet claims, boolean bearer) {
        Instant now = clock.instant();
        if (!config.issuer().equals(text(claims, "iss"))) {
            throw AccessDeniedException.invalidToken("iss différent de " + config.issuer());
        }
        if (!claims.getAudience().contains(config.resource())) {
            throw AccessDeniedException.invalidToken("aud ne contient pas " + config.resource());
        }
        Date exp = claims.getExpirationTime();
        if (exp == null || !now.isBefore(exp.toInstant().plus(SKEW))) {
            throw AccessDeniedException.invalidToken("jeton expiré");
        }
        Date nbf = claims.getNotBeforeTime();
        if (nbf != null && now.isBefore(nbf.toInstant().minus(SKEW))) {
            throw AccessDeniedException.invalidToken("jeton pas encore valide");
        }
        String clientId = text(claims, "client_id");
        if (bearer ? !config.bearerClientIds().contains(clientId) : !config.clientId().equals(clientId)) {
            throw AccessDeniedException.invalidToken("client_id " + clientId + " non admis"
                    + (bearer ? " en Bearer" : ""));
        }
        if (text(claims, "sub") == null || text(claims, "sid") == null) {
            throw AccessDeniedException.invalidToken("sub et sid requis (journaux, quotas)");
        }
    }

    /** Bearer : un client admis sans clé, et un jeton qui n'est lié à aucune clé (pas de {@code cnf}). */
    private void checkBearerShape(JWTClaimsSet claims) {
        if (!config.bearerClientIds().contains(text(claims, "client_id"))) {
            throw AccessDeniedException.invalidToken("client non admis en Bearer");
        }
        if (claims.getClaim("cnf") != null) {
            throw AccessDeniedException.invalidToken("jeton lié à une clé présenté en Bearer");
        }
    }

    /** §2.5 — la clé {@code cnf.jkt} liée au jeton est celle qui a signé la preuve. */
    private static String boundKey(JWTClaimsSet claims) {
        Object cnf = claims.getClaim("cnf");
        if (!(cnf instanceof Map<?, ?> map) || !(map.get("jkt") instanceof String jkt) || jkt.isBlank()) {
            throw AccessDeniedException.invalidToken("cnf.jkt absent du jeton");
        }
        return jkt;
    }

    /** §2.6 — le scope de cette ressource et un rôle admis. Ici le jeton est valable : c'est un 403. */
    private void checkScopeAndRoles(JWTClaimsSet claims) {
        Object scope = claims.getClaim("scope");
        if (scope != null && !(scope instanceof String)) {
            throw AccessDeniedException.insufficientScope("scope n'est pas une chaîne");
        }
        List<String> granted = List.of(((String) (scope == null ? "" : scope)).split(" "));
        if (!granted.contains(config.scope())) {
            throw AccessDeniedException.insufficientScope("scope " + config.scope() + " absent");
        }
        List<String> roles;
        try {
            roles = claims.getStringListClaim("roles");
        } catch (ParseException e) {
            throw AccessDeniedException.insufficientScope("roles illisibles");
        }
        if (roles == null || roles.stream().noneMatch(allowedRoles::contains)) {
            throw AccessDeniedException.insufficientScope("aucun rôle admis sur ce service");
        }
    }

    private static JWTClaimsSet claims(SignedJWT jwt) {
        try {
            return jwt.getJWTClaimsSet();
        } catch (ParseException e) {
            throw AccessDeniedException.invalidToken("claims du jeton illisibles");
        }
    }

    private static String text(JWTClaimsSet claims, String name) {
        return claims.getClaim(name) instanceof String value && !value.isBlank() ? value : null;
    }

    /** {@code ath} de la preuve : base64url de l'empreinte SHA-256 du jeton présenté (RFC 9449 §4.2). */
    static String sha256(String value) {
        try {
            return Base64URL.encode(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII))).toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("pas de SHA-256 dans cette JVM", e);
        }
    }
}
