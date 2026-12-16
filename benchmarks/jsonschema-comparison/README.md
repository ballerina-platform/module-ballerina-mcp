# openapi vs jsonschema tool schemas

> The generator switches these runs used (`MCP_SCHEMA_GENERATOR`, `MCP_NO_SCHEMA_CACHE`) were removed once the run-time
> generator was chosen. To rerun a comparison, check out a commit from before that change.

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

## Prototype: schemas generated at attach (branch `jsonschema-runtime-reflection`, 2026-12-15)

Instead of injecting `__toolInputSchema(<generated type>)` calls (design A), `listener.attach` reflects over the
service's remote methods and fills in every schema the `@mcp:Tool` annotation leaves out:

- Arguments: a sealed record built with `TypeCreator.createRecordType` from the parameters that binding treats as
  tool arguments (`isToolArgument`, shared with `buildArgsForMethod`'s rules). Defaultable and nilable parameters are
  optional, matching binding.
- Output: the return type minus `error` and `InputRequiredResult` (`OutputTypes`), when the rest is anydata and
  not nil. Aliases such as `type Result Foo|error;` need nothing special.
- `@mcp:Argument {headerName}` is read from the runtime `$param$` annotations (const annotations survive), so the
  plugin no longer passes header names.
- Doc-comment descriptions still need the plugin: it writes them into each parameter's `@mcp:Argument {description}`
  (merged into an existing `@mcp:Argument`; an explicit `description` wins). `ArgumentConfig.headerName` became
  optional for this, and the header checks only apply when it's set.
- Generated schemas are cached as native data on the service; listing, the structured-output policy check and
  `tools/call` read annotation-then-cache. A generation failure is an `Error` from `attach`, not a module-init panic.

Run as `MODES="runtime openapi" ./build.sh <dir> 1 && python bench.py <dir> runtime openapi`:

| | agree | too loose | too strict | outputs conform | descriptions |
|---|---|---|---|---|---|
| openapi | 57/85 | 16 | 12 | 11/11* | 38 |
| design A (jsonschema) | 81/91 | 1 | 9 | — | 17 |
| prototype (runtime) | 82/91 | 1 | 8 | 11/11 | 17 + header |

\* On this branch the runtime also fills the output schemas openapi leaves out (enum, recursive), so openapi's
output column isn't pure openapi. The one probe that moved from A is a missing nilable argument, now optional in the
schema as binding already allowed.

Tests: `:mcp-ballerina:test` 338 passing. Compiler-plugin tests: 63/126 fail. 24 fail because `ballerina/jsonschema`
can't be resolved in the plugin test environment and the endpoint-export failures look like the same cause (both
designs share it); 3 assert schema literals the plugin no longer writes; 1 is a real gap: an unmappable parameter
(`xml`) is no longer a compile-time error, so the plugin needs an anydata check on tool arguments.

Prototype shortcuts: the design-A plugin code is dead but not deleted, and services built from classes or object
constructors now get schemas too, but without doc-comment descriptions (an explicit `@mcp:Argument {description}`
still works there).

### Type and field descriptions (2026-12-15)

Parameter docs reach the schema through `@mcp:Argument`, but record type and field docs only do when jsonschema's
compiler plugin turns them into `@jsonschema:Description` / `@jsonschema:Default`. Scenarios, corpus importing only
`ballerina/mcp.v2` unless noted (descriptions / defaults across all schemas; openapi had 38 / 0):

| Scenario | Result |
|---|---|
| jsonschema as published (annotates only files that import it) | 21 / 0 |
| jsonschema patched to add its own import, no import in the package | 21 / 0: the plugin isn't engaged |
| patched, one `import ballerina/jsonschema as _;` in `main.bal` | 81 / 14: engaged for the whole package, all modules |
| mcp's plugin adds the import to documents it rewrites | 21 / 0: plugins are picked from the original imports |
| mcp's plugin runs jsonschema's `DocCommentModificationTask` itself | **81 / 14**, no import needed |
| same, and the package also imports jsonschema (both plugins run) | 81 / 14, no duplicates (the task skips existing annotations) |

