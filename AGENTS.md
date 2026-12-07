# Agent instructions

Use descriptive lower camelCase names and labeled given/when/then sections in
unit tests. Prefer assertions that read like sentences. Every MVC test needs
a standalone assertion; `MockMvc.andExpect(...)` checks alone do not satisfy
quality gates. See the [unit testing guide](docs/testing.md) for examples.

When changing or reviewing an HTTP API contract, follow the
[OpenAPI maintenance skill](.github/skills/maintain-openapi/SKILL.md).
