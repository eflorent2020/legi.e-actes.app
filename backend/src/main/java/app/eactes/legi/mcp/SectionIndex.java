package app.eactes.legi.mcp;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Ce que le backend n'expose pas encore par un service : le cid du texte courant qui porte une section
 * de code (l'identifiant « LEGISCTA… » que manipule l'assistant). Le serveur MCP le traduit, puis appelle
 * TextService.code(texteCid, date, sctCid) — l'opération du contrat qui sert les sections.
 */
@Component
public class SectionIndex {

    private final JdbcTemplate jdbc;

    SectionIndex(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Le cid (LEGITEXT…) du texte courant contenant cette section, vide si inconnue. */
    public List<String> parentTexteCid(String sectionId) {
        return jdbc.queryForList(
                "SELECT texte_cid FROM section_courante WHERE id = ? LIMIT 1", String.class, sectionId);
    }
}
