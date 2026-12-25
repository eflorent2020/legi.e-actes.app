#!/usr/bin/env python3
"""Fake e-actes issuer + desktop client for the image smoke test (scripts/ci_smoke.sh).

The MCP server only accepts DPoP-bound ES256 access tokens of api.e-actes.app (e-actes.app/DESIGN.md §2).
This script plays both sides against the built image, with real signatures (cryptography + stdlib only):

  mcp_token.py jwks --port 18095 --state state.json
      Generate an issuer key and a device (DPoP) key, write them to the state file, and serve the issuer's
      public JWKS at /.well-known/jwks.json until killed. Point the API at it with ALEX_MCP_AUTH_JWKS_URL.

  mcp_token.py call --state state.json --issuer http://127.0.0.1:18090 --htu http://127.0.0.1:18090/mcp
      Print two lines: a fresh access token (aud https://mcp.e-actes.app, scope mcp:tools, roles
      USER+CUSTOMER, cnf.jkt bound to the device key) and the DPoP proof for that POST (htm, htu, ath,
      unique jti) — the two headers of an authorized call.

Never used in production: the keys exist only for the duration of a smoke run.
"""
import argparse
import base64
import hashlib
import json
import sys
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec, utils

RESOURCE = "https://mcp.e-actes.app"
SCOPE = "mcp:tools"
CLIENT_ID = "eactes-desktop"


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


def b64url_uint(value: int) -> str:
    return b64url(value.to_bytes(32, "big"))


def public_jwk(key: ec.EllipticCurvePrivateKey, kid: str | None = None) -> dict:
    numbers = key.public_key().public_numbers()
    jwk = {"kty": "EC", "crv": "P-256", "x": b64url_uint(numbers.x), "y": b64url_uint(numbers.y)}
    if kid:
        jwk.update(kid=kid, alg="ES256", use="sig")
    return jwk


def thumbprint(jwk: dict) -> str:
    # RFC 7638: the required members in lexicographic order, no spaces.
    canonical = json.dumps({k: jwk[k] for k in ("crv", "kty", "x", "y")}, separators=(",", ":"))
    return b64url(hashlib.sha256(canonical.encode()).digest())


def sign(key: ec.EllipticCurvePrivateKey, header: dict, claims: dict) -> str:
    signing_input = (b64url(json.dumps(header, separators=(",", ":")).encode()) + "."
                     + b64url(json.dumps(claims, separators=(",", ":")).encode())).encode()
    der = key.sign(signing_input, ec.ECDSA(hashes.SHA256()))
    r, s = utils.decode_dss_signature(der)
    return signing_input.decode() + "." + b64url(r.to_bytes(32, "big") + s.to_bytes(32, "big"))


def pem(key: ec.EllipticCurvePrivateKey) -> str:
    return key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8,
                             serialization.NoEncryption()).decode()


def load_pem(text: str) -> ec.EllipticCurvePrivateKey:
    return serialization.load_pem_private_key(text.encode(), password=None)


def cmd_jwks(args) -> None:
    issuer = ec.generate_private_key(ec.SECP256R1())
    device = ec.generate_private_key(ec.SECP256R1())
    kid = "smoke-" + uuid.uuid4().hex[:12]
    device_jwk = public_jwk(device)
    state = {"kid": kid, "issuer_pem": pem(issuer), "device_pem": pem(device),
             "device_jwk": device_jwk, "jkt": thumbprint(device_jwk)}
    with open(args.state, "w", encoding="utf-8") as f:
        json.dump(state, f)
    jwks = json.dumps({"keys": [public_jwk(issuer, kid)]}).encode()

    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path == "/.well-known/jwks.json":
                self.send_response(200)
                self.send_header("Content-Type", "application/jwk-set+json")
                self.end_headers()
                self.wfile.write(jwks)
            else:
                self.send_error(404)

        def log_message(self, *a):
            pass

    ThreadingHTTPServer((args.host, args.port), Handler).serve_forever()


def cmd_call(args) -> None:
    with open(args.state, encoding="utf-8") as f:
        state = json.load(f)
    issuer, device = load_pem(state["issuer_pem"]), load_pem(state["device_pem"])
    now = int(time.time())
    token = sign(issuer, {"alg": "ES256", "typ": "at+jwt", "kid": state["kid"]}, {
        "iss": args.issuer, "sub": str(uuid.uuid4()), "aud": args.resource,
        "iat": now, "nbf": now, "exp": now + 300, "jti": str(uuid.uuid4()),
        "client_id": CLIENT_ID, "scope": args.scope, "roles": args.roles.split(","),
        "sid": str(uuid.uuid4()), "cnf": {"jkt": state["jkt"]},
    })
    proof = sign(device, {"alg": "ES256", "typ": "dpop+jwt", "jwk": state["device_jwk"]}, {
        "jti": str(uuid.uuid4()), "htm": "POST", "htu": args.htu, "iat": now,
        "ath": b64url(hashlib.sha256(token.encode()).digest()),
    })
    print(token)
    print(proof)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    jwks = sub.add_parser("jwks", help="serve the fake issuer's JWKS")
    jwks.add_argument("--port", type=int, required=True)
    jwks.add_argument("--host", default="0.0.0.0")
    jwks.add_argument("--state", required=True)
    call = sub.add_parser("call", help="print an access token and its DPoP proof")
    call.add_argument("--state", required=True)
    call.add_argument("--issuer", required=True)
    call.add_argument("--htu", required=True)
    call.add_argument("--resource", default=RESOURCE)
    call.add_argument("--scope", default=SCOPE)
    call.add_argument("--roles", default="USER,CUSTOMER")
    args = parser.parse_args()
    try:
        (cmd_jwks if args.command == "jwks" else cmd_call)(args)
    except KeyboardInterrupt:
        sys.exit(0)


if __name__ == "__main__":
    main()
