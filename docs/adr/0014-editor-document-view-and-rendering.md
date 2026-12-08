# ADR-0014: Editor Document/View Ownership and Rendering Boundary

## Status

Accepted / P6.

## Context

P5 delivered a workbench and a single `CodeEditorWidget` that owned rendering, hit testing,
scrolling and input over an `EditorSession`. Split views of one file shared an `EditorDocument` but
created independent `UndoManager` instances inside their controllers, so undo history diverged
between views. Rendering used one hard-coded text color, and no lexer, folding, search or persisted
editor settings existed.

P6 must turn the editor into a stable code editor foundation without replacing the Gap Buffer,
introducing a coroutine framework, or redesigning the workbench chrome.

## Decision

### Language module

P6 introduces `modules/language` as a deliberately small pure-JVM module below `application` and
`presentation`:

```text
core
  ↑
language
  ↑
application
  ↑
presentation
  ↑
common
  ↑
Fabric / NeoForge build cells
```

It owns only the lexical token model, `.mcfunction` and JSON line lexers, language detection and the
lexical structure analyzer used for bracket matching and fold candidates. It contains no colors,
fonts, widgets, Minecraft types or semantic logic. ADR-0008's original placement of the initial
lexer in `core` is amended by this ADR; P7 expands this module into parsers, indexes and semantic
services. `core` does not depend on `language`.

### Document state versus view state

`EditorDocumentSession` in `modules/presentation` owns document-scoped state:

- one `EditorDocument`;
- one saved baseline and the dirty derivation;
- one shared `UndoManager`;
- the read-only capability;
- the registered views.

`EditorViewModel` owns view-scoped state:

- one `EditorController` selection set and caret identity;
- vertical/horizontal scroll;
- search state and its active match;
- fold regions and the collapsed set;
- editor settings snapshot and derived immutable `EditorViewState`.

Split views share text, baseline, read-only state and undo history. They do not share caret,
selection, scroll, fold or search state.

### Shared undo semantics

Undo/redo history is document-scoped. Each transaction records the originating view key and the
before/after selection sets. Undo invoked from any view applies the transaction once to the shared
document. If the originating view still exists, its recorded selection is restored; the invoking
view keeps or safely normalizes its own selection. If the originating view was closed, the invoking
view keeps a normalized selection. Closing one split view never clears the remaining view's history.

Atomic multi-range edits are expressed in one pre-edit coordinate space, validated, sorted by
descending start offset and applied once. Undo replays recorded inverse edits in reverse application
order and still publishes one document version.

### Rendering boundary

The Minecraft adapter receives an immutable `EditorViewState` containing the document snapshot,
selection set, scroll, settings, folding, search, decorations and undo capabilities.
`CodeEditorWidget`
owns input/focus and delegates drawing to `EditorRenderer`, font-aware line layout to
`EditorLayoutEngine`, and hit testing to `EditorGeometry`. It does not own document lifecycle,
workspace save, dirty tracking, lexical rules or undo history.

Rendering is proportional to visible logical rows. Files with collapsed regions skip hidden rows.
Line layouts and visible-line token spans are cached in bounded maps keyed by document version,
line, tab width and language; the renderer never tokenizes the whole document in its draw callback.

### Lexical analysis and threading

Line tokenization for drawing is synchronous and visible-line bounded. Whole-document lexical
structure is derived only for bracket matching and folding, cached by document version, and used
outside the draw callback where possible. Automatic whole-document structure refresh is disabled
above 20,000 logical lines and hard-limited at 50,000; larger files keep editing, token coloring and
search, but do not receive automatic fold markers. This avoids a client-thread stall without adding
an unapproved concurrency framework.

P6 adds no language executor. No asynchronous language result exists, so there is no stale result to
apply. If P7 introduces whole-document analysis, ADR-0009's request token, version guard, workspace
generation and executor lifecycle rules apply.

### Actions and key routing

