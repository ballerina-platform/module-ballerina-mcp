# openapi vs jsonschema tool schemas

Compares the `mcp.v2` tool schemas generated at compile time by the openapi `TypeMapper` (current) with those
generated at run time by [`ballerina/jsonschema`](https://github.com/MohamedSabthar/module-ballerina-jsonschema).

## How the branch uses jsonschema

A type descriptor can't be an expression, so for each tool the compiler plugin appends module-level types:

```ballerina
type __McpToolArgs_main_bal_120_4 record {| string? query; int 'limit?; |};
type __McpToolOutput_main_bal_120_4 (models:Customer);
```

and writes `schema: mcp:__toolInputSchema(__McpToolArgs_…, {descriptions}, {headers})` and
`outputSchema: mcp:__toolOutputSchema(__McpToolOutput_…)` into `@mcp:Tool`. The schemas are generated (with
`inlineRefs = true`) when the module initialises. Parameter doc comments are still read by the mcp plugin.
`MCP_SCHEMA_GENERATOR=openapi` at compile time switches back to the openapi generator. Form schemas
(`mcp:elicitForm`) still use openapi.

## Method

- `corpus/` is a service with 23 argument tools and 8 output tools covering primitives, int subtypes, nilable and
  defaultable arguments, arrays, tuples, maps, record field kinds, open records, enums and literals, unions,
  recursive types, `json`/`anydata`, tables, `ballerina/constraint` annotations, escaped identifiers and types from
  another module.
- Modes: `openapi`; `jsonschema`; `jsonschema-docs` (each source file also has `import ballerina/jsonschema as _;`
  so that the jsonschema plugin turns type doc comments into descriptions).
- `payloads.py` holds valid and invalid arguments. Ground truth is whether the server binds them (`tools/call`
  succeeds). Each payload is also validated against the advertised `inputSchema` (Draft 2020-12). A schema is
  *too loose* if it accepts arguments the server rejects and *too strict* if it rejects arguments the server
  accepts.

## Run

Needs the branch built (`./gradlew build -x test -x check`), `ballerina/jsonschema` pushed to the local repository,
JDK 25 and `pip install jsonschema`.

```bash
./build.sh results 5
python bench.py "$PWD/results" openapi jsonschema jsonschema-docs
python perf.py "$PWD/results" 15 openapi jsonschema jsonschema-docs
```

## Results (2026-11-25, Apple Silicon, JDK 25, Ballerina 2201.14.0)

| | openapi | jsonschema | jsonschema + docs import |
|---|---|---|---|
| Tools that compile | 29/31 (singleton `"v1"` argument and recursive `TreeNode` fail) | 31/31 | 31/31 |
| Probes where schema agrees with the server | 57/85 | 81/91 | 81/91 |
| Schema accepts what the server rejects | 16 | 1 (duplicate table key) | 1 |
| Schema rejects what the server accepts | 12 | 9 | 9 |
| Description keywords | 38 | 17 (parameter docs only) | type and field docs, plus `default` |
| Clean `bal build`, median of 5 | 6.98 s | 6.78 s | 6.66 s |
| Cold start to first `tools/list`, median of 15 | 795 ms | 809 ms | 808 ms |
| `tools/list` latency | 3.9 ms | 3.7 ms | 3.5 ms |

openapi rejects valid arguments because `T?` loses `null` (`nullable` isn't a JSON Schema keyword), `json` becomes
`{"type": "object"}`, `float|decimal` becomes a `oneOf` of two identical number schemas (nothing validates), and
tuples become arrays of `oneOf`. It accepts invalid ones because int subtype ranges, `string:Char`, fixed array
lengths, tuple positions, map value types and rest field types are dropped. Its output schemas drop singleton
fields (the `kind` discriminator of `Circle|Square`), and enum and recursive return types get no output schema.

jsonschema's 9 "too strict" cases are the server being lenient, not schema bugs: unknown arguments are ignored
(the schema says `additionalProperties: false`), a missing nilable argument binds to `()`, `int` accepts `1.5`,
`int[3]` accepts two members, `0.5|1.5` accepts `1`, and `@constraint` annotations aren't validated on tool calls.

### Re-run (2026-12-14)

Rebased onto mcp 1.5.0 (`acc06db`) with jsonschema `7edd863` (CI and test fixes only). Every schema and probe
outcome was identical to the first run. Timings (median): clean build 7.26 s / 7.64 s / 6.80 s, cold start
768 ms / 788 ms / 802 ms, `tools/list` 3.6 ms / 3.5 ms / 3.5 ms for openapi / jsonschema / jsonschema + docs.

jsonschema's doc-comment plugin only rewrites documents that import `ballerina/jsonschema`, not whole modules as its
README says, so every file with documented types needs the import.

## Other SDKs (read from source, 2026-12-14)

| | Python v2 | TS v2 | TS v1.x | Go | Java / Spring AI | C# | Rust |
|---|---|---|---|---|---|---|---|
| Generator | pydantic | zod 4 / Standard Schema | zod-to-json-schema | jsonschema-go | victools | STJ JsonSchemaExporter | schemars |
| When | runtime | runtime | runtime | runtime | runtime | runtime | runtime |
| Nullable | `anyOf` + null | `anyOf` + null | mixed | `type` array | not required | `type` array | no `nullable` (removed as OpenAPI-only) |
| Named types | `$defs` for every model | inlined; `$defs` for cycles | path refs | inlined; cycles error | `$defs` hoisted to root | path refs | `$defs` |
| Draft | 2020-12 | 2020-12 (`$schema` sent) | draft-07 (open bugs) | 2020-12 | 2020-12 | 2020-12 | 2020-12 |
| Server validates input | yes → isError | yes → isError | yes → isError | yes → isError | yes → isError | binding only | — |
| Client validates structuredContent | yes (jsonschema) | yes (Ajv2020) | yes (Ajv draft-07) | no | opt-in | no | — |

Every SDK generates at runtime and none emits `nullable` or OpenAPI `format`s. Most `$ref`-related bugs across the
SDKs come from refs that aren't `#/$defs/...` at the root, or from LLMs stringifying object arguments behind a `$ref`.
The 2026-07-28 spec defaults both schemas to 2020-12, says servers MUST validate tool inputs and MUST return
structured results that conform to `outputSchema`, and clients SHOULD validate them.