A compiler plugin is engaged only by a direct import in the root package, so the automatic option is mcp running
jsonschema's task. It needs jsonschema to export its plugin package and add the import when missing, and mcp to
bundle the jsonschema plugin jar (same version as the bala it depends on). Types from other packages keep whatever
annotations they were compiled with.

Scoped to tools: mcp's plugin collects the named types of the package that a tool's arguments or results reach
(`ToolTypeScope`: type references, record fields and inclusions, rest fields, unions, intersections, arrays, maps,
table rows, tuples) and passes them to the task as a `DocCommentScope`; the task also annotates records written inline
in a tool's signature. `corpus/unused.bal` and `models:Unrelated` hold documented types no tool reaches, with marker
strings in their docs; a marker is in the built jar only when its doc became an annotation.

| | unused types / fields | non-tool inline record | tool inline record | descriptions / defaults |
|---|---|---|---|---|
| scoped (no import) | not annotated | not annotated | annotated | 83 / 14 |
| package imports jsonschema (its own plugin, whole package) | annotated | annotated | annotated | 83 / 14 |

All 35 tool schemas are identical between the two, so the scoped walk misses nothing in the corpus.

### Edge cases for the scoped walk (`edge/`, `edgecheck.py`)

`edge/` documents every type with an `E_` marker (should reach a schema) or an `N_` marker (no tool uses it, so it
should stay out of the jar). Build it with `target/ballerina-runtime/bin/bal build` and run
`python3 edgecheck.py edge/target/bin/edge.jar`. Covered: record inclusion, table rows, alias chains, a recursive
record, quoted identifiers, `readonly &`, maps, tuple rest, record output, quotes and backslashes in docs, defaults,
enums, unions, a type two modules deep, inline records in and out, a service in a submodule, and a dynamic service
(`service object`). Result: all `N_` markers absent and every tool schema identical to a package-wide build. Lost in
both builds, so library behaviour rather than scope: docs of fields that come from an included record (`*Base`), enum
docs, and the target's own description behind an alias (the alias's wins).

### Performance: openapi vs run-time schemas, with and without the cache (2026-12-16)

`MODES="openapi runtime-same" ./build.sh <dir> 1`, copy `corpus/Config.toml` into `<dir>`, then
`python perf.py <dir> openapi=openapi cached=runtime-same uncached=runtime-same:MCP_NO_SCHEMA_CACHE=1`.
`runtime-same` drops the tools openapi can't compile, so all three serve the same 31 tools. `MCP_NO_SCHEMA_CACHE` is a
benchmark-only switch in the prototype that regenerates schemas on every request (all tools for `tools/list`, the
called tool for `tools/call`). Sequential latency is the median of 1,000 requests after a 300-request warm-up;
throughput is 8 client threads for 5 s. Mean of two rounds; the rounds agreed within a few percent.

| | openapi | cached | uncached |
|---|---|---|---|
| startup | 0.77 s | 0.80 s | 0.79 s |
| `tools/list` | 1.64 ms | 1.62 ms | 2.82 ms |
| `tools/call` (5 primitives / nested records / union) | 0.39 / 0.39 / 0.38 ms | 0.41 / 0.41 / 0.39 ms | 1.63 / 1.68 / 1.98 ms |
| `tools/list` throughput | 2,004 req/s | 2,037 req/s | 533 req/s |
| `tools/call` throughput | 6,620 req/s | 6,734 req/s | 555 req/s |
| live heap after full GC | 26.4 MB | 26.7 MB | |

Cached run-time schemas cost the same as openapi's compile-time literals; startup is ~30 ms slower and the cache holds
~0.3 MB for 31 tools. Without the cache, `tools/call` slows ~4× and throughput drops ~12×. Regenerating one tool
costs about as much as regenerating all 31, so the fixed part (reflecting over every method) probably dominates;
not profiled.
