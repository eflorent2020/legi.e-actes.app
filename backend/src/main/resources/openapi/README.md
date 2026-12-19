# Légifrance contract

`legifrance-v2.json`: the Légifrance API swagger published on PISTE, **version 2.4.2** (68 operations),
production variant (`host: api.piste.gouv.fr`, base path `/dila/legifrance/lf-engine-app`, production OAuth).
It is the only contract of this project: `pom.xml` generates the controller interfaces and models from it, and
`SpecController` serves it (host, base path and OAuth rewritten for this deployment) to Swagger UI.

Why this version (checked 2026-12-19):
- It is the latest one published: every copy in circulation since 2025 is 2.4.2, the most recent committed on
  2026-12-17. PISTE blocks its own `/v2/api-docs` (403) and the portal was down (503) on that day.
- The live API implements it: `consult/getArticle` returns fields that only 2.4.2 declares
  (`comporteLiensSP`, `infosComplementaires`…). `misc/commitId` reports engine build 3.2.3.

Where the live API differs from this swagger, we answer like the live API (e.g. dates as epoch milliseconds,
`isMultipleVersions` instead of `multipleVersions`): see the parity tool `tools/piste/` and its reference
responses in `backend/src/test/resources/piste/`.

To update: download the swagger from the Légifrance API page of piste.gouv.fr (production variant), replace
this file, run `./mvnw verify` (the build fails if an implemented operation changed signature), then re-record
the references (`tools/piste/record.py`) and run the parity check (`tools/piste/compare.py`).
