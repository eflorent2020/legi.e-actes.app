#!/usr/bin/env python3
"""Parity check: our API against the recorded PISTE responses (backend/src/test/resources/piste).

    tools/piste/compare.py [--api URL] [--prefix P] [--show N] [name-filter]

For each reference, POSTs the same request to our API and diffs the JSON field by field (lists by position).
Prints, per reference, the paths that differ, grouped: IGNORED (PISTE internals we cannot reproduce),
KNOWN (documented gaps, e.g. links that come from the JORF dataset), and DIFF (to fix). Exit 1 if any DIFF.

The references carry PISTE's own unprefixed paths; our API serves them under --prefix (default
/legifrance; pass '' for a deployment older than the prefix).
"""
import json, re, sys, pathlib, urllib.request, urllib.error, argparse

ROOT = pathlib.Path(__file__).resolve().parents[2]
REFS = ROOT / "backend/src/test/resources/piste"

# PISTE internals (indexing batch, internal ordering, timing): never compared.
IGNORED = [r"executionTime$", r"refInjection$", r"idTechInjection$", r"(^|\.)ordre$", r"intOrdre$",
           r"^timestamp$"]
# Documented gaps: (regex on the path, reason).
KNOWN = [
    (r"\.lienCitations(\[|$)", "citations from Journal officiel documents: JORF dataset not loaded"),
    (r"(^|\.)appellations(\[|$)", "PISTE's own appellation database: not in the DILA LEGI dump"),
    (r"(^|\.)fileSize$", "size of the PDF PISTE generates: not derivable from the DILA data"),
    # PISTE groups a few tree articles under a chronicle root that the LEGI dump does not contain
    # (e.g. LEGIARTI000037087828): its own index goes beyond the DILA data.
    (r"articles\[id=[^\]]+\]\.cid$", "PISTE chronicle root outside the LEGI dump"),
    # PISTE's index carries a stale path for this ABA article: it ends on LEGIARTI000006398214,
    # an intermediate version, instead of the node's own id.
    (r"articles\[id=LEGIARTI000020630534\]\.path$", "stale path in PISTE's index (intermediate version id)"),
    # comporteLiens comes from PISTE's own link index: identical DILA LIENS answer true or false
    # depending on links only PISTE knows (proved on loi 78-17 pairs with the same lien profile).
    (r"\.comporteLiens$", "PISTE's internal link index: not derivable from the DILA LIENS"),
    # search facets count our own corpus (LEGI open data only) and our Elasticsearch index, not PISTE's.
    (r"^facets(\[|$)", "search facets: our corpus and index, not PISTE's"),
    # PISTE's search titles carry the date of its own current text version; the DILA LEGI dump ships
    # the original text version (the consolidated versions live in PISTE's index).
    (r"titles\[cid=LEGITEXT[^\]]*\]\.id$", "PISTE's current text version date in the title id"),
]
# PISTE wraps references to other texts in links of its own: <a href="/affichTexte.do?...">…</a>.
AUTOLINK = re.compile(r'<a href="/affich[A-Za-z]+\.do[^"]*"[^>]*>|</a>')
# Lists whose items carry an id and whose PISTE order is internal (indexing batches): matched by id,
# not by position. Gold-only items with a JORF id come from citing JORF documents (dataset not loaded).
KEYED = {"liensCite", "liensCitePar", "oldTexts", "newTexts", "sections", "articles", "extracts", "titles"}

def result_key(x):
    """A /search result is keyed by its text (the last titles entry carries the text cid)."""
    titles = x.get("titles") or []
    return titles[-1].get("cid") if titles else None
JORF_GAP = "citing JORF documents: JORF dataset not loaded"

def load(name):
    return json.loads((REFS / f"{name}.json").read_text())

