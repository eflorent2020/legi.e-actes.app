package fr.alex_app.mcp.consult;

import java.sql.Array;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Read access to the LEGI tables (current copies only, see V2__courant_flag.sql). */
@Repository
class LegiData {

    private final JdbcTemplate jdbc;

    LegiData(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Map<String, Object>> article(String id) {
        return first(jdbc.queryForList("SELECT * FROM article WHERE id = ? AND courant", id));
    }

    /** The article numbered num in the text (id or cid), preferring the version in force, then the latest. */
    Optional<Map<String, Object>> articleByNum(String texteCid, String num) {
        return first(jdbc.queryForList("""
                SELECT * FROM article WHERE texte_cid = ? AND num = ? AND courant
                ORDER BY (etat = 'VIGUEUR') DESC, date_debut DESC NULLS LAST LIMIT 1""", texteCid, num));
    }

    List<Map<String, Object>> articles(Collection<String> ids) {
        return jdbc.queryForList("SELECT * FROM article WHERE id = ANY (?) AND courant", array(ids));
    }

    /** Chronical id of a text from one of its ids (LEGITEXT… version id, or already a cid). */
    Optional<String> texteCid(String textId) {
        return first(jdbc.queryForList(
                "SELECT cid FROM texte_version WHERE (id = ? OR cid = ?) AND courant LIMIT 1", String.class, textId, textId));
    }

    /** The text version row behind one of its ids (exact id first, then chronicle). */
    Optional<Map<String, Object>> texte(String textId) {
        return first(jdbc.queryForList("""
                SELECT * FROM texte_version WHERE (id = ? OR cid = ?) AND courant
                ORDER BY (id = ?) DESC, date_debut DESC NULLS LAST LIMIT 1""", textId, textId, textId));
    }

    /** The code DILA indexes under ancienId (CODE/ANCIEN_ID). */
    Optional<Map<String, Object>> texteByAncienId(String ancienId) {
        return first(jdbc.queryForList("""
                SELECT * FROM texte_version WHERE ancien_id = ? AND courant
                ORDER BY date_debut DESC NULLS LAST LIMIT 1""", ancienId));
    }

    /** The distinct dates at which versions of the text's articles start: PISTE's version boundaries. */
    List<LocalDate> articleBoundaries(String texteCid) {
        return jdbc.queryForList("""
                SELECT DISTINCT date_debut FROM article
                WHERE texte_cid = ? AND courant AND date_debut IS NOT NULL ORDER BY 1""",
                java.sql.Date.class, texteCid)
                .stream().map(java.sql.Date::toLocalDate).toList();
    }

    /** TEXTELR of a text: the copy listing the most versions (a code has one per renaming). */
    Optional<Map<String, Object>> texteStruct(String cid) {
        return first(jdbc.queryForList("""
                SELECT * FROM texte_struct WHERE cid = ? AND courant
                ORDER BY jsonb_array_length(versions) DESC, id DESC LIMIT 1""", cid));
    }

    Map<String, Map<String, Object>> texteVersions(Collection<String> ids) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT * FROM texte_version WHERE id = ANY (?) AND courant", array(ids))) {
            out.put((String) r.get("id"), r);
        }
        return out;
    }

    /** One TEXTE_VERSION per chronical id (their chronicle metadata is shared). */
    Map<String, Map<String, Object>> texteByCid(Collection<String> cids) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT DISTINCT ON (cid) * FROM texte_version WHERE cid = ANY (?) AND courant
                ORDER BY cid, date_debut DESC NULLS LAST""", array(cids))) {
            out.put((String) r.get("cid"), r);
        }
        return out;
    }

    /** How sections are linked from their parent: cid and state, by section id. */
    Map<String, Map<String, Object>> sectionLinks(Collection<String> ids) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT DISTINCT ON (id) id, cid, etat, debut, fin FROM structure_item
                WHERE id = ANY (?) AND kind = 'S'
                ORDER BY id, (etat = 'VIGUEUR') DESC""", array(ids))) {
            out.put((String) r.get("id"), r);
        }
        return out;
    }

    /** The TA version ids of a section chronicle (carried by the structure links), oldest start first. */
    List<String> sectionVersionIds(String cid) {
        return jdbc.queryForList("""
                SELECT id FROM structure_item WHERE cid = ? AND kind = 'S'
                GROUP BY id ORDER BY MIN(debut) NULLS LAST""", String.class, cid);
    }

    /** The TA documents of section versions, by id. */
    Map<String, Map<String, Object>> sectionTas(Collection<String> ids) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT * FROM section_ta WHERE id = ANY (?) AND courant", array(ids))) {
            out.putIfAbsent((String) r.get("id"), r);
        }
        return out;
    }

    /** The children of a section (or text version), in document order; duplicate copies deduplicated. */
    List<Map<String, Object>> structureChildren(String parentId) {
        return jdbc.queryForList("""
                SELECT DISTINCT ON (position) * FROM structure_item WHERE parent_id = ?
                ORDER BY position, (etat = 'VIGUEUR') DESC""", parentId);
    }

    /** The children of several parents (one query per tree level), grouped by parent, in document order. */
    Map<String, List<Map<String, Object>>> structureChildrenOf(Collection<String> parentIds) {
        Map<String, List<Map<String, Object>>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList("""
                SELECT DISTINCT ON (parent_id, position) * FROM structure_item
                WHERE parent_id = ANY (?) ORDER BY parent_id, position, (etat = 'VIGUEUR') DESC""",
                array(parentIds))) {
            out.computeIfAbsent((String) r.get("parent_id"), k -> new ArrayList<>()).add(r);
        }
        return out;
    }

    /** Articles by id (one row per id; duplicate copies share the archive path). */
    Map<String, Map<String, Object>> articlesById(Collection<String> ids) {
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : articles(ids)) {
            out.putIfAbsent((String) r.get("id"), r);
        }
        return out;
    }

    /** The chronicle id of articles (their first version), without pulling the documents —
     * the minimal tree nodes only need the cid. */
    Map<String, String> articleChronicles(Collection<String> ids) {
        Map<String, String> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT id, versions->0->>'id' AS cid FROM article WHERE id = ANY (?) AND courant",
                array(ids))) {
            if (r.get("cid") != null) {
                out.putIfAbsent((String) r.get("id"), (String) r.get("cid"));
            }
        }
        return out;
    }

    /** LIENS of a document copy, in document order. */
    List<Map<String, Object>> liens(String sourceId, String fond, String dir) {
        return jdbc.queryForList("""
                SELECT * FROM lien WHERE source_id = ? AND source_fond = ? AND source_dir = ? ORDER BY position""",
                sourceId, fond, dir);
    }

    /** LIENS of several documents (batch for the trees), by source id, in document order. */
    Map<String, List<Map<String, Object>>> liensBySource(Collection<String> sourceIds) {
        Map<String, List<Map<String, Object>>> out = new HashMap<>();
        for (Map<String, Object> r : jdbc.queryForList(
                "SELECT * FROM lien WHERE source_id = ANY (?) ORDER BY source_id, position", array(sourceIds))) {
            out.computeIfAbsent((String) r.get("source_id"), k -> new ArrayList<>()).add(r);
        }
        return out;
    }

    private Array array(Collection<String> values) {
        return jdbc.execute((java.sql.Connection c) -> c.createArrayOf("text", values.toArray()));
    }

    private static <T> Optional<T> first(List<T> rows) {
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }
}