Find/Replace, editing commands and folding use stable `ActionId` values in the existing
`ActionRegistry`. IntelliJ IDEA 2026.3 Windows/Linux defaults were checked against the installed
`keymaps/$default.xml` rather than guessed:

- Find `Ctrl+F`, Replace `Ctrl+R`, Find Next `F3`, Find Previous `Shift+F3`;
- Delete Line `Ctrl+Y`, Duplicate Line or Selection `Ctrl+D`, Join Lines `Ctrl+Shift+J`;
- Select Next Occurrence `Alt+J`, Unselect Previous Occurrence `Alt+Shift+J`;
- Collapse/Expand Region `Ctrl+Minus` / `Ctrl+Equals`;
- Collapse/Expand All `Ctrl+Shift+Minus` / `Ctrl+Shift+Equals`;
- Clone Caret Above/Below double `Ctrl+Up` / double `Ctrl+Down`.

Core text keys remain in the core `Keymap`. Editor-scoped action shortcuts are resolved by the
widget through the presentation keymap; the screen does not perform the same editor action and then
forward it to the widget. Ctrl+Y is no longer a redo binding.

## P6 follow-up — whole-workbench UI scale

The workbench has an IDE-specific zoom separate from Minecraft's global GUI scale. Its default is
50%, with 10% steps from 50% to 200% in Settings > Appearance.

`DataBenchScreen` stores the physical GUI dimensions, lays the screen out in a logical viewport
(`physical / scale`), applies one pose scale for all workbench rendering, and divides pointer
coordinates before dispatching them to widgets. Background fills use physical coordinates so the
window remains covered at any scale. The editor's immersive content, gutter, tabs, tool windows and
status bar therefore share one scale.

Vanilla tooltips are rendered after the screen's scaled pose is popped. Tooltip producers
(`PopupMenu`, toolbar and tool-window chrome) therefore multiply their logical pointer anchor by the
current scale before calling `setTooltipForNextFrame`; without this conversion the tooltip appears
at the pre-scale position.

The scale is persisted in `WorkbenchSettings` as `uiScale` and saved under settings schema version

4. Version-2 and version-3 files load with the 50% default. The Settings dialog itself stays at the
   native Minecraft scale so the zoom control remains usable at small values.

## Deferred in P6

- Soft wrap. The current controller's vertical navigation is line-based and the deferred feature
  needs one visual-row model shared by drawing, hit testing, caret placement and navigation. The
  setting is not exposed.
- Font scaling. Minecraft's `Font` does not expose a safe runtime size change; drawing at a fake
  smaller line height would break metrics. The setting is not exposed.
- Rectangular selection. It requires a tested visual-column mapping with tabs, CJK and IME; ordinary
  multi-caret editing is complete instead.
- Overview ruler/error stripe. Search and fold markers fit the existing viewport, but an extra ruler
  was not added without diagnostics in P6.
- Syntax-aware breadcrumbs. P5 path breadcrumbs remain; P7 supplies tree structure.

## Consequences

- P7 can add parsers and analysis results without replacing editor ownership.
- The document session is the only source of saved-baseline and undo truth.
- Rendering cannot mutate documents or trigger workspace saves.
- Large-file folding is intentionally conservative; this is visible in P6 verification notes.
- `modules/language` becomes the place for lexers and later parsers, rather than `core`.

## Verification

- `./gradlew test`, `./gradlew checkArchitecture`, and both Loader builds pass.
- Core tests cover batch edits, offset mapping, multi-caret commands, shared undo and stale search.
- Language tests cover token bounds, strings, escapes, comments, Unicode and line starts.
- Presentation tests cover shared documents, independent view state, search/replace transactions,
  folding, read-only enforcement and settings application.
- Settings tests cover version-2 migration and version-3 round trips.
- Manual in-game checks remain required for IME, clipboard and GUI-scale rendering; see the P6
  verification note in `PLAN.md`.
