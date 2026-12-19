#!/usr/bin/env python3
"""Records the reference responses of the real Légifrance API (PISTE) for references.json.

    tools/piste/record.py [name-filter]

Credentials: PISTE_CLIENT_ID / PISTE_CLIENT_SECRET from the environment or ~/.config/legi/piste.env (never in
the repository). Writes backend/src/test/resources/piste/<name>.json = {request, status, recorded, response};
the parity tests compare our answers with them. Re-record when DILA data or PISTE changes (the references are
open data, committed).
"""
import json, os, sys, time, datetime, urllib.request, urllib.parse, pathlib

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / "backend/src/test/resources/piste"
API = "https://api.piste.gouv.fr/dila/legifrance/lf-engine-app"
TOKEN_URL = "https://oauth.piste.gouv.fr/api/oauth/token"

def credentials():
    env = dict(os.environ)
    f = pathlib.Path.home() / ".config/legi/piste.env"
    if f.exists():
        for line in f.read_text().splitlines():
            if "=" in line and not line.startswith("#"):
                k, v = line.split("=", 1)
                env.setdefault(k.strip(), v.strip())
    return env["PISTE_CLIENT_ID"], env["PISTE_CLIENT_SECRET"]

def token():
    cid, secret = credentials()
    data = urllib.parse.urlencode({"grant_type": "client_credentials", "client_id": cid,
                                   "client_secret": secret, "scope": "openid"}).encode()
    with urllib.request.urlopen(urllib.request.Request(TOKEN_URL, data=data), timeout=30) as r:
        return json.load(r)["access_token"]

def call(tok, path, body):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode(), method="POST", headers={
        "Authorization": "Bearer " + tok, "Content-Type": "application/json", "Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        raw = e.read().decode(errors="replace")
        try:
            return e.code, json.loads(raw)
        except ValueError:
            return e.code, raw

def main():
    only = sys.argv[1] if len(sys.argv) > 1 else ""
    refs = json.loads((pathlib.Path(__file__).parent / "references.json").read_text())
    OUT.mkdir(parents=True, exist_ok=True)
    tok = token()
    for ref in refs:
        if only not in ref["name"]:
            continue
        status, resp = call(tok, ref["path"], ref["body"])
        doc = {"request": {"path": ref["path"], "body": ref["body"]}, "why": ref.get("why"), "status": status,
               "recorded": datetime.date.today().isoformat(), "response": resp}
        (OUT / (ref["name"] + ".json")).write_text(json.dumps(doc, ensure_ascii=False, indent=1) + "\n")
        size = len(json.dumps(resp))
        print(f"{status} {ref['name']:32} {size:>9} bytes")
        time.sleep(0.3)   # be gentle with PISTE quotas

if __name__ == "__main__":
    main()
