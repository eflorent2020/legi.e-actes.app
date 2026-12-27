## Using cccc locally

`cccc` is installed locally in this project: `bin/cccc` (prebuilt binary from
[GitHub Releases](https://github.com/moznion/cccc/releases), v1.10.2, `x86_64-unknown-linux-musl`;
`bin/` is git-ignored — reinstall the same way on another machine).

```bash
./bin/cccc src/dates.ts --format table     # per-function cognitive + cyclomatic, human-readable
./bin/cccc src/ --format table             # whole source tree
./bin/cccc src/dates.ts                    # JSON (default), for scripting
```

In the table output, the `Cognitive` column is the value this rule refers to, e.g.:

```
src/dates.ts
  Cognitive  Cyclomatic  Function
          8           9    computeDeadline [function] (L138)   → > 5 : tests required
          4           5    normalizeDate [function] (L22)       → ≤ 5 : tests only if it contains a regex
```

## Git flow (CONTRIBUTING.md)

- Travail : `feat/*` (ou `fix/`, `chore/`, `perf/`, `docs/`) part de `develop`, PR vers **`develop`**
  (`gh pr create --base develop`) — **jamais `main`**.
- `main` n'accepte que `release/*` ou `hotfix/*`.
- `ci.yaml` (« Git flow branch rules ») rejette sinon ; merge commit uniquement, tous les checks verts.

## Release (CONTRIBUTING.md)

- `gh workflow run release-start.yaml -f type=release -f bump=minor` (ou `patch`/`major`/`beta`/`current`) :
  branche `release/X.Y.Z` depuis `develop`, version partout (`scripts/version.py`), CI, PR vers `main`.
- Merger cette PR (merge commit) publie : tag `vX.Y.Z`, release GitHub, images `:X.Y.Z`, puis back-merge
  `main` → `develop` à merger. Hotfix : `type=hotfix` (depuis `main`, `bump=patch`).
