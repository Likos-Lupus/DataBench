# ADR-0015: Language Engine, Schema Registry and In-Memory Project Index

- Status: Accepted / P7
- Date: 2026-12-09
- Related roadmap: P7
- Related ADRs: 0004, 0005, 0008, 0009, 0012, 0014

## Context

ADR-0008 fixed Brigadier as the command-syntax authority, a source-preserving JSON parser and
Minecraft Codecs as semantic authorities, but did not define the project index, schema registry or
runtime-data boundary. P7 needs workspace-wide declarations and references for later completion,
diagnostics, navigation and refactoring, without embedding IntelliJ Platform, retaining every CST,
or passing live Minecraft objects into pure-JVM modules. The P6 visible-line lexer path must keep
working unchanged.

## Alternatives

**Regex over file text.** Cheap, but cannot prove command resource references, duplicate keys, exact
ranges or pack-aware resolution. Rejected.

**One universal syntax tree for all languages.** JSON and mcfunction structures differ enough that a
shared `Any`-payload node model would weaken typing and add duplicated accessors. Rejected.

**Persisted index.** Serialization, migration and corruption handling are not justified before
startup cost is measured. P7 keeps the index in memory; persistence remains deferred.

**Live Minecraft objects in language DTOs.** Breaks the pure-JVM boundary and cannot guarantee
thread safety or lifecycle. Rejected; P7 uses immutable runtime snapshots and server-thread
adapters.

## Decision

1. Keep typed per-language syntax trees in `modules/language`. Parsers return sealed results with
   recoverable `ParseIssue` values; user syntax errors are never exceptions.
2. Add a typed, version-bound schema registry and an authored 26.1.2 allowlist. Unknown resource
   types are parsed as JSON but receive no schema.
3. Extract typed `SymbolDeclaration`/`SymbolReference` values. `ProjectIndex` stores compact
   per-file contributions and publishes immutable `IndexSnapshot`s, not CSTs.
4. Preserve duplicate declarations across packs. Effective resolution takes an optional runtime pack
   order; without one, duplicates stay ambiguous.
5. Keep Minecraft parsing/Codec work behind application ports implemented in `common`. Brigadier
   batches run on the integrated server thread; Codec validation uses server-thread `RegistryOps`.
   Errors keep their raw text and do not invent ranges.
6. Own the analysis executor in `WorkspaceHandle`, separately from file I/O. It is bounded and shuts
   down with the workspace.
7. Reject stale results with document id/version, workspace generation, runtime generation, profile
   and content hash. Parse caches are keyed by the same inputs.
8. Propagate open-document lifecycle through immutable presentation events; the language session
   merges editor contributions and re-indexes disk content on close.

## Rationale

This follows IntelliJ's split between parsing, PSI-like semantics and stub-style indexes without
adopting IntelliJ types. It keeps command syntax Brigadier-authoritative and every expensive
operation off the client thread. An in-memory index avoids committing to a persistence format that
has no measured need.

## Consequences

P8/P9 get typed, range-bearing declarations and references, and unknown resource types are not
reported as validated. The cost is shallow schema coverage, file/node-level Codec diagnostics, a
full rebuild on workspace open, and a server-thread command adapter whose tick cost still needs
in-game measurement. Document events are synchronous notifications; P8 must debounce its own
consumers.

## Verification

`./gradlew test` (343 tests), `./gradlew checkArchitecture`, both Loader builds and
`./gradlew build` pass. Pure-JVM tests cover parser recovery and ranges, schema allowlisting,
resource identifiers, index invalidation and pack precedence, runtime snapshot immutability and
orchestration stale checks. The [acceptance record](../audit/ACCEPTANCE.md) covers subsequent
integrated-world checks.

## Related

- ADR-0008: amended with the P7 parser/schema/index decisions.
- ADR-0009: amended with executor ownership, bounded command batches and publication guards.