def call(api, path, body):
    req = urllib.request.Request(api.rstrip("/") + path, data=json.dumps(body).encode(), method="POST",
                                 headers={"Content-Type": "application/json", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        raw = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(raw)
        except ValueError:
            return e.code, raw

def diff(a, b, path, out):
    if isinstance(a, dict) and isinstance(b, dict):
        for k in a.keys() | b.keys():
            p = f"{path}.{k}" if path else k
            if k not in b:
                out.append((p, "missing in ours", a[k]))
            elif k not in a:
                out.append((p, "extra in ours", b[k]))
            else:
                diff(a[k], b[k], p, out)
    elif isinstance(a, list) and isinstance(b, list):
        leaf = path.rsplit(".", 1)[-1]
        if leaf == "results" and all(isinstance(x, dict) and result_key(x) for x in a + b):
            ours_by_key = {}
            for y in b:
                ours_by_key.setdefault(result_key(y), y)
            seen = set()
            for x in a:
                k = result_key(x)
                seen.add(k)
                p = f"{path}[cid={k}]"
                if k not in ours_by_key:
                    out.append((p, "missing in ours", x))
                else:
                    diff(x, ours_by_key[k], p, out)
            for y in b:
                if result_key(y) not in seen:
                    out.append((f"{path}[cid={result_key(y)}]", "extra in ours", y))
            return
        keyfield = "cid" if leaf == "titles" else "id"
        if leaf in KEYED and all(isinstance(x, dict) and keyfield in x for x in a + b):
            ours_by_id = {}
            for y in b:
                ours_by_id.setdefault(y[keyfield], y)
            seen = set()
            for x in a:
                seen.add(x[keyfield])
                p = f"{path}[{keyfield}={x[keyfield]}]"
                if x[keyfield] not in ours_by_id:
                    what = "JORF-ONLY" if str(x.get("id", "")).startswith("JORF") else "missing in ours"
                    out.append((p, what, x))
                else:
                    diff(x, ours_by_id[x[keyfield]], p, out)
            for y in b:
                if y[keyfield] not in seen:
                    out.append((f"{path}[{keyfield}={y[keyfield]}]", "extra in ours", y))
            return
        if len(a) != len(b):
            out.append((path, f"length {len(a)} vs ours {len(b)}", None))
        for i, (x, y) in enumerate(zip(a, b)):
            diff(x, y, f"{path}[{i}]", out)
    elif a != b:
        out.append((path, f"{short(a)} vs ours {short(b)}", None))

def short(v):
    s = json.dumps(v, ensure_ascii=False)
    return s if len(s) < 90 else s[:87] + "..."

def classify(p, gold_value=None):
    if any(re.search(r, p) for r in IGNORED):
        return "IGNORED", None
    for r, why in KNOWN:
        if re.search(r, p):
            return "KNOWN", why
    # PISTE's appellation database parenthesizes some code titles (« Code rural (ancien) »);
    # the DILA titre is « Code rural ancien ».
    if p.endswith(".title") and isinstance(gold_value, str) and re.search(r"\((ancien|nouveau)\)", gold_value):
        return "KNOWN", "PISTE's appellation database (parenthesized code titles)"
    return "DIFF", None

def at(doc, path):
    for part in re.findall(r"[^.\[\]]+|\[[^\]]+\]", path):
        if part.startswith("["):
            key = part[1:-1]
            if key.isdigit():
                doc = doc[int(key)] if isinstance(doc, list) else None
            elif "=" in key and isinstance(doc, list):
                field, _, val = key.partition("=")
                doc = next((x for x in doc if isinstance(x, dict)
                            and (x.get(field) == val or (field == "cid" and result_key(x) == val))), None)
            else:
                doc = None
        else:
            doc = doc.get(part) if isinstance(doc, dict) else None
        if doc is None:
            return None
    return doc

def autolinks(gold, ours, out):
    """String differences explained only by PISTE's inserted links become KNOWN (any field)."""
    kept = []
    for p, what, x in out:
        g = at(gold, p)
        if isinstance(g, str) and AUTOLINK.search(g):
            if p.endswith(".texte"):
                # the plain-text variant of a texteHtml that carries links: accepted as is
                kept.append((p, "AUTOLINK", x)); continue
            if AUTOLINK.sub("", g) == at(ours, p):
                kept.append((p, "AUTOLINK", x)); continue
        elif p.endswith(".texte"):
            # plain-text variant: judged by its texteHtml sibling carrying the links
            h = at(gold, p[: -len("texte")] + "texteHtml")
            if isinstance(h, str) and AUTOLINK.search(h):
                kept.append((p, "AUTOLINK", x)); continue
        kept.append((p, what, x))
    return kept

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--api", default="http://localhost:8080")
    ap.add_argument("--prefix", default="/legifrance")
    ap.add_argument("--show", type=int, default=25)
    ap.add_argument("filter", nargs="?", default="")
    args = ap.parse_args()
    refs = json.loads((pathlib.Path(__file__).parent / "references.json").read_text())
    failed = 0
    for ref in refs:
        if args.filter not in ref["name"]:
            continue
        if ref.get("known"):
            status, _ = call(args.api, args.prefix + ref["path"], ref["body"])
            print(f"◐ {ref['name']}: KNOWN GAP — {ref['known']} (ours: status {status})")
            continue
        gold = load(ref["name"])
        status, ours = call(args.api, args.prefix + ref["path"], ref["body"])
        if status != gold["status"]:
            print(f"✗ {ref['name']}: status {gold['status']} vs ours {status} {short(ours)}")
            failed += 1
            continue
        out = []
        diff(gold["response"], ours, "", out)
        out = autolinks(gold["response"], ours, out)
        groups = {"IGNORED": [], "KNOWN": [], "DIFF": []}
        for p, what, _ in out:
            if what == "AUTOLINK":
                g, why = "KNOWN", "links PISTE inserts in article HTML (affich*.do)"
            elif what == "JORF-ONLY":
                g, why = "KNOWN", JORF_GAP
            elif re.search(r"lstLienModification\[\d+\]\.datePubliTexte$", p) and what.endswith("vs ours null"):
                # the publication date of a modifying text the LEGI dump does not contain
                # (a JORF-side ordonnance, a Conseil constitutionnel décision…)
                g, why = "KNOWN", "publication date of a modifying text outside the LEGI dump"
            else:
                g, why = classify(p, at(gold["response"], p))
            groups[g].append((p, what, why))
        mark = "✓" if not groups["DIFF"] else "✗"
        failed += bool(groups["DIFF"])
        known = {why for _, _, why in groups["KNOWN"]}
        print(f"{mark} {ref['name']}: {len(groups['DIFF'])} diff, {len(groups['KNOWN'])} known"
              + (f" ({'; '.join(sorted(known))})" if known else ""))
        # collapse list indexes so one rule shows once
        seen = {}
        for p, what, _ in groups["DIFF"]:
            key = re.sub(r"\[(\d+|id=[^\]]*)\]", "[]", p)
            seen.setdefault(key, []).append((p, what))
        for key, items in list(seen.items())[: args.show]:
            p, what = items[0]
            print(f"    {p}: {what}" + (f"   (+{len(items) - 1} more like it)" if len(items) > 1 else ""))
    sys.exit(1 if failed else 0)

if __name__ == "__main__":
    main()
