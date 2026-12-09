# ADR-0008: Language Analysis Strategy

- Status: Accepted / P0 Gate; amended in P6 (lexical module location and scope)
- Date: 2026-12-07
- Related roadmap: P0, P4
- Related ADRs: 0004, 0005, 0009

## Context

DataBench's differentiating capability comes from understanding Minecraft datapack semantics, not
from ordinary text highlighting. Brigadier defines mcfunction command syntax; Minecraft Codecs,
Registries, and data-loading paths define the semantics of JSON data files.

The old plan proposed a full MCDoc subset compiler, a complete Schema pipeline, and a custom JSON
CST. These may be valuable, but the project should not build a complete language platform before
validating the 26.1.2 Codec API, error locations, and data formats.

## Decision

### mcfunction

- Brigadier is the authoritative source for command syntax.
- `core` implements only lexical analysis, macro-text source-location mapping, and pure DTOs.
- `common` obtains the real Dispatcher from the Integrated Server and constructs the correct parsing
  context.
- Command parsing and completion must not use an incorrect player-permission context.
- Completion must be asynchronous/cancellable; stale results must be discarded.
- In-project function/tag candidates come from Workspace scan results; Brigadier is not the project
  index.

### JSON

- `core` implements a lightweight JSON CST/parser with source offsets.
- The JSON parser handles syntax errors, recovery, and node ranges.
- `common` uses available Minecraft Codec/data-loading APIs for semantic validation.
- For Codec errors, prefer mapping them to node ranges in the CST.
- If the API returns only textual errors or cannot provide reliable field locations, downgrade
  diagnostics to node-level or file-level.
- The MVP promises support only for an explicit allowlist of data types; recipes, advancements, and
  loot tables are the recommended initial set.
- Do not claim that an unimplemented type has “passed semantic validation.”

### MCDoc

Do not implement a full MCDoc parser in the MVP. Select an MCDoc subset and create an ADR only if
Codec coverage and user requirements demonstrate a need for a static Schema pipeline.

### Version

The MVP supports only Minecraft 26.1.2. Schema/Codec diagnostics must not use field definitions from
other versions.

## Alternatives

- **Gson only**: Gson can parse JSON, but its default parse result does not provide the complete
  source spans and error recovery needed by an IDE. It may be used as an internal game-API data
  representation, but not as the editor's only parser.
- **Full custom MCDoc + Schema Compiler**: Powerful, but has high initial implementation and
  maintenance costs; Minecraft version changes require maintaining Schema data and semantic
  mappings.
- **JSON CST + Minecraft Codec Adapter (Selected)**: Use a small parser to solve source-location and
  recovery problems, and use game Codecs as the semantic authority.

## Consequences

- A mapping must be maintained between JSON CST nodes and Codec errors.
- Diagnostic precision may differ between Codecs.
- The MVP's JSON type coverage must be stated in user documentation.
- MCDoc, SNBT, NBT, and full cross-file semantic analysis are deferred.

## P0 Result

### Brigadier

- `MinecraftServer.getCommands().getDispatcher()` returns the command dispatcher.
- `Commands.createCompilationContext(PermissionSet)` returns a `CommandSourceStack` with null
  server/level fields by design; it is a parse-only context.
- The permission set comes from `IntegratedServer.getFunctionCompilationPermissions()`.
- `dispatcher.parse(text, source)` returns `ParseResults` with exceptions instead of throwing for
  ordinary syntax errors.
- `dispatcher.getCompletionSuggestions(parseResults)` returns
  `CompletableFuture<Suggestions>`. The probe waits on completion futures off the client thread and
  never blocks the render thread.
- The probe parses 14 vanilla commands and requests item, time, weather, game mode, and summon
  completions.

### JSON and Codecs

- `RegistryOps.create(JsonOps.INSTANCE, server.registryAccess())` provides the registry-aware
  `DynamicOps`.
- `Recipe.CODEC`, `Advancement.CODEC`, and `LootTable.DIRECT_CODEC` are the semantic entrypoints
  used by the probe.
- `DataResult.error().message()` exposes a text message only. It does not expose a byte or character
  offset, so a Codec error cannot be mapped to an exact JSON range without additional work.
- Gson syntax errors can include line/column text in the exception message, but not a node range.
- P4 must therefore map Codec failures to the enclosing JSON node or file, not promise field-level
  ranges. The lightweight JSON CST remains necessary for syntax recovery and source spans.

The interactive probe results require an integrated world and remain a manual check. P4 will record
the supported JSON types and their validation limits.

## P6 Amendment — lexical module location

P6 introduces `modules/language` earlier than P7-01 originally planned. It is a small pure-JVM
module containing the language id, token kind/span contract, `.mcfunction` and JSON line lexers,
language detection and a lexical structure analyzer for bracket pairs and fold candidates.

This supersedes the earlier statement that `core` owns the initial `.mcfunction` lexical analysis.
`core` remains generic text and editing. `language` depends on `core` for `TextRange`, and
`application`/`presentation` consume it; `common` composes the Minecraft adapters. P7 expands the
module with parsers, CST/AST models, indexes, completion and diagnostics. No semantic claim is made
by the P6 lexers.

## Verification

P0-06 verifies the Brigadier Dispatcher, permission context, and completion. P0-07 verifies the
Codec path with at least one valid and multiple invalid JSON examples. P4 uses golden fixtures to
verify ranges and error recovery.

## P7 Amendment — parser, schema and project index

P7 implements the P0 strategy in `modules/language`:

- `.mcfunction` files are parsed into source-preserving line/command/macro structures. Brigadier
  remains the exclusive command-syntax authority; the pure module never reimplements the command
  grammar.
- JSON receives a custom tokenizer/CST with half-open UTF-16 ranges, duplicate-key preservation,
  recovery and RFC 6901 path lookup. Gson remains a Minecraft-adapter representation, not the
  editor's syntax model.
- A typed, version-bound schema registry covers an explicit 26.1.2 allowlist: `pack.mcmeta`,
  function tags, advancements, recipes, loot tables, predicates and item modifiers. Deeper
  serializer payloads remain open until a verified source exists.
- Semantic declarations and references are typed (`SymbolId`, `SymbolDeclaration`,
  `SymbolReference`). The project index keeps compact per-file contributions, not CSTs.
- Minecraft Codec validation stays in `common`; `DataResult` text errors are mapped without invented
  field ranges. Brigadier and Codec adapters run on the integrated server thread.
- The initial project index is in memory. No persistence or MCDoc compiler is introduced in P7.

See ADR-0015 for the index, schema and runtime-snapshot decision, thread-safety evidence and
current limits.
