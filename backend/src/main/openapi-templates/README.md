Overrides of openapi-generator's `JavaSpring` templates (pom.xml `templateDirectory`).

- `methodBody.mustache`: the default method of every generated operation throws `NotImplementedException`
  (JSON 501, see `ApiExceptionHandler`) instead of the generator's example-response code, which does not
  compile with this spec (its body parameters are named `request`, like the generator's lambda variable).
