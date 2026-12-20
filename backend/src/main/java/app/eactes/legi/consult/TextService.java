package app.eactes.legi.consult;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.stereotype.Service;

import tools.jackson.databind.node.ObjectNode;

/**
 * consult/legiPart, lawDecree, code, code/tableMatieres, legi/tableMatieres, getCodeWithAncienId.
 * PISTE cuts a text's life into versions whose boundaries are the dates at which article versions
 * start (plus the text's own start and abrogation): the answer's id carries the boundary of the
 * version consulted (id_dd-MM-yyyy), dateDebutVersion/dateFinVersion are the interval, and the tree
 * follows the flavor of the endpoint (see {@link TextView}). A null return means "unresolvable
 * request" — the controller answers PISTE's 400.
 */
@Service
public class TextService {

    private final LegiData data;
    private final TextView view;

    TextService(LegiData data, TextView view) {
        this.data = data;
        this.view = view;
    }

    public ObjectNode legiPart(String textId, String date) {
        return consult(textId, date, TextView.Traversal.AT_DATE, TextView.ArticleFlavor.LODA,
                TextView.Header.LODA, null, false);
    }

    /** The live API answers lawDecree and legiPart identically for the same text (same reference). */
    public ObjectNode lawDecree(String textId, String date) {
        return legiPart(textId, date);
    }

    public ObjectNode code(String textId, String date, String sctCid) {
        // PISTE answers 500 without sctCid (2026-12-01, not reproduced): we simply consult no section.
        return consult(textId, date, TextView.Traversal.FULL_TREE, TextView.ArticleFlavor.MIN,
                TextView.Header.STRUCTURE, sctCid, false);
    }

    /** code/tableMatieres and legi/tableMatieres: the PDF metadata of codes only. */
    public ObjectNode tableMatieres(String textId, String date) {
        return consult(textId, date, TextView.Traversal.FULL_TREE, TextView.ArticleFlavor.MIN,
                TextView.Header.STRUCTURE, null, true);
    }

    public ObjectNode codeWithAncienId(String ancienId) {
        if (ancienId == null) {
            return null;
        }
        Optional<Map<String, Object>> row = data.texteByAncienId(ancienId);
        if (row.isEmpty()) {
            return null;
        }
        Map<String, Object> t = row.get();
        LocalDate today = LocalDate.now();
        LocalDate debut = ArticleView.date(t.get("date_debut"));
        boolean abroge = TextView.abroge(t, today);
        TextView.Version v = new TextView.Version(TextView.Header.CHRONICLE, today, null, null,
                abroge ? ArticleView.date(t.get("date_fin")) : debut, abroge);
        return view.text(t, v, TextView.Traversal.VIGUEUR, TextView.ArticleFlavor.CHRONICLE, null, false);
    }

    private ObjectNode consult(String textId, String date, TextView.Traversal traversal,
            TextView.ArticleFlavor flavor, TextView.Header header, String sctCid, boolean pdfIfCode) {
        if (textId == null) {
            return null;
        }
        Optional<Map<String, Object>> row = data.texte(textId);
        if (row.isEmpty()) {
            return null;
        }
        LocalDate at = parse(date);
        if (at == null) {
            return null;
        }
        Map<String, Object> t = row.get();
        LocalDate debut = ArticleView.date(t.get("date_debut"));
        LocalDate fin = ArticleView.date(t.get("date_fin"));
        boolean abroge = TextView.abroge(t, at);
        // The version boundaries: the starts of the text's article versions, its own start, and —
        // once abrogated — its end (measured on the legiPart references and live probes 2026-12-19).
        List<LocalDate> boundaries = new ArrayList<>(data.articleBoundaries((String) t.get("cid")));
        if (debut != null) {
            boundaries.add(debut);
        }
        if (abroge && fin != null) {
            boundaries.add(fin);
        }
        boundaries.removeIf(Objects::isNull);
        Collections.sort(boundaries);
        LocalDate start = null;
        for (LocalDate b : boundaries) {
            if (!b.isAfter(at)) {
                start = b;
            }
        }
        if (start == null) {
            start = boundaries.isEmpty() ? debut : boundaries.getFirst();
        }
        LocalDate end = Piste.END;
        for (LocalDate b : boundaries) {
            if (start != null && b.isAfter(start)) {
                end = b;
                break;
            }
        }
        boolean code = "CODE".equals(t.get("nature"));
        // jurisDate: the abrogation when abrogated; the version start for the code/tableMatieres
        // header style; the text's original start for legiPart.
        LocalDate jurisDate = abroge ? fin : (header == TextView.Header.STRUCTURE ? start : debut);
        TextView.Version v = new TextView.Version(header, at, start, end, jurisDate, abroge);
        return view.text(t, v, traversal, flavor, sctCid, pdfIfCode && code);
    }

    private static LocalDate parse(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(date.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
