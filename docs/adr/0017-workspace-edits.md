# ADR-0017 — Semantic edits and recovery

## Status

Accepted for the P9 local workbench.

## Context

A resource declaration is usually a file path. References in commands and JSON have different source
ranges. Several packs can declare the same resource. File operations and changes to open documents
can race with preview.

## Decision

The application plans a WorkspaceEdit from a ready IndexSnapshot and the corresponding saved UTF-8
sources. The workbench checks workspace generation, index revision and open document versions before
confirmation, blocks changes while applying, then refreshes affected saved buffers and the index on
success. Each affected text replacement uses original UTF-16 coordinates. Only references with a
unique resolved declaration are eligible. A dynamic or textual match is a review item. An ambiguous
declaration, occupied target, incomplete workspace scan or read-only edit prevents application.

Preview and commit walk the project through WorkspacePort and compare membership and file stamps.
The local namespace capability also enumerates opaque data files and rejects links. A directory move
preserves their contents. File operations retain the existing backup and guarded write paths. The
journal records successful steps, then compensates in reverse order on cancellation or failure,
using the resulting stamps. A compensation conflict leaves the external edit intact and reports
partial recovery. A transaction can be applied only once.

## Alternatives

Global replacement would alter comments and unrelated strings. Rewriting whole packs would copy
unrelated files and blur conflicts. Blocking on workspace futures would deadlock serial executors.

## Consequences

Preview incurs bounded whole-project reads. This trades additional I/O for stale-reference
detection. Individual filesystem operations can be atomic. The set of operations has no cross-file
filesystem atomicity. A process crash or unavailable workspace during rollback can require manual
backup restore. Namespace operations require an adapter capable of validating and moving the entire
directory.

## Verification plan

Exercise command calls, tags and unrelated strings, CRLF extraction, directory moves with binary
assets, collisions, cancellation, stale inputs, backup contents, rollback and rollback conflicts
through the local workspace adapter. Rehearse confirmation, tab refresh and re-indexing on both
loaders.

## Reassessment conditions

Revisit the journal when adding remote transactions, unsaved in-memory refactoring, persistent crash
recovery, file watching or multi-pack namespace moves.
