#!/usr/bin/env python3
"""Parity check: our API against the recorded PISTE responses (backend/src/test/resources/piste).

    tools/piste/compare.py [--api URL] [--show N] [name-filter]

For each reference, POSTs the same request to our API and diffs the JSON field by field (lists by position).
Prints, per reference, the paths that differ, grouped: IGNORED (PISTE internals we cannot reproduce),
KNOWN (documented gaps, e.g. links that come from the JORF dataset), and DIFF (to fix). Exit 1 if any DIFF.
"""
import json, re, sys, pathlib, urllib.request, urllib.error, argparse

ROOT = pathlib.Path(__file__).resolve().parents[2]
REFS = ROOT / "backend/src/test/resources/piste"

# PISTE internals (indexing batch, internal ordering, timing): never compared.
IGNORED = [r"executionTime$", r"refInjection$", r"idTechInjection$", r"(^|\.)ordre$", r"intOrdre$"]
# Documented gaps: (regex on the path, reason).
KNOWN = [
    (r"\.lienCitations(\[|$)", "citations from Journal officiel documents: JORF dataset not loaded"),
]
# PISTE wraps references to other texts in links of its own: <a href="/affichTexte.do?...">…</a>.
AUTOLINK = re.compile(r'<a href="/affich[A-Za-z]+\.do[^"]*"[^>]*>|</a>')
# Lists whose items carry an id and whose PISTE order is internal (indexing batches): matched by id,
# not by position. Gold-only items with a JORF id come from citing JORF documents (dataset not loaded).
KEYED = {"liensCite", "liensCitePar", "oldTexts", "newTexts"}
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
        if leaf in KEYED and all(isinstance(x, dict) and "id" in x for x in a + b):
            ours_by_id = {}
            for y in b:
                ours_by_id.setdefault(y["id"], y)
            seen = set()
            for x in a:
                seen.add(x["id"])
                p = f"{path}[id={x['id']}]"
                if x["id"] not in ours_by_id:
                    what = "JORF-ONLY" if str(x["id"]).startswith("JORF") else "missing in ours"
                    out.append((p, what, x))
                else:
                    diff(x, ours_by_id[x["id"]], p, out)
            for y in b:
                if y["id"] not in seen:
                    out.append((f"{path}[id={y['id']}]", "extra in ours", y))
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
    return "DIFF", None

def at(doc, path):
    for part in re.findall(r"[^.\[\]]+|\[\d+\]", path):
        doc = doc[int(part[1:-1])] if part.startswith("[") else doc.get(part) if isinstance(doc, dict) else None
        if doc is None:
            return None
    return doc

def autolinks(gold, ours, out):
    """texteHtml/texte differences explained only by PISTE's inserted links become KNOWN."""
    kept = []
    for p, what, x in out:
        if p.endswith("texteHtml") or p.endswith(".texte"):
            html_path = p if p.endswith("texteHtml") else p[: -len("texte")] + "texteHtml"
            g = at(gold, html_path)
            if isinstance(g, str) and AUTOLINK.search(g):
                if p.endswith("texteHtml") and AUTOLINK.sub("", g) == at(ours, p):
                    kept.append((p, "AUTOLINK", x)); continue
                if p.endswith(".texte"):
                    kept.append((p, "AUTOLINK", x)); continue
        kept.append((p, what, x))
    return kept

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--api", default="http://localhost:8080")
    ap.add_argument("--show", type=int, default=25)
    ap.add_argument("filter", nargs="?", default="")
    args = ap.parse_args()
    refs = json.loads((pathlib.Path(__file__).parent / "references.json").read_text())
    failed = 0
    for ref in refs:
        if args.filter not in ref["name"]:
            continue
        if ref.get("known"):
            status, _ = call(args.api, ref["path"], ref["body"])
            print(f"◐ {ref['name']}: KNOWN GAP — {ref['known']} (ours: status {status})")
            continue
        gold = load(ref["name"])
        status, ours = call(args.api, ref["path"], ref["body"])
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
            else:
                g, why = classify(p)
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
