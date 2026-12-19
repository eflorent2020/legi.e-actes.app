# Légifrance contract

`legifrance-v2.json`: the Légifrance API swagger as published on the PISTE portal (download "Légifrance.json"),
**version 2.4.2** (68 operations). It is the single source of the API: `pom.xml` generates the controller
interfaces and models from it, and `SpecController` serves it (host, base path and OAuth rewritten for this
deployment) to Swagger UI.

Provenance and checks (2026-12-19):
- The file is byte-for-byte the copy that several projects carry as their PISTE download (latest one committed
  2026-12-17); the other 2.4.2 copy in circulation differs only by host (`api.` instead of `sandbox-api.`) and
  OAuth URLs. No newer version is published; PISTE blocks its own `/v2/api-docs` (403).
- The live API answers fields that exist only in 2.4.2 (e.g. `comporteLiensSP`, `infosComplementaires` in
  `consult/getArticle`), so it implements this version. `misc/commitId` reports engine build 3.2.3.
- It replaces the 1.6.2.5 copy of `betagouv/api_gouv_swaggers` (sandbox, 61 operations, 2024).

To update: download the swagger from the Légifrance API page of piste.gouv.fr, replace this file, run
`./mvnw verify`; the build fails if an implemented operation changed signature.
