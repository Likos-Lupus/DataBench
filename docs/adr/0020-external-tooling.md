# ADR-0020 — External tooling and versioned data

## Status

Accepted for P13. Extends ADR-0007 for a separately invoked process. In-game project roots still
come from the authenticated workspace provider.

## Context

Editors and build jobs need to inspect a local pack without launching Minecraft. The project already
owns the resource classifier, schema nodes, parsers, inspections, typed index, completions and
refactoring planner. Copying that logic into an editor extension would make matching the game
profile and handling stale documents harder.

## Decision

Build `modules/tooling` as a JVM application. It depends on core, language and application. Only
this module knows the CLI
and [LSP 3.17](https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/)
wire formats. It reuses DataBench's JSON parser. A project holds one directory or ZIP snapshot. The
LSP serves a single directory over standard input and output. Existing pack files remain under
client control.

Run `./gradlew :modules:tooling:installDist` with the project JDK. The launcher is
`modules/tooling/build/install/tooling/bin/tooling`, with a corresponding Windows batch script. The
standalone default is Minecraft 26.1.2. Pass `--minecraft 26.2` before the command to select the
other profile. The supported set comes from `MinecraftVersionProfile`. Classifiers, templates,
schema registries and analysis stamps use the selected profile.

### Project operations

```sh
tooling new demo example
tooling validate demo
tooling export demo demo.zip
tooling validate demo.zip
tooling import demo.zip unpacked
tooling lsp demo
```

`new` creates metadata, a load function and its function tag. `validate` emits JSON containing a
file count and diagnostics with pack-relative paths and zero-based UTF-16 ranges. Exit status 0
means no errors, 1 means at least one error and 2 means an invocation, input or I/O failure.
Warnings stay in the report. Run the following command from a pack root inside a Git worktree to
report diagnostics on changed paths. A full project index still supplies reference resolution.

```sh
git diff --relative --name-only -z | tooling validate-changed .
```

The path stream is NUL-delimited and relative to the pack root. The tool reads current files on
disk, including unsaved Git worktree changes. Use full validation to see problems in dependents of
deleted or renamed files. The tool never invokes Git.

Folder traversal validates workspace paths with `PathPolicy`, refuses symlinks and ignores
dot-prefixed entries such as `.git`. ZIP import rejects dot-prefixed, absolute, traversal, reserved,
duplicate and case-colliding paths. Import materializes ordinary files only. The pack must contain
`pack.mcmeta` at the archive or directory root. Binary resources survive export and import. Empty
directories and archive permissions are discarded. A project allows 10,000 entries, 32 segments and
1,024 UTF-16 units per relative path, 4 MiB per file, 64 MiB uncompressed and 128 MiB per ZIP on
disk. Creation, extraction and export require a new destination. They write a temporary sibling,
close it, then move it into place without requesting replacement. Use a trusted local parent
directory for outputs.

### Schema updates

Supply a generated vanilla `reports/registries.json` and reviewed local MCDoc files. Each catalog
records the Minecraft version, vanilla report hash, MCDoc source, revision, license and per-file
SHA-256 hashes. Review upstream licensing before redistributing generated data.

```sh
tooling catalog 26.1.2 "$source" "$revision" "$license" reports/registries.json types.mcdoc > old.json
tooling catalog 26.2 "$source" "$next_revision" "$license" next/reports/registries.json next/types.mcdoc > new.json
tooling diff old.json new.json
tooling --minecraft 26.2 validate demo new.json
tooling --minecraft 26.2 lsp demo new.json
```

The converter maps a subset of
the [MCDoc grammar](https://spyglassmc.com/user/mcdoc/specification.html)
to language `SchemaDefinition` nodes. It accepts structs with required and optional properties,
aliases, local type references, lists, nonempty unions, quoted string literals, string, boolean,
numeric types and `any`. Use unique names in each input and across files. Floating types share the
language number model. The long bounds use double precision. Imports, attributes, dispatch, ranges,
tuple syntax, enum declarations, generic parameters, cross-file references, duplicate fields and
unsupported constructs fail conversion. A failed update cannot silently relax a field to an
unconstrained type.

`diff` lists changed, added and removed schema and registry names plus per-registry entry deltas.
The catalog stores converted definitions for review. Assigning generated definitions to game
resource kinds remains an explicit schema registration decision. External validation and LSP can use
the catalog's registry entries for the matching game profile. A report provides neither live pack
order nor Brigadier command argument analysis. Offline diagnostics and navigation are limited to
statically known data. The tool never invents a live command tree.

### Editor integration

Launch `tooling lsp` with a local `rootUri` or provide an explicit pack directory as above. The
server reads at most 8 MiB per framed JSON-RPC message. It tracks document versions and full or
incremental changes, including CRLF and surrogate pairs, and publishes up to 1,000 diagnostics per
open document. Closing discards the overlay and reloads the saved file. Restart the server after
changing unopened files outside the editor.

Features include completion, hover, definition, references, formatting, quick fixes and rename. The
adapter returns workspace edits. It requires the client's resource operation capability for file
creation and rename. Rename uses `RefactoringService.preview` over a snapshot workspace. Conflicts
abort a rename. Warnings require client confirmation support and annotated changes. The editor
applies text and file operations. A local caller should trust the directory it opens and review
workspace edits before applying them.

## Alternatives

LSP4J would provide a larger protocol implementation and another dependency. The present stdio
adapter covers the negotiated capabilities without adding a library to either runtime. A second
standalone pack parser would duplicate the version rules. An embedded listener would also require a
separate trust and lifecycle model.

## Consequences and verification

The CLI and server are distributed separately from game mods. A single-process request loop keeps
overlay publication ordered. Analysis of a large project can delay a later request. External
documents cannot receive command diagnostics that require a live Minecraft dispatcher.

Run `./gradlew :modules:tooling:test :modules:tooling:build`. Tests exercise both version profiles,
folder and ZIP round trips, reserved paths, traversal and size limits, symlinks, Git input, catalog
provenance and schema removals, document synchronization, stale versions, Unicode, capability
negotiation, navigation, edits and preservation of saved files. The protocol fixtures use framed
stdio messages. The [acceptance record](../audit/ACCEPTANCE.md) includes an independent Neovim
client run.
