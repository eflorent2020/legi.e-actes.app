package fr.alex_app.mcp.mcp;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import fr.alex_app.mcp.auth.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Serveur MCP public « droit français » intégré à l'API (Model Context Protocol,
 * https://modelcontextprotocol.io) : https://api.mcp.alex-app.fr/mcp et, via l'edge Caddy qui route
 * /mcp* sur le même service, https://mcp.alex-app.fr/mcp. JSON-RPC 2.0 sur HTTP — transport « Streamable
 * HTTP » réduit aux réponses JSON : méthodes initialize, ping, tools/list, tools/call (lots acceptés),
 * sans session ni flux SSE.
 *
 * Accès autorisé, non anonyme : chaque POST présente un jeton d'accès Alex et sa preuve DPoP, vérifiés par
 * {@link fr.alex_app.mcp.auth.McpAuthFilter} (resource {@code https://mcp.alex-app.fr}, scope
 * {@code mcp:tools}, rôles {@code CUSTOMER} ou {@code FREEBIE}) — alex-app.fr DESIGN.md §2. Le GET reste
 * public : c'est la carte de visite.
 *
 * Les outils ({@link LegifranceTools}, {@link JudilibreTools}, {@link BodaccTools}) interrogent les mêmes services que l'API :
 * Légifrance depuis les données ouvertes DILA, Judilibre via le proxy PISTE (quota limité — d'où le cache
 * de {@link JudilibreUpstream} et les consignes aux assistants dans les instructions). Port du serveur
 * MCP du plugin Obsidian Alex (src/mcp/). Le journal ne garde que l'adresse IP, l'identité du compte
 * appelant ({@code sub}, {@code sid}), le nom de l'outil, la durée et l'erreur — jamais la requête, jamais
 * le jeton ni la preuve.
 */
@RestController
public class McpServer {

    /** Nom du serveur (serverInfo de initialize ; préfixe des outils côté assistant : mcp__mcp-alex-app__…). */
    static final String SERVER_NAME = "mcp-alex-app";

    /** Versions du protocole acceptées, par préférence (celle demandée est rendue si connue). */
    static final List<String> SUPPORTED_VERSIONS = List.of("2025-06-18", "2025-03-26", "2024-11-05");

    private static final int MAX_BODY = 1024 * 1024;

    private static final Logger log = LoggerFactory.getLogger(McpServer.class);

    private static final String INSTRUCTIONS = "Accès aux bases juridiques officielles françaises, servies par "
            + "mcp.alex-app.fr : Légifrance (codes, lois et décrets, des données ouvertes DILA), Judilibre "
            + "(décisions de la Cour de cassation, des cours d'appel, des tribunaux judiciaires et de "
            + "commerce) et le BODACC (annonces civiles et commerciales). Utiliser ces outils pour VÉRIFIER tout article ou toute décision cité : ne jamais "
            + "inventer de droit. Citer l'identifiant (LEGIARTI…, numéro de pourvoi, ECLI) des sources "
            + "utilisées ; quand l'outil fournit une URL (« url : … »), citer la source sous forme de lien "
            + "markdown « [libellé](url) » plutôt qu'en texte brut. Certaines opérations Légifrance ne sont "
            + "pas encore servies ici (les décisions "
            + "publiques, le JORF, les conventions collectives ; la recherche ne couvre que les fonds ALL, "
            + "CODE_ETAT, CODE_DATE, LODA_ETAT, LODA_DATE) : l'appel répond 501, ne pas "
            + "réessayer — les codes et lois se consultent par identifiant (legifrance_consulter) et la "
            + "jurisprudence se cherche avec judilibre_rechercher. N'envoyer aucun nom de personne aux outils "
            + "Légifrance et Judilibre : seulement des notions juridiques, textes ou références. Le BODACC "
            + "(outils bodacc_*, API ouverte de la DILA) publie des annonces légales nominatives (procédures "
            + "collectives, rétablissement personnel…) : citer l'identifiant et l'URL bodacc.fr de chaque annonce "
            + "utilisée, rappeler sa date de parution et ne pas en déduire la situation actuelle d'une personne.";

    private final ObjectMapper mapper;
    private final List<Tool> tools;
    private final String version;

    McpServer(ObjectMapper mapper, LegifranceTools legifrance, JudilibreTools judilibre, BodaccTools bodacc,
            @Value("${alex.alex_mcp.version:dev}") String version) {
        this.mapper = mapper;
        this.version = version;
        this.tools = Stream.of(legifrance.tools(), judilibre.tools(), bodacc.tools()).flatMap(List::stream).toList();
    }

    /** Un message JSON-RPC, ou un lot : réponses aux messages portant un id, 202 si tout est notification. */
    @PostMapping(path = "/mcp", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<byte[]> post(@RequestBody byte[] raw, HttpServletRequest request) {
        String client = identity(request);
        if (raw.length > MAX_BODY) {
            return json(413, error(null, -32600, "Requête trop volumineuse"));
        }
        JsonNode msg;
        try {
            msg = mapper.readTree(new String(raw, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            return json(400, error(null, -32700, "JSON invalide"));
        }
        if (msg.isArray()) {
            List<JsonNode> out = new ArrayList<>();
            for (JsonNode m : msg) {
                addAnswer(out, m, client);
            }
            return out.isEmpty() ? accepted() : json(200, toArray(out));
        }
        List<JsonNode> out = new ArrayList<>();
        addAnswer(out, msg, client);
        return out.isEmpty() ? accepted() : json(200, out.get(0));
    }

    /** Le serveur ne parle que le protocole MCP : un navigateur qui ouvre /mcp reçoit la carte de visite. */
    @GetMapping(path = "/mcp", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<ObjectNode> card() {
        ObjectNode card = mapper.createObjectNode();
        card.put("error", "Méthode non autorisée : POST seulement (JSON-RPC 2.0 : initialize, ping, "
                + "tools/list, tools/call).");
        card.put("service", SERVER_NAME);
        card.put("version", version);
        card.put("protocol", "MCP (Model Context Protocol) — JSON-RPC 2.0 sur HTTP, réponses JSON "
                + "(pas de session ni de flux SSE)");
        card.put("endpoint", "POST /mcp");
        card.put("auth", "jeton d'accès Alex + preuve DPoP : en-têtes « Authorization: DPoP <jeton> » et "
                + "« DPoP <preuve> ». Délivré par https://api.alex-app.fr pour le compte Alex "
                + "(scope mcp:tools, rôles CUSTOMER ou FREEBIE) ; GET /mcp et la documentation restent publics.");
        card.set("tools", toolsArray(true));
        card.put("docs", "https://github.com/eflorent2020/legi.e-actes.app/blob/main/docs/MCP.md");
        return ResponseEntity.status(405).header("Allow", "POST").body(card);
    }

    private void addAnswer(List<JsonNode> out, JsonNode msg, String client) {
        JsonNode answer = handle(msg, client);
        if (answer != null) {
            out.add(answer);
        }
    }

    /**
     * Réponse à un message JSON-RPC : null pour une notification (sans id) ou une entrée invalide sans id.
     * (méthode package : testée sans serveur HTTP)
     */
    JsonNode handle(JsonNode msg, String client) {
        if (msg == null || !msg.isObject()) {
            return error(null, -32600, "Requête invalide");
        }
        JsonNode id = msg.get("id");
        if (id == null || id.isNull()) {
            return null; // notifications/initialized, notifications/cancelled…
        }
        String method = msg.path("method").asString("");
        if (method.isEmpty()) {
            return error(id, -32600, "Requête invalide : méthode absente");
        }
        JsonNode params = msg.path("params");
        return switch (method) {
            case "initialize" -> ok(id, initialize(params));
            case "ping" -> ok(id, mapper.createObjectNode());
            case "tools/list" -> ok(id, toolsList());
            case "tools/call" -> callTool(id, params, client);
            default -> error(id, -32601, "Méthode non prise en charge : " + method);
        };
    }

    private ObjectNode initialize(JsonNode params) {
        String asked = params.path("protocolVersion").asString("");
        ObjectNode result = mapper.createObjectNode();
        result.put("protocolVersion", SUPPORTED_VERSIONS.contains(asked) ? asked : SUPPORTED_VERSIONS.get(0));
        result.putObject("capabilities").putObject("tools").put("listChanged", false);
        result.putObject("serverInfo").put("name", SERVER_NAME).put("version", version);
        result.put("instructions", INSTRUCTIONS);
        return result;
    }

    private ObjectNode toolsList() {
        ObjectNode result = mapper.createObjectNode();
        result.set("tools", toolsArray(false));
        return result;
    }

    private ArrayNode toolsArray(boolean namesOnly) {
        ArrayNode array = mapper.createArrayNode();
        for (Tool tool : tools) {
            if (namesOnly) {
                array.add(tool.name());
            } else {
                array.add(tool.describe(mapper));
            }
        }
        return array;
    }

    /** Exécution d'un outil : une erreur de l'outil (ou un argument invalide) devient un résultat isError. */
    private JsonNode callTool(JsonNode id, JsonNode params, String client) {
        String name = params.path("name").asString("");
        Tool tool = tools.stream().filter(t -> t.name().equals(name)).findFirst().orElse(null);
        if (tool == null) {
            return error(id, -32602, "Outil inconnu : " + name);
        }
        long t0 = System.currentTimeMillis();
        try {
            String text = tool.run(params.path("arguments"));
            log.info("mcp: {} {} ({} ms)", client, name, System.currentTimeMillis() - t0);
            return ok(id, content(text, false));
        } catch (ToolError | IllegalArgumentException e) {
            // erreur attendue (outil, argument invalide) : message lisible, sans stack trace
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.info("mcp: {} {} ({} ms) : {}", client, name, System.currentTimeMillis() - t0, message);
            return ok(id, content(message, true));
        } catch (Exception e) {
            // erreur inattendue : stack trace journalisée pour le diagnostic (jamais rendue au client)
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("mcp: {} {} ({} ms) : {}", client, name, System.currentTimeMillis() - t0, message, e);
            return ok(id, content(message, true));
        }
    }

    private ObjectNode content(String text, boolean isError) {
        ObjectNode result = mapper.createObjectNode();
        result.putArray("content").addObject().put("type", "text").put("text", text);
        if (isError) {
            result.put("isError", true);
        }
        return result;
    }

    private ObjectNode ok(JsonNode id, JsonNode result) {
        ObjectNode n = mapper.createObjectNode();
        n.put("jsonrpc", "2.0");
        n.set("id", id);
        n.set("result", result);
        return n;
    }

    private ObjectNode error(JsonNode id, int code, String message) {
        ObjectNode n = mapper.createObjectNode();
        n.put("jsonrpc", "2.0");
        n.set("id", id == null ? mapper.nullNode() : id);
        n.putObject("error").put("code", code).put("message", message);
        return n;
    }

    private ArrayNode toArray(List<JsonNode> answers) {
        ArrayNode array = mapper.createArrayNode();
        answers.forEach(array::add);
        return array;
    }

    private ResponseEntity<byte[]> json(int status, JsonNode body) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON)
                .body(mapper.writeValueAsBytes(body));
    }

    private static ResponseEntity<byte[]> accepted() {
        return ResponseEntity.accepted().build();
    }

    /** Adresse du client pour le journal : X-Forwarded-For (ajouté par l'edge) sinon le socket. */
    private static String clientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            String[] parts = xff.split(",");
            return parts[parts.length - 1].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * Qui a appelé, pour le journal et les quotas (design §2.7) : l'adresse du client, puis le compte et
     * l'appareil du jeton accepté — jamais le jeton ni la preuve.
     */
    private static String identity(HttpServletRequest request) {
        AuthPrincipal principal = AuthPrincipal.from(request);
        return principal == null ? clientIp(request)
                : clientIp(request) + " " + principal.subject() + "/" + principal.device();
    }
}
