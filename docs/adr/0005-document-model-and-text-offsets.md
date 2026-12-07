# ADR-0005: Document Model and Text Offsets

- Status: Proposed
- Date: 2026-12-07
- Related roadmap: P2, P4
- Related ADRs: 0004, 0006, 0008, 0009

## Context

DataBench must edit multiline text and support command parsing, JSON diagnostics, completion
replacement ranges, IME, undo/redo, and Unicode input. All subsystems must use the same offset
definition; otherwise Brigadier cursors, parser ranges, and UI carets will become misaligned.

Minecraft/Brigadier uses Java String semantics. Java String indexes count UTF-16 code units.
Keyboard input events may provide code points. The two representations must be converted at the
boundary rather than mixed.

## Decision

### Offsets

- `TextRange` uses UTF-16 code-unit offsets.
- Ranges consistently use half-open intervals `[start,end)`.
- All offsets must be within `0..text.length`.
- Text insertion accepts a String converted from a complete Unicode code point.
- Caret movement and deletion must not split surrogate pairs.
- Parser, Brigadier Adapter, JSON CST, and CompletionItem all use the same offset convention.

### Buffer

Implement a single-caret Gap Buffer first for the MVP.

Rationale: Common editing is concentrated near the caret; Gap Buffer is simple and effective for
single-caret typing/deletion; it is sufficient for the current MVP; compared with implementing Piece
Table first, its initial implementation and debugging costs are lower.

Evaluate Piece Table only if performance benchmarks show that snapshots, Undo, or random editing
have become bottlenecks. Do not keep two production implementations at the same time.

### Snapshot and Version

- Each Document has a monotonically increasing `version`.
- Language analysis uses an immutable `DocumentSnapshot(version,text)`.
- Parse results must carry the source document version.
- Discard results if the version does not match when they return.
- Do not expose the Buffer directly to workers.

### Undo/Redo

- One user-perceived editing action forms one transaction.
- Continuous character input may be merged.
- Paste, IME commit, formatting, and bulk replacement each form a transaction.
- A new edit after Undo clears redo.
- Set an upper bound for the Undo stack and monitor memory use.

### Line Endings

- Preserve the original text when reading.
- LineIndex recognizes LF, CRLF, and isolated CR.
- New line breaks use the preferred EOL detected for the document.
- Do not rewrite the entire file's line-ending style without a reason when saving.

## Alternatives

- **StringBuilder**: Simple to implement, but extensive editing and undo may cause copying overhead;
  use as a reference model, not the final Buffer.
- **Piece Table**: Suitable for many snapshots and long editing sessions, but merging and memory
  reclamation are more complex; adopt only when performance data proves it necessary.
- **Gap Buffer (Selected)**: Suitable for local single-caret editing with moderate complexity.

## Consequences

- All language services must use UTF-16 ranges.
- Emoji input is inserted by code point, but offsets remain UTF-16.
- Surrogate pairs, CRLF, and line/column conversion require dedicated tests.
- Multiple cursors and grapheme-cluster-level caret movement are outside the MVP.

## Verification

Unit tests and randomized edit tests for P2-01 through P2-05 must pass. Brigadier cursor and JSON
CST range handling in P4 must pass the same Unicode fixtures.
