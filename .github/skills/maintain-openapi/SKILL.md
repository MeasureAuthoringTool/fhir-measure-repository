---
name: maintain-openapi
description: Keep OpenAPI contracts and API implementations in sync. Use when adding, modifying, or reviewing an HTTP endpoint, request or response schema, authentication requirement, or generated OpenAPI documentation.
---

# Maintain OpenAPI

## Find the source of truth

1. Identify the owning service and affected operations. Check its README, build
   configuration, routes, tests, and CI for an OpenAPI entry document, generator,
   or validation command. Trace shared schemas to other operations that use them.
2. For a design-first API, edit the canonical, version-controlled description and
   its referenced files, then sync the implementation and tests. For a code-first
   API, edit the routes, models, or annotations that drive generation and regenerate
   with the service's documented command. Never hand-edit generated output or
   introduce a second source of truth. If generated output is tracked, include the
   regenerated artifact and check that another generation produces no changes.
3. If there is no contract, prefer design-first for a new API. For an existing
   API, confirm the intended contract scope and source of truth before introducing
   a new description or generator. Don't invent a spec for an internal refactor
   that leaves the HTTP contract unchanged.

## Describe what clients can rely on

- Keep the service's OpenAPI version and use its schema dialect. Don't upgrade
  specification versions as part of an unrelated API change.
- Record the method and path, a clear summary, and a unique `operationId`.
  Preserve existing IDs because generated clients may depend on them.
- Document parameter names and locations, required fields, serialization where
  relevant, and request and response media types and schemas. Match implemented
  status codes, response headers, error bodies, and security requirements, including
  scopes and operation-level overrides where applicable.
- Reuse existing `components` via `$ref` when the contract is shared. Check that
  references resolve and that examples conform to their schemas. Use synthetic
  examples with no credentials or patient information.
- For FHIR operations, verify the FHIR version, profiles, media types, error
  payloads (such as `OperationOutcome` where returned), and supported behavior.
  Keep the relevant `CapabilityStatement` and `OperationDefinition` in sync
  when the change affects them. OpenAPI does not replace those FHIR artifacts.

## Verify before handing off

1. Run the service's existing OpenAPI validation and lint checks, and verify
   referenced documents resolve. If no check exists, use a local, version-compatible
   validator such as `redocly lint path/to/openapi.yaml` if already available.
2. Check contract or integration tests against the documented behavior,
   including representative success and error cases for changed operations.
   A valid document alone doesn't prove the implementation matches it.
3. Compare the updated contract against the latest published contract or the
   target branch's equivalent contract. Prefer the configured compatibility check,
   or use `oasdiff breaking base.yaml revision.yaml` if available and compatible.
   Review changes that may break consumers, such as removed operations, newly
   required request fields, or stricter authentication. Flag breaking changes
   for review and document the migration or deprecation plan; don't hide changes
   by weakening the contract or disabling checks.
4. Report the source and artifacts updated, checks run, compatibility impact,
   and anything you couldn't verify. If there is no previous contract, say so.

## References

- [OpenAPI Initiative best practices](https://learn.openapis.org/best-practices.html)
- [OpenAPI specification versions](https://spec.openapis.org/oas/)
- [Redocly CLI lint](https://redocly.com/docs/cli/commands/lint) and [oasdiff](https://github.com/oasdiff/oasdiff)
- [HL7 FHIR CapabilityStatement (R4)](https://hl7.org/fhir/R4/capabilitystatement.html)
