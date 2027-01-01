package fr.alex_app.mcp.mcp;

import java.util.List;

import org.springframework.stereotype.Component;

import fr.alex_app.mcp.bodacc.BodaccClient;
import fr.alex_app.mcp.mcp.bodacc.AnnonceTool;
import fr.alex_app.mcp.mcp.bodacc.EntrepriseTool;
import fr.alex_app.mcp.mcp.bodacc.ProceduresTool;
import fr.alex_app.mcp.mcp.bodacc.RechercherTool;
import fr.alex_app.mcp.mcp.bodacc.ReferentielTool;
import fr.alex_app.mcp.mcp.bodacc.RetablissementTool;
import tools.jackson.databind.ObjectMapper;

/**
 * Outils MCP BODACC (Bulletin officiel des annonces civiles et commerciales), servis en direct par l'API
 * ouverte de la DILA ({@link BodaccClient}) : un outil par classe dans {@code fr.alex_app.mcp.mcp.bodacc},
 * assemblés ici dans l'ordre présenté aux assistants. Conception : docs/BODACC-conception.md.
 */
@Component
public class BodaccTools {

    private final List<Tool> tools;

    public BodaccTools(ObjectMapper mapper, BodaccClient client) {
        this.tools = List.of(
                new RechercherTool(mapper, client).tool(),
                new AnnonceTool(mapper, client).tool(),
                new EntrepriseTool(mapper, client).tool(),
                new ProceduresTool(mapper, client).tool(),
                new RetablissementTool(mapper, client).tool(),
                new ReferentielTool(mapper, client).tool());
    }

    public List<Tool> tools() {
        return tools;
    }
}
