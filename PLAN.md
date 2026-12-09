# DataBench — Post-P3 Implementation Plan

> **Document:** `PLAN.md`  
> **Replaces:** `ROADMAP.md`  
> **Status:** P5 delivered; next work begins at P6
> **Starting point:** P5 delivered
> **Design authority:** `DESIGN.md`

---

## 0. Purpose and execution rules

This plan replaces the previous `ROADMAP.md`. Do not maintain two competing roadmaps.

`DESIGN.md` defines the target product and architecture. This file defines the sequence, tasks,
deliverables, dependencies, and acceptance gates.

The purpose is to remove implementation improvisation. An Agent must be able to select one task,
understand its boundaries, implement it, and prove completion without inventing the product design.

### 0.1 Mandatory rules for every Agent

Before changing code:

1. Read `DESIGN.md`, this `PLAN.md`, and the relevant ADRs.
2. Inspect the actual repository state and `git status`.
3. Confirm the task ID and its dependencies.
4. Read the current implementation before proposing replacement code.
5. Identify the exact files expected to change.
6. Write a short implementation plan and the tests that will prove the task.
7. Implement only the selected task and necessary dependencies.
8. Run the required tests and build targets.
9. Update this plan with evidence, not optimism.
10. Add/update an ADR when a task changes an architectural decision.

Do not:

- Rebuild P0–P3 as if they were not delivered.
- Replace working core systems without a measured reason.
- add a button as a substitute for implementing the action.
- implement Rename with global text replacement.
- place application/business logic in a Minecraft Screen or widget.
- add dependencies or modules without a concrete responsibility.
- upgrade Minecraft, Kotlin, Gradle, Loom, or Loader versions as unrelated cleanup.
- mark work complete when only one loader has been tested.
- silently change the scope or meaning of a task.

### 0.2 Task status convention

Use one of:

- `[ ]` Not started.
- `[~]` In progress.
- `[x]` Complete with test/acceptance evidence.
- `[!]` Blocked, with the reason and next action recorded.

A task is not complete because code has been written. Its acceptance criteria must be satisfied.

### 0.3 Phase dependency overview

```text
P3 Delivered Baseline
        │
        ▼
P4 Architecture Reset and Stabilization
        │
        ▼
P5 IDE Workbench and JetBrains UX
        │
        ▼
P6 Editor Upgrade
        │
        ▼
P7 Language Engine and Project Index
        │
        ▼
P8 IntelliSense and Diagnostics
        │
        ▼
P9 Navigation and Refactoring
        │
        ▼
P10 Inspections, Quick Fixes, and Advanced IDE Features
        │
        ▼
P11 Runtime Development Workflow
        │
        ├──────────────► First Full In-game IDE Release Gate
        │
        ▼
P12 Dedicated Server and Paper
        │
        ▼
P13 Multi-version and External Tooling
        │
        ▼
P14 Release Hardening and Maintenance
```

P5 UI work and P7 language-engine work may have limited parallel implementation after P4 contracts
are stable. Do not parallelize work that changes the same APIs without an agreed interface.

---

## 1. Baseline and constraints

### 1.1 Starting point

P0–P3 are treated as delivered by the project owner.

The current repository already contains:

- Pure-JVM document and editor primitives.
- A Minecraft client Screen and basic widgets.
- Project tree and editor tabs.
- Integrated-server workspace resolution.
- Directory pack access and read-only ZIP pack access.
- File create/rename/delete operations.
- Safe path checks, backups, atomic writes, and conflict checks.
- Fabric and NeoForge entrypoints.
- Stonecutter cells for the same Minecraft version.
- Unit tests for document, editor, path, and workspace behavior.

This plan does not re-open those phases. It does require a controlled refactor of their upper layers
and targeted defect fixes.

### 1.2 Pinned technical baseline

Do not change these versions as part of P4–P6 unless a reproducible incompatibility blocks the work.

| Component                  |    Repository baseline |
|----------------------------|-----------------------:|
| Minecraft                  |               `26.1.2` |
| Java                       |                   `25` |
| Kotlin / KGP               |               `2.4.21` |
| Gradle wrapper             |                `9.7.0` |
| Fabric Loader              |               `0.19.5` |
| Fabric API                 |       `0.155.2+26.1.2` |
| Fabric Language Kotlin     | `1.14.2+kotlin.2.4.21` |
| NeoForge                   |           `26.1.2.130` |
| Kotlin for Forge           |                `6.5.0` |
| Architectury Loom          |             `1.17.495` |
| Architectury Gradle Plugin |              `3.5.170` |
| Stonecutter                |               `0.10.1` |
| JUnit                      |                `6.1.3` |

Kotlin 2.4.21's documented fully supported Gradle range ends at 9.7.0. Preserve the aligned Fabric
and NeoForge Kotlin runtime baseline until a separate compatibility task proves a newer shared
baseline.

### 1.3 Repository facts to account for

- The current project has `modules/core` and `modules/common`, plus two Stonecutter loader cells.
- `modules/common` is Minecraft-facing and contains UI, workspace adapters, and session
  orchestration.
- The repository uses Architectury Loom and the Architectury Gradle plugin, but not the Architectury
  API runtime.
- The current root `test` task covers only the existing `core` and `common` test tasks.
- `checkArchitecture` checks selected imports and Gradle project dependencies, but does not fully
  enforce internal package boundaries.
- The source snapshot has no Git history. Create a branch/tag in the real repository before
  refactoring.

### 1.4 Critical defects to fix in P4

**Modern pack metadata**

The current scanner requires `pack_format`. Modern metadata requires `min_format` and `max_format`;
the 26.1.2 data pack format is `101.1`.

The current tests use only legacy-shaped `pack.mcmeta`, so they do not cover the modern format.

The current new-pack metadata template also emits only `pack_format`.

P4 must fix the parser, template, description handling, and tests.

**Ambiguous Reload action**

The current toolbar Reload action re-reads the active file from disk and can discard local edits. It
does not reload Minecraft data packs.

P4 must rename that action to `Revert File` and introduce separate action IDs for
`Refresh Workspace` and the later `Reload Data Packs` workflow.

**Save All**

The current implementation saves only the active tab. Add Save All as a real application use case
before multi-document refactoring is introduced.

---

# P4 — Architecture Reset and Stabilization

**Objective:** Establish clear application and presentation boundaries without discarding the
working P3 core.

**Exit condition:** The workbench no longer owns business logic; workspace use cases and ViewModels
are testable without Minecraft; architecture checks enforce the new dependency graph.

## P4-01 — Freeze and characterize the P3 baseline

- [ ] Create a dedicated branch for the refactor.
- [ ] Tag or otherwise record the current P3 baseline.
- [ ] Capture screenshots at the current supported GUI scale and at one smaller scale.
- [ ] Record existing build commands and test results from the real development environment.
- [ ] Record current behavior for opening a world, listing packs, opening files, editing, saving,
  renaming, deleting, ZIP read-only behavior, and workspace shutdown.
- [ ] Confirm that the current implementation can still be launched on Fabric and NeoForge before
  structural changes.

**Deliverables**

- Baseline commit/tag.
- `docs/audit/P3-BASELINE.md`.
- Before screenshots.
- Baseline build/test record.

**Acceptance**

- The baseline can be restored.
- Existing P3 behaviors have reproducible manual steps.
- No source file has been deleted or rewritten during baseline capture.

## P4-02 — Fix 26.1.2 pack metadata parsing and templates

- [x] Delivered: `PackFormat`, `MinecraftVersionProfile`, runtime codec parsing in `PackScanner`,
  component descriptions, modern template, directory/ZIP/malformed fixtures.

**Files to inspect/change**

- `modules/common/.../workspace/minecraft/PackScanner.kt`
- `modules/common/.../client/session/WorkspaceSession.kt`
- `modules/common/src/test/.../PackScannerTest.kt`
- `modules/common/src/test/.../LocalWorkspaceBackendTest.kt`
- Relevant localized strings and pack template tests

**Implementation steps**

1. Introduce a version-aware pack metadata model.
2. Parse `min_format` and `max_format` as integer or integer-array forms.
3. Retain legacy `pack_format` parsing for future profiles that require it.
4. Do not represent `101.1` as a floating-point JSON number.
5. Generate the 26.1.2 template with exact `[101, 1]` minimum and maximum values.
6. Parse `description` as a Minecraft text component shape; preserve a useful display
   representation.
7. Avoid rejecting a valid pack solely because its description is an object/array.
8. Keep existing path and ZIP size limits.
9. Add directory-pack and ZIP-pack fixtures for modern metadata.
10. Add malformed and incomplete metadata fixtures.

**Acceptance**

- A directory pack with modern 26.1.2 metadata appears in the Project tool window.
- A ZIP pack with modern metadata is discovered and remains read-only.
- A legacy fixture still behaves according to its declared compatibility path.
- The generated pack template is accepted by the targeted 26.1.2 runtime.
- Invalid metadata produces a useful diagnostic/scan result rather than silently hiding every
  detail.
- `PackScannerTest` no longer tests only the legacy `pack_format` shape.

## P4-03 — Correct file actions and add Save All

- [x] Delivered: `SaveAllDocuments`/`RevertDocument` use cases, Save All on Ctrl+S, distinct Revert
  File label and confirmation, per-file save outcomes, `databench.file.saveAll` action ID.

**Files to inspect/change**

- `WorkspaceSession.kt`
- `DataBenchScreen.kt`
- `en_us.json`
- `zh_cn.json`
- Application tests added in P4-04

**Implementation steps**

1. Rename the current file reload behavior to `revertDocument` / `Revert File`.
2. Update its confirmation text to explicitly state that unsaved document changes will be discarded.
3. Add `SaveAllDocuments` as an application use case.
4. Save dirty tabs in a deterministic order.
5. Preserve each file's expected stamp and conflict handling.
6. Report per-file success/failure; do not report overall success if any document failed.
7. Keep failed/conflicted documents dirty.
8. Ensure Save All does not silently close tabs.
9. Add the `databench.file.saveAll` action ID.
10. Reserve `databench.datapack.reload` for the future server reload operation.

**Acceptance**

- `Ctrl+S` invokes Save All.
- Every dirty writable tab is saved.
- Read-only tabs are skipped with a visible explanation.
- A conflict leaves the document dirty and reports the affected path.
- Revert File has a distinct label and confirmation.
- No UI element calls the old ambiguous `reloadActive()` method.

## P4-04 — Introduce the Application layer

- [x] Delivered: `modules/application` with `WorkspacePort`, use cases, templates, and fake-port
  tests; `LocalWorkspaceBackend` implements the port.

**New module:** `modules/application`

**Responsibilities**

- Workspace use cases.
- Document open/save/revert workflows.
- Save All.
- Workspace refresh.
- Transactional workspace-edit orchestration.
- Runtime and language ports.
- Error/result mapping that is independent of UI.

**Implementation steps**

1. Add `:modules:application` to settings and all relevant build scripts.
2. Define application ports around the existing `WorkspaceBackend` behavior.
3. Move orchestration out of `WorkspaceSession`.
4. Keep `LocalWorkspaceBackend` as an infrastructure adapter.
5. Create use cases for `OpenWorkspace`, `RefreshWorkspace`, `OpenDocument`, `SaveDocument`,
   `SaveAllDocuments`, `RevertDocument`, and file operations.
6. Inject executors rather than creating global executors inside use cases.
7. Preserve `FileStamp`, backup, conflict, and read-only behavior.
8. Keep the migration incremental: the old session can temporarily delegate to use cases while
   callers migrate.

**Acceptance**

- Application module has no `net.minecraft`, Fabric, NeoForge, or Architectury imports.
- Use cases are unit-testable with fake ports.
- Existing P3 workspace tests still pass.
- No new file-system implementation is duplicated.

## P4-05 — Introduce the Presentation layer and MVVM state model

- [x] Delivered: `modules/presentation` with `WorkbenchViewModel`, immutable state, intents,
  one-shot effects, generation invalidation, and ViewModel tests.

**New module:** `modules/presentation`

**Implementation steps**

1. Add `:modules:presentation`.
2. Define immutable `WorkbenchUiState`.
3. Define `WorkbenchIntent` and one-shot `WorkbenchEffect`.
4. Implement `WorkbenchViewModel`.
5. Add focused ViewModels for Project, Editor, Problems, and Runtime panels when their state becomes
   substantial.
6. Make state updates observable through a small interface.
7. Deliver async results on the Minecraft client executor.
8. Add workspace generation/document version checks to reject stale callbacks.
9. Keep Minecraft and rendering types out of the module.
10. Do not introduce Kotlin coroutines/Flow without a separate runtime compatibility ADR.

**Acceptance**

- Presentation module has no Minecraft/Loader imports.
- ViewModel tests cover success, failure, cancellation, stale workspace, and conflict states.
- UI state is immutable from the View's perspective.
- One-shot effects are not accidentally replayed on every render.

## P4-06 — Reduce DataBenchScreen to a View

- [x] Delivered: Screen renders state and dispatches intents; widgets consume state and callbacks;
  tabs share `EditorSession`; save/open/refresh no longer recreate the Screen.

**Files to inspect/change**

- `DataBenchScreen.kt`
- `ProjectTree.kt`
- `TabStrip.kt`
- `CodeEditorWidget.kt`
- `FlatButton.kt`
- New presentation bindings

**Implementation steps**

1. Make `DataBenchScreen` subscribe to workbench state.
2. Replace direct `WorkspaceSession` mutations with ViewModel intents.
3. Move enablement/visibility rules into action presentation state.
4. Move confirmation decisions into effects handled by the View.
5. Keep widgets focused on input and rendering.
6. Make ProjectTree consume tree rows/selection state and emit selection/expand intents.
7. Make TabStrip consume tab state and emit activate/close intents.
8. Make CodeEditorWidget consume editor presentation state and emit editor commands.
9. Stop recreating the whole Screen for normal tab activation, save, refresh, and open-file
   completion.
10. Preserve editor caret, scroll, selection, and folding state across tab switches.

**Acceptance**

- `DataBenchScreen` contains no file I/O or workspace business rules.
- Widgets do not call `WorkspaceBackend`.
- Widgets do not directly mutate `WorkspaceSession`.
- Opening/switching tabs does not reset unrelated workbench state.
- The screen remains functional on both loaders.

## P4-07 — Enforce architecture rules

- [x] Delivered: module/package import checks, dependency-direction checks, root test wiring, CI
  jobs, and verified negative probes.

**Files**

- `settings.gradle.kts`
- `stonecutter.gradle.kts`
- New module build scripts
- `.github/workflows/ci.yml`

**Implementation steps**

1. Add module dependency rules for core, language, application, presentation, common, and loader
   cells.
2. Forbid Minecraft/Loader imports from pure-JVM modules.
3. Forbid Fabric imports in NeoForge and NeoForge imports in Fabric.
4. Forbid application/presentation code from importing UI widgets.
5. Enforce package ownership inside `common`.
6. Update root `test` to run every pure-JVM module.
7. Keep `checkArchitecture` deterministic and explain violations with file/line information.
8. Make architecture checks part of CI.

**Acceptance**

- An intentional forbidden import causes CI failure.
- A reverse Gradle dependency causes CI failure.
- All pure-JVM tests run through one root command.
- The checks do not depend on the current machine's IDE.

## P4-08 — P4 exit review

- [x] Run all pure-JVM tests. (`core` 62, `application` 10, `presentation` 8, `common` 17; all pass)
- [x] Run architecture checks. (Negative import and reverse-dependency probes both fail as expected)
- [x] Build Fabric.
- [x] Build NeoForge.
- [x] Launch both loaders and verify the workbench still opens.
- [x] Verify Save All, Revert File, conflict handling, and modern pack discovery.
- [x] Update `DESIGN.md` only if a deliberate design decision changed. (No change; ADR added
  instead)
- [x] Record the new architecture in an ADR.
  (`docs/adr/0012-application-and-presentation-layers.md`)

**P4 exit gate:** no P5 UI expansion begins until the View/ViewModel/Application boundaries are real
and tested.

---

# P5 — IDE Workbench and JetBrains UX

**Objective:** Replace the basic editor screen with a coherent IDE workbench.

**Exit condition:** Users can navigate a stable multi-panel workbench using mouse and keyboard, and
every visible operation routes through the Action System.

**Status:** Implemented. Six-zone tool windows, action dispatch, configurable keymap, project
filtering, tabs/splits, Problems/Output/Run panels, breadcrumbs, and settings persistence are in
place. `test`, `build`, and `checkArchitecture` pass.

## P5-01 — Create the DataBench design system

**Files**

- `modules/common/.../client/theme/DataBenchTheme.kt`
- New `theme/ColorTokens.kt`
- New `theme/SpacingTokens.kt`
- New `theme/Typography.kt`
- New icon resources/atlas
- UI screenshot fixtures

**Implementation steps**

1. Define semantic color tokens.
2. Define spacing, sizing, and typography tokens.
3. Separate UI text and editor code font roles.
4. Add a consistent icon size system.
5. Replace text glyph arrows/close markers with original icons.
6. Define component states: normal, hover, focused, selected, disabled, error, warning, success.
7. Keep the dark IDE theme as the default.
8. Add theme preview/debug mode for UI development.

**Acceptance**

- No new UI component hard-codes arbitrary colors or spacing.
- Icons are visually consistent and do not depend on text glyph availability.
- CJK text and code font behavior are tested.
- Existing Minecraft font resources are not replaced without a tested fallback.

## P5-02 — Implement the workbench layout manager

**Implementation steps**

1. Create a root `WorkbenchLayout`.
2. Add left, center, right, and bottom layout regions.
3. Add splitter model and drag behavior.
4. Add panel collapse/restore.
5. Add minimum dimensions and narrow-screen behavior.
6. Persist panel visibility and splitter proportions.
7. Recalculate layout on Screen resize and GUI-scale changes.
8. Keep the editor as the primary region.

**Acceptance**

- Project, editor, right panel, and bottom panel can be resized.
- Panels can be hidden and restored.
- The editor remains usable at narrow widths.
- Layout state survives closing and reopening DataBench.
- No panel is clipped or overlaps another unexpectedly.

## P5-03 — Implement ToolWindowManager

**Required tool windows**

- Project
- Structure
- Data Pack / Registry
- Problems
- Run / Reload
- Output
- Search Results

**Implementation steps**

1. Define stable tool-window IDs.
2. Define anchor and group metadata.
3. Register tool windows through one registry.
4. Implement tool-window stripe buttons.
5. Implement active, hidden, pinned, and collapsed states.
6. Implement per-window toolbar/header.
7. Persist layout.
8. Support one active panel per group where appropriate.

**Acceptance**

- Every registered tool window can be opened through an action.
- Tool windows can be shown/hidden with shortcuts.
- Tool windows restore their previous state.
- Adding a new tool window does not require changing root layout logic.

## P5-04 — Implement the Action System

**Implementation steps**

1. Define `DataBenchAction`, `ActionId`, `ActionContext`, and `ActionDispatcher`.
2. Add action presentation (label, icon, description, enabled state).
3. Register all existing file/workspace actions.
4. Make toolbar buttons dispatch action IDs.
5. Make Project context menus dispatch action IDs.
6. Make editor context menus dispatch action IDs.
7. Make keymap bindings dispatch action IDs.
8. Make Find Action search the action registry.
9. Add an action inspector/debug view.

**Acceptance**

- The same action ID produces the same behavior from toolbar, menu, context menu, and shortcut.
- Disabled actions explain why they are unavailable.
- No widget contains a second implementation of a registered action.
- All actions have stable IDs and localized labels.

## P5-05 — Implement configurable Keymap

**Implementation steps**

1. Define key chords and action bindings.
2. Add an IntelliJ-inspired default Windows/Linux keymap.
3. Add conflict detection.
4. Add user keymap persistence.
5. Add a Keymap settings page.
6. Add a “Find Action by Shortcut” path.
7. Handle double-Shift Search Everywhere.
8. Ensure gameplay input is suppressed while IDE text input owns focus.
9. Keep keymaps separate from editor-only key handling.

**Acceptance**

- Default shortcuts match `DESIGN.md`.
- Conflicts are surfaced and can be reassigned.
- The user can reset a keymap.
- Editor shortcuts do not trigger Minecraft gameplay controls.

## P5-06 — Rebuild the Project tool window

**Implementation steps**

1. Show workspace root and pack roots.
2. Show pack type, writable/read-only state, and enabled/disabled status where known.
3. Show namespaces and resource folders.
4. Add filter/search.
5. Add expand/collapse all.
6. Add context menus for pack, directory, and file.
7. Add New Data Pack wizard.
8. Add New File templates.
9. Add Rename/Move/Delete entry points.
10. Add copy path/resource ID.
11. Add empty/loading/error states.
12. Add ZIP/read-only markers.
13. Add pack metadata summary.

**Acceptance**

- Directory packs and ZIP packs are distinguishable.
- The user can create a new pack through a guided flow.
- The tree can be filtered without changing the underlying workspace.
- Context actions are enabled according to the selected node and permissions.
- No valid 26.1.2 pack is hidden because of metadata parsing.

## P5-07 — Implement editor tabs and split editors

**Implementation steps**

1. Add dirty/read-only/pinned tab state.
2. Add tab overflow.
3. Add close and close-others actions.
4. Add recent files.
5. Add split editor groups.
6. Keep document state per editor.
7. Restore active editor and layout.
8. Add unsaved-close confirmation.

**Acceptance**

- Many tabs remain navigable.
- Switching tabs preserves caret and scroll.
- Closing a dirty tab prompts before discarding.
- Split editors can show two documents or two views without sharing caret state.

## P5-08 — Add Problems, Run, and Output tool windows

At this stage, these panels may display basic workspace messages and placeholder data models. Do not
fake language diagnostics or runtime reload results before their engines exist.

**Acceptance**

- Problems panel has a stable model and navigation contract.
- Output panel can display structured operation messages.
- Run/Reload panel has distinct actions for Validate, Reload Data Packs, and Run Function.
- Unimplemented actions are not shown as working controls.

## P5-09 — Add navigation bar and status bar

**Acceptance**

- Breadcrumbs reflect workspace, pack, namespace, folder, and file.
- Status bar shows current document position and state.
- Workspace/indexing/runtime state is visible without modal dialogs.
- Clicking relevant status items opens their settings or detail view.

## P5-10 — P5 UX acceptance

Test:

- Wide, medium, and narrow GUI layouts.
- Tool-window open/close/resize.
- Search Everywhere and Find Action.
- Project context menu.
- Tab overflow and split editors.
- Focus and keyboard routing.
- Empty/no-world/no-pack/read-only states.
- CJK and IME behavior.

**P5 exit gate:** the workbench must be recognizable as an IDE even before the full language engine
is complete.

---

# P6 — Editor Upgrade

**Objective:** Make the central editor a serious code editor, not a plain multiline text renderer.

**Status:** implemented in the working tree. Automated tests, architecture check and both Loader
builds pass. A Fabric client smoke and interactive editor check were performed; CJK IME/clipboard
and NeoForge visual checks remain outstanding in the P6 verification note below. P6 is not claimed
as a fully exited phase until those checks run.

## P6-01 — Separate editor presentation from rendering

- [x] Add `EditorDocumentSession` and `EditorViewModel`.
- [x] Define immutable `EditorViewState`: document version/snapshot, selection set, primary caret,
  scroll, read-only, language, settings, folding, lexical decorations, search state and undo flags.
- [x] Route edit commands and text input through `EditorViewModel`.
- [x] Make `CodeEditorWidget` an input/focus adapter over `EditorRenderer`, `EditorLayoutEngine` and
  `EditorGeometry`.
- [x] Preserve the Gap Buffer and move to a shared document-scoped `UndoManager`.
- [x] Share text, baseline and undo across split views; keep caret, selection, scroll, fold and
  search state per view.

**Acceptance:** editor rendering does not own the document lifecycle or workspace save behavior.

## P6-02 — Add lexical syntax highlighting

- [x] Introduce the pure-JVM `modules/language` with language/token/span contracts.
- [x] Implement `.mcfunction` and JSON line lexers.
- [x] Detect language by file name and fall back to plain text.
- [x] Cache visible-line token spans by document version in a bounded per-view cache.
- [x] Derive bracket pairs and fold candidates from lexical punctuation only.
- [x] Render visible token spans through `EditorTokenPalette`; no colors in lexer code.
- [x] Add lexer fixtures for strings, comments, escapes, incomplete tokens, Unicode, tabs and
  absolute line offsets.

**Acceptance:** syntax coloring is driven by tokens, not a file-wide hard-coded text color.
Whole-document async lexing is not used in P6; visible lines are lexed synchronously and cached.

## P6-03 — Improve editing commands

- [x] Smart Home/End.
- [x] Delete line with first/middle/last/only-line behaviour.
- [x] Duplicate line or selection.
- [x] Join lines with a separator only when needed.
- [x] Indent/unindent all touched logical lines.
- [x] Smart newline and bracket-aware indentation.
- [x] Auto-pair brackets/quotes and skip over matching closers.
- [x] Configurable tab width, spaces/tabs mode and auto-pair setting.
- [x] Every command is one undo transaction; CRLF/LF and surrogate pairs are preserved.

**Acceptance:** each command is one predictable undo transaction.

## P6-04 — Multi-caret and richer selection

- [x] Replace single `Selection` ownership with an immutable selection set and stable caret ids.
- [x] Preserve primary caret identity through add/remove and editing.
- [x] Add caret above/below using the renderer's visual x when available.
- [x] Select next occurrence with IntelliJ-style word-first behaviour and non-overlapping matches.
- [x] Apply multi-caret typing/deletion/paste/indent as one batch and one undo entry.
- [x] Normalize surrogate boundaries, duplicate carets and overlapping selections.
- [x] Shared document undo across split views with origin-view selection restoration.
- [ ] Rectangular selection: deferred. It requires a fully tested visual-column model with tabs, CJK
  and IME; ordinary multi-caret editing is complete.

**Acceptance:** multi-caret edits are deterministic and undo as one user operation.

## P6-05 — Folding and editor decorations

- [x] Add stable fold-region and per-view folding state.
- [x] Fold/unfold, collapse all, expand all.
- [x] Gutter fold markers with usable hit targets.
- [x] Bracket matching from lexical punctuation, ignoring strings/comments.
- [x] Generic immutable decoration model for search, active match and bracket match.
- [x] Search match decorations and active-match highlight.
- [ ] Overview ruler/error stripe: deferred. No diagnostic provider exists before P8, and an extra
  ruler was not added without real markers.
- [x] Existing P5 path breadcrumbs remain; no duplicate breadcrumb bar.

**Acceptance:** decorations are supplied by editor state, not calculated inside drawing code.

## P6-06 — Find and Replace in the current file

- [x] Inline Find/Replace bar inside the editor viewport.
- [x] Case-sensitive and Unicode-aware whole-word options.
- [x] Next/previous navigation with wrap.
- [x] Replace current.
- [x] Replace All as one atomic edit and one undo transaction.
- [x] Search/active-match decorations; active matches inside folds expand the fold.
- [x] Action ids, localized labels and verified IntelliJ-style shortcuts (`Ctrl+F`, `Ctrl+R`,
  `F3`, `Shift+F3`).
- [x] Unicode, CJK, emoji, CRLF and empty-document tests.

**Acceptance:** search works with Unicode and does not corrupt document offsets.

## P6-07 — Editor settings

- [x] Tab width.
- [x] Indentation mode (spaces/tabs).
- [x] Line numbers.
- [x] Show whitespace (none/trailing/all).
- [x] Auto-pair setting.
- [x] Current-line highlight.
- [ ] Font size: not exposed. Minecraft's `Font` has no safe runtime size API; faking it by changing
  line height would break glyph, caret and hit-test geometry.
- [ ] Soft wrap: not exposed. It requires one visual-row model shared by draw, hit testing, caret,
  IME and vertical navigation; this phase does not ship a misleading toggle.
- [x] Whole-workbench IDE zoom: default 50%, adjustable 50–200% in 10% steps, persisted in schema
  version 4 with version-2/3 compatibility.
- [x] Settings persist through schema version 4 with backward compatibility and live application to
  all open editor views.

**Acceptance:** settings persist and do not require restarting the world.

## P6-08 — Editor performance and input gate

- [x] 1k/10k/50k-line editing, batch-edit and search tests.
- [x] Visible-row rendering; bounded layout and token caches; no document-wide lexing in the draw
  callback.
- [x] Automatic whole-document fold-structure refresh disabled above 20,000 lines and hard-capped at
  50,000.
- [x] Search results recomputed after mutation; no async result can overwrite newer state.
- [x] Unit coverage for CJK, surrogate pairs, CRLF, tabs and multi-caret edits.
- [ ] Manual in-game CJK IME, clipboard, GUI-scale and both-Loader visual checks: outstanding in
  this environment (no graphical client session was used). See the verification note.

**P6 exit gate:** the automated editor, build and architecture gates pass. Manual in-game checks
remain required before declaring the phase fully exited.

## P6-09 — Final review and phase exit

- [x] Reviewed the diff for scope creep and duplicated command/action logic.
- [x] Reviewed module boundaries: core/language/application/presentation/common remain acyclic and
  pure-JVM modules contain no Minecraft types.
- [x] Updated `DESIGN.md`, ADR-0005/0008/0009/0012/0013, added ADR-0014 and updated the ADR index.
- [x] Updated `docs/REFERENCES.md` with the verified IntelliJ keymap source.
- [x] Updated P7-01 to expand the language module introduced in P6.
- [x] Ran `./gradlew test`, `./gradlew checkArchitecture`, both Loader builds and `./gradlew build`.
- [ ] Complete the remaining in-game CJK IME, clipboard, split-view and narrow-width checks before
  marking P6 fully exited.

## P6 verification note

Automated commands:

- `./gradlew test`
- `./gradlew checkArchitecture`
- `./gradlew :26.1.2-fabric:build`
- `./gradlew :26.1.2-neoforge:build`
- `./gradlew build`

Final automated result: 245 tests pass (core 100, language 22, application 12, presentation 80,
common 31), `checkArchitecture` passes, and both Loader builds pass.

Benchmark fixtures are deterministic operation tests rather than wall-clock assertions:
10,000-line multi-caret edit/undo, 50,000-line batch edit/undo, 10,000 search matches, 10,000
mcfunction lines tokenized, 5,000 JSON lines tokenized and a 5,000-key JSON structure analyzed.

Fabric 26.1.2 client manual checks performed:

- Launched the real client, entered the existing test world and opened DataBench with F8.
- Opened `tick.mcfunction` and `pack.mcmeta` through Search Everywhere.
- Verified command/argument coloring, JSON property/string/number coloring, `.mcmeta` JSON
  detection, line numbers, current-line highlight, gutter fold markers and bracket-pair highlight.
- Opened inline Find with Ctrl+F, typed a query, saw match count/active match and case/whole-word
  toggles; opened Replace with Ctrl+R and inspected the replacement controls.
- Duplicated a line with Ctrl+D and restored it with Ctrl+Z.
- Verified the status bar line/column/language/dirty state and the absence of a bottom tool-window
  icon strip at both the 854x480 and large-window layouts.
- Confirmed the editor remains the central work area when the window is resized.
- Verified the whole-workbench 50% IDE zoom: the layout fills the physical window while rendering at
  half density, with editor content, gutter and chrome scaled together.
- Fixed tooltip anchoring under zoom by converting logical tooltip coordinates back to physical
  coordinates; the final tooltip position is pending a short interactive re-check.

NeoForge 26.1.2.130 client smoke: launched to the main menu with the mod and Kotlin for Forge
loaded. The editor screen was not opened in the NeoForge client during this pass.

Still unverified interactively: CJK IME composition/cancel/commit, clipboard with multiple carets,
in-game split-view undo behaviour (covered by presentation tests), fold collapse through the
shortcut in the test window, narrow-width clipping below the tested sizes, and clicking through the
new Appearance zoom row.

# P7 — Language Engine and Project Index

**Objective:** Build the semantic foundation required for real IntelliJ-style code intelligence.

Status: P7 implementation is present in the working tree. Automated gates pass. In-game adapter and
runtime capture smoke checks remain outstanding, so P7 is not marked product-complete.

## P7-00 — Baseline and design note

- [x] Audit the P6 document, editor, workspace and language implementation.
- [x] Record the baseline test failure (`McFunctionLexerTest.fullLineCommentsOnly`) and fix the
  indented-comment lexer branch.
- [x] Record the baseline failure, parser/index decisions and Brigadier/Codec thread strategy in
  `DESIGN.md` and ADR-0015.

## P7-01 — Expand the pure-JVM language module

- [x] Keep the P6 lexical API and add parser/index API types.
- [x] Keep `LanguageId`, file-type detection and `MinecraftVersionProfile.CURRENT_26_1_2`.
- [x] Add immutable analysis request/stamp/result models.
- [x] Add source-range, document-version, workspace-generation and runtime-generation contracts.
- [x] Add bounded parse-cache and cancellation contracts.
- [x] Extend `checkArchitecture` for language/application/presentation dependency and import rules.

**Acceptance:** the module compiles and tests without Minecraft, Fabric, NeoForge, Architectury,
application, presentation, common or `java.nio.file` imports. `checkArchitecture` passes.

## P7-02 — Build the parser framework

- [x] Define parser interfaces and typed per-language syntax results.
- [x] Define recoverable parse issues and maximum depth/input guards.
- [x] Define a cache keyed by document version, content hash, language/resource type and profile.
- [x] Define cancellation and stale-result behavior.
- [x] Add malformed-input and range-invariant tests.
- [x] Add a deterministic parser test corpus (JSON and mcfunction fixtures are inline test data).

**Acceptance:** an incomplete document produces a recoverable parse result instead of throwing or
blocking the editor.

## P7-03 — Implement MCFunction language structure

- [x] Parse blank, comment, command, macro and dynamic lines with exact source ranges.
- [x] Preserve LF, CRLF and isolated CR line boundaries.
- [x] Add the Brigadier command-analysis application port and pure DTOs.
- [x] Add the common Minecraft Brigadier adapter using the function-compilation permission context.
- [x] Map Brigadier reader/node/argument ranges to relative and absolute UTF-16 ranges.
- [x] Extract function calls, nested command-context function calls and function-tag references.
- [x] Extract scoreboard objective declarations/references only from proven argument roles.
- [x] Add valid, invalid, incomplete, macro, Unicode and repeated-argument fixtures.
- [x] Both Loader cells compile the adapter.
- [ ] Integrated-world Brigadier smoke test (requires launching a client/world; not performed here).
- [ ] Live measurement of server-thread command batch tick cost (bounded to 128 lines/batch and
  5,000 lines/document, but not measured in-game).

**Acceptance:** parser errors point to correct source ranges and no live server state is accessed
from a worker. The adapter compiles for both Loaders; runtime smoke verification is outstanding.

## P7-04 — Implement JSON CST

- [x] Parse object, array, property/key, string, number, boolean, null, error and missing nodes.
- [x] Preserve duplicate keys and source order.
- [x] Recover from incomplete braces, strings, commas, colons and values.
- [x] Provide RFC 6901 JSON path lookup and source-range mapping.
- [x] Add Unicode, CJK/emoji, CRLF, duplicate-key and malformed-input fixtures.
- [x] Add depth/input limits and deterministic output tests.

**Acceptance:** JSON analysis can identify the relevant key/value range without ad hoc string
searches.

## P7-05 — Add schema infrastructure

- [x] Define object, array, primitive, enum, union, reference, any and constraint schema nodes.
- [x] Define required/optional properties, array/string/number constraints and typed resource refs.
- [x] Define version availability through the existing `MinecraftVersionProfile`.
- [x] Define documentation, examples and provenance metadata.
- [x] Add schema validation with conservative missing-required insertion points.
- [x] Add schema fixture tests and duplicate-key/union behavior.
- [x] Record authored-source and license provenance for the initial schemas.

**Acceptance:** one schema drives validation and exposes property/enum/reference metadata for P8;
unknown resource types remain unsupported rather than permissive.

## P7-06 — Add initial 26.1.2 resource schemas

Supported allowlist:

1. `pack.mcmeta`
2. Function tags
3. Functions and function references (functions are `.mcfunction`; not a JSON schema)
4. Advancements
5. Recipes
6. Loot tables
7. Predicates
8. Item modifiers

- [x] Verify the singular 26.1.2 resource-folder mapping in `VersionedResourceLayout`.
- [x] Add `pack.mcmeta` structural schema without duplicating `PackScanner` runtime Codec behavior.
- [x] Add function-tag schema with typed function/tag entries.
- [x] Add advancement schema with typed parent and rewards references.
- [x] Add recipe, loot-table, predicate and item-modifier schemas at the verified structural depth.
- [x] Add the common `MinecraftCodecValidationAdapter` for advancement, recipe and loot table.
- [x] Add positive/negative fixtures for every advertised type.
- [x] Document open serializer/pool payloads and the no-fabricated-range Codec policy.

**Acceptance:** every advertised type has fixtures and a verified structural source. Deeper payload
semantics remain explicitly unsupported.

## P7-07 — Build the semantic model and project index

- [x] Define typed `ResourceId`, `SymbolId`, `SymbolKind`, `SymbolDeclaration`, `SymbolReference`
  and
  `ReferenceResolution`.
- [x] Index packs, namespaces, files and path-derived resource identities.
- [x] Index function declarations and Brigadier-proven function calls.
- [x] Index function tags and tag entries/references.
- [x] Index known JSON resource references from schema-declared paths.
- [x] Add scoreboard objective symbols only for proven command roles.
- [x] Model pack scope, duplicate declarations and optional runtime pack order.
- [x] Implement file-level incremental replacement, removal and workspace invalidation.
- [x] Test open-unsaved precedence, stale document/workspace rejection and rebuild equivalence.
- [x] Keep the index in memory; no persisted disk index in P7.

**Acceptance:** editing one file replaces only that contribution. Full rebuild and incremental
updates produce equivalent snapshots. Pack identity and duplicates are preserved.

## P7-08 — Add runtime data snapshots

- [x] Define immutable registry/tag, enabled-pack and command-tree snapshot DTOs.
- [x] Define the `RuntimeLanguageDataPort` application boundary.
- [x] Capture the declared registry allowlist on the integrated server thread.
- [x] Include Minecraft version, data-pack format and snapshot generation.
- [x] Capture selected data-pack IDs/order and root command metadata.
- [x] Define invalidation on world/workspace shutdown.
- [x] Add pure-JVM snapshot immutability/order tests and fake providers.
- [ ] Integrated-world runtime capture smoke test (requires launching a client/world).

**Acceptance:** language code consumes immutable data with no live Minecraft object references. The
adapter compiles for both Loaders; runtime smoke verification is outstanding.

## P7-09 — Application orchestration and incremental analysis lifecycle

- [x] Add `AnalyzeDocument`, `UpdateIndexedDocument`, `LanguageAnalysisCoordinator`,
  `ScanProjectFiles` and `RefreshProjectIndex`.
- [x] Give `WorkspaceHandle` a separate bounded analysis executor with explicit shutdown.
- [x] Keep file I/O and language analysis on separate executors.
- [x] Coalesce superseded requests per document and cancel obsolete work.
- [x] Reject stale document/workspace/runtime results before publication.
- [x] Merge open unsaved documents through presentation lifecycle events.
- [x] Re-index disk content when a document closes.
- [x] Marshal only immutable document snapshots/results to presentation.
- [x] Test per-file failure isolation and bounded-executor rejection.

**Acceptance:** no parser/index task blocks the client thread; stale results never update the
current workspace; one failing file does not abort the full index.

## P7-10 — Verification and phase exit

- [x] `./gradlew test` passes (core, language, application, presentation, common).
- [x] `./gradlew checkArchitecture` passes.
- [x] `./gradlew :26.1.2-fabric:build` passes.
- [x] `./gradlew :26.1.2-neoforge:build` passes.
- [x] `./gradlew build` passes.
- [x] `DESIGN.md`, `PLAN.md`, ADR-0008, ADR-0009, ADR-0015, `docs/REFERENCES.md` updated.
- [ ] Launch both Loader clients and verify an integrated world.
- [ ] Verify runtime registry/pack capture and Brigadier/Codec adapters in-game.
- [ ] Verify representative `.mcfunction`, function tag, `pack.mcmeta` and supported JSON resources
  with the real dispatcher.
- [ ] Verify indexing with multiple packs and a read-only ZIP pack interactively.
- [ ] Verify stale-result behavior under rapid edits and world changes interactively.
- [ ] Record in-game performance observations (command batch tick cost, full index time).

**Exit gate:** automated gates pass. The in-game checks above remain outstanding; P7 must not be
reported as product-complete until they are performed.

### P7 verification log (2026-12-09)

| Command                            | Result                                     |
|------------------------------------|--------------------------------------------|
| `./gradlew test`                   | 343 tests, 0 failures, 0 errors, 0 skipped |
| `./gradlew checkArchitecture`      | Passed                                     |
| `./gradlew :26.1.2-fabric:build`   | Passed                                     |
| `./gradlew :26.1.2-neoforge:build` | Passed                                     |
| `./gradlew build`                  | Passed                                     |

The graphical client was not launched. Consequently there is no integrated-world evidence for
Brigadier parsing, runtime registry/pack capture, Codec validation, or in-game indexing performance.
Those items are intentionally left unchecked above.

## P7 handoff

P8 can consume `DocumentAnalysis`, `ParseIssue`, `SchemaViolation`, `SchemaRegistry` and
`IndexSnapshot.declarations`/`referencesByFile`. P9 can consume typed declarations/references,
`ReferenceResolution`, `IndexSnapshot.namespaces`/`packs` and `ProjectIndex` updates. P7 does not
ship completion UI, diagnostics UI, hover, Go to Definition, Find Usages or refactorings.

# P8 — IntelliSense and Diagnostics

**Objective:** Deliver the first substantial IDE intelligence layer.

## P8-01 — Completion provider framework

- [ ] Define provider registration and context.
- [ ] Define completion item kind, detail, docs, sort priority, and replacement range.
- [ ] Define provider cancellation.
- [ ] Merge provider results deterministically.
- [ ] Add completion ranking tests.

## P8-02 — MCFunction command completion

- [ ] Basic command completion.
- [ ] Argument completion from Brigadier.
- [ ] Context-sensitive suggestions.
- [ ] Function permission-level context.
- [ ] Resource and tag suggestions.
- [ ] Completion popup navigation and commit behavior.
- [ ] Documentation/detail display.

**Acceptance:** suggestions match the current command context and do not show a stale result after
the caret moves.

## P8-03 — Semantic completion

- [ ] Complete workspace function IDs.
- [ ] Complete tags.
- [ ] Complete namespace and resource paths.
- [ ] Complete scoreboard objectives and supported symbols.
- [ ] Distinguish resource types.
- [ ] Include modded registry entries when present in the runtime snapshot.

## P8-04 — JSON schema completion

- [ ] Complete property names.
- [ ] Complete enum values.
- [ ] Complete nested objects.
- [ ] Offer required fields.
- [ ] Complete typed resource references.
- [ ] Respect version and current resource type.
- [ ] Include concise schema documentation.

## P8-05 — Automatic and Smart Completion

- [ ] Add trigger characters.
- [ ] Add configurable auto-popup delay.
- [ ] Add Basic Completion.
- [ ] Add Smart Completion.
- [ ] Add completion item filtering.
- [ ] Add Tab/Enter commit rules.
- [ ] Add cancellation and stale request rejection.

**Acceptance:** manual completion remains available even when auto-popup is disabled.

## P8-06 — Diagnostics engine

- [ ] Define diagnostic IDs and severity.
- [ ] Publish per-document diagnostics.
- [ ] Publish project-level diagnostics.
- [ ] Add source/version tracking.
- [ ] Add related locations.
- [ ] Add suppression/configuration model.
- [ ] Update Problems tool window.
- [ ] Add next/previous problem navigation.

## P8-07 — Initial inspections

- [ ] Invalid command syntax.
- [ ] Unresolved function references.
- [ ] Unresolved known resource IDs.
- [ ] Invalid JSON.
- [ ] Schema type/required-field errors.
- [ ] Invalid pack metadata.
- [ ] Version compatibility checks.
- [ ] Basic unused-function warning when resolution is complete enough.

**Acceptance:** every inspection has stable test fixtures and a stable diagnostic code.

## P8-08 — Hover and parameter information

- [ ] Command usage documentation.
- [ ] Function declaration information.
- [ ] Resource ID type/details.
- [ ] JSON field documentation.
- [ ] Registry entry documentation.
- [ ] Parameter/argument information where the language context supports it.

## P8-09 — Syntax and semantic highlighting

- [ ] Use lexer tokens for syntax colors.
- [ ] Use resolved references for semantic colors.
- [ ] Distinguish unresolved references.
- [ ] Keep highlighting incremental.
- [ ] Ensure diagnostics and highlighting share the same source ranges.

**P8 exit gate:** users can write common `.mcfunction` and supported JSON resources with
context-aware completion, useful diagnostics, and hover information.

---

# P9 — Navigation and Refactoring

**Objective:** Make DataBench understand and safely change relationships across files.

## P9-01 — Reference resolver

- [ ] Resolve function declarations and calls.
- [ ] Resolve function tags.
- [ ] Resolve supported JSON references.
- [ ] Resolve namespace/resource identifiers by type.
- [ ] Track unresolved and ambiguous references separately.
- [ ] Add resolver fixtures.

## P9-02 — Go to Definition

- [ ] Navigate from a function call to its file.
- [ ] Navigate from a tag entry to its resource.
- [ ] Navigate from supported JSON references to target resources.
- [ ] Support multiple candidate definitions where ambiguity exists.

**Acceptance:** navigation is semantic and uses the index, not global text search.

## P9-03 — Find Usages

- [ ] Find resolved references.
- [ ] Group results by file and reference kind.
- [ ] Navigate to exact ranges.
- [ ] Show unresolved textual candidates separately.
- [ ] Add result preview and refresh after edits.

## P9-04 — Rename Function

- [ ] Rename declaration.
- [ ] Rename file path.
- [ ] Update resolved function references.
- [ ] Update function tag references.
- [ ] Validate the new resource ID/path.
- [ ] Preview affected files.
- [ ] Apply via WorkspaceEdit.

**Acceptance:** no unrelated string is modified; all resolved usages update; ambiguous matches are
shown separately.

## P9-05 — Rename Namespace

- [ ] Validate namespace identifier.
- [ ] Plan directory moves.
- [ ] Update resolved references across supported languages.
- [ ] Detect target collisions.
- [ ] Preview and apply transactionally.

## P9-06 — Move Function / Resource

- [ ] Move the file within a pack.
- [ ] Preserve namespace/resource ID rules.
- [ ] Update resolved references.
- [ ] Detect collisions and read-only sources.
- [ ] Preview all edits.

## P9-07 — Safe Delete

- [ ] Find resolved usages.
- [ ] Warn or block when usages remain.
- [ ] Show possible textual/dynamic references.
- [ ] Require confirmation.
- [ ] Back up the deleted file.
- [ ] Re-index after success.

## P9-08 — Extract Function

- [ ] Accept a valid selection of complete command lines.
- [ ] Validate the destination namespace/path.
- [ ] Create a new `.mcfunction`.
- [ ] Replace the selected lines with a function call.
- [ ] Preserve line endings and indentation.
- [ ] Preview both files.
- [ ] Apply as one WorkspaceEdit.
- [ ] Reject or warn when selection semantics cannot be preserved.

## P9-09 — Refactoring preview and transaction engine

- [ ] Define WorkspaceEdit operations for text and files.
- [ ] Verify document versions and file stamps.
- [ ] Apply edits in descending source-offset order.
- [ ] Back up affected files.
- [ ] Detect partial failures.
- [ ] Roll back where possible.
- [ ] Re-index only after success.

## P9-10 — Function call hierarchy

- [ ] Build call graph from resolved function calls.
- [ ] Show callers and callees.
- [ ] Navigate to call sites.
- [ ] Mark unresolved/dynamic calls.

**P9 exit gate:** Rename Function, Move Function, Find Usages, and Extract Function are safe,
previewable, and covered by multi-file tests.

---

# P10 — Inspections, Quick Fixes, and Advanced IDE Features

**Objective:** Complete the familiar JetBrains-style code-quality and editing workflow.

## P10-01 — Code Action / Intention framework

- [ ] Define action providers by diagnostic, syntax context, and semantic context.
- [ ] Bind the context-action popup to `Alt+Enter`.
- [ ] Rank and group actions.
- [ ] Show preview where an action changes multiple lines/files.
- [ ] Keep actions cancellable and version-aware.

## P10-02 — Initial Quick Fixes

Prioritize fixes with unambiguous semantics:

- Create missing function file.
- Create missing tag file.
- Add a required JSON field with a schema-derived default.
- Correct a known resource namespace when only one candidate is valid.
- Remove an invalid field only with preview.
- Replace a deprecated/invalid known command form when the target version mapping is exact.

Never auto-fix a value when multiple semantically different choices exist.

## P10-03 — Formatting

- [ ] JSON formatter with configurable indentation.
- [ ] Preserve semantic values and valid source encoding.
- [ ] `.mcfunction` indentation/blank-line rules that do not rewrite command content.
- [ ] Format selection and format file.
- [ ] Formatting is one undo transaction.
- [ ] Formatter tests use golden input/output fixtures.

## P10-04 — Templates and snippets

- [ ] New file templates for common data pack resources.
- [ ] New function template.
- [ ] Function tag template.
- [ ] Advancement/recipe/loot table templates for supported schemas.
- [ ] Live templates for repeated command patterns.
- [ ] User-defined templates later.

## P10-05 — Structure tool window

- [ ] Show function sections and known labels.
- [ ] Show JSON object/array outline.
- [ ] Show declarations and semantic symbols.
- [ ] Navigate to selected element.
- [ ] Update incrementally.

## P10-06 — Search Everywhere integration

Search categories:

- Files.
- Functions/symbols.
- Resource IDs.
- Actions.
- Recent files.
- Data pack resources.
- Registry entries when runtime data is available.

Add filters and result grouping. Do not make Search Everywhere a second implementation of Project
search.

## P10-07 — Additional editor/IDE affordances

Prioritize based on real user value:

- TODO and FIXME search.
- Bookmarks.
- Recent locations.
- Expand/shrink selection.
- Surround/insert templates.
- Code folding controls.
- Inlay hints for useful Minecraft context.
- Documentation view.
- Resource preview where the resource has a useful structured representation.

## P10-08 — Modded resource awareness

- [ ] Add modded registry entries to completion.
- [ ] Show source mod/namespace in detail.
- [ ] Distinguish vanilla, modded, and workspace-defined values.
- [ ] Handle registry changes after reload.
- [ ] Avoid hard-coded assumptions about all registry names.

**P10 exit gate:** DataBench has a coherent IDE loop for completion, diagnostics, context actions,
formatting, structure, and semantic navigation.

---

# P11 — Runtime Development Workflow

**Objective:** Deliver the main advantage of an in-game IDE: edit, validate, reload, and inspect
results without leaving the game.

## P11-01 — Define runtime port and context model

- [ ] Define immutable `RuntimeContextSnapshot`.
- [ ] Define `ValidationResult`, `ReloadResult`, and `FunctionExecutionResult`.
- [ ] Keep all server objects behind the Minecraft runtime adapter.
- [ ] Add fake runtime adapters for tests.
- [ ] Define workspace generation and server lifecycle checks.

## P11-02 — Save All before runtime operations

- [ ] Ensure Validate and Reload can request Save All.
- [ ] Show dirty documents before starting.
- [ ] Do not silently skip failed/conflicted documents.
- [ ] Let the user choose whether to validate only saved content or cancel.
- [ ] Keep all documents open after reload.

## P11-03 — Validate Data Pack

- [ ] Validate pack metadata.
- [ ] Run static inspections.
- [ ] Run available runtime Codec validation.
- [ ] Validate resource references.
- [ ] Report pack-specific errors.
- [ ] Link results to source files.
- [ ] Distinguish static warnings from runtime failures.

## P11-04 — Reload Data Packs

- [ ] Add `databench.datapack.reload`.
- [ ] Trigger the supported server reload path on the server thread.
- [ ] Show progress in Run/Reload.
- [ ] Capture success/failure.
- [ ] Keep output and diagnostics.
- [ ] Refresh runtime snapshots and indexes after success.
- [ ] Handle world/server shutdown during reload.
- [ ] Never reuse the Revert File action for server reload.

## P11-05 — Run Function

- [ ] Select a function from the editor or Project tool window.
- [ ] Execute through the server-side command/function mechanism.
- [ ] Use an explicit execution context and permission model.
- [ ] Display result/output.
- [ ] Navigate to known source errors where possible.
- [ ] Do not execute arbitrary text without validation and user intent.

## P11-06 — Data pack runtime panel

- [ ] Show discovered packs.
- [ ] Show enabled/disabled state.
- [ ] Show pack priority/order where the runtime API exposes it.
- [ ] Show compatibility information.
- [ ] Show last validation/reload result.
- [ ] Refresh after reload.

## P11-07 — Runtime diagnostics

- [ ] Convert supported reload/Codec errors to structured diagnostics.
- [ ] Map resource identifiers to files.
- [ ] Map field paths to JSON CST ranges when possible.
- [ ] Clearly label diagnostics with uncertain source locations.
- [ ] Keep raw output available.

**P11 exit gate:** A user can edit a pack, Save All, validate, reload, run a function, and inspect
failures entirely inside DataBench.

**First Full In-game IDE Release Gate:** P4–P11 are complete, both loaders pass, and the feature
matrix in `DESIGN.md` is satisfied for the declared supported language/resource types.

---

# P12 — Dedicated Server and Paper

**Objective:** Extend the existing workspace abstraction to remote server workspaces without leaking
client/server assumptions into the IDE.

This phase is intentionally after the local in-game IDE is reliable.

## P12-01 — Remote workspace ADR and threat model

- [ ] Define supported remote scenarios.
- [ ] Define player permissions and server-side authorization.
- [ ] Define file path restrictions.
- [ ] Define file-size and rate limits.
- [ ] Define audit logging.
- [ ] Define disconnect and partial-transfer behavior.
- [ ] Define protocol version negotiation.
- [ ] Record an ADR before implementation.

## P12-02 — Protocol module

**New module:** `modules/protocol`

- [ ] Define versioned request/response DTOs.
- [ ] Define request IDs.
- [ ] Define capability negotiation.
- [ ] Define structured errors.
- [ ] Define file chunk metadata and checksums.
- [ ] Define optimistic concurrency stamps.
- [ ] Add serialization compatibility tests.

The protocol must contain logical workspace paths, never arbitrary server filesystem paths.

## P12-03 — Fabric and NeoForge server adapters

- [ ] Add server-side DataBench adapter for Fabric.
- [ ] Add server-side DataBench adapter for NeoForge.
- [ ] Reuse application/workspace use cases.
- [ ] Enforce permissions on the server.
- [ ] Restrict paths to approved data pack roots.
- [ ] Keep client-only UI out of dedicated-server classloading.
- [ ] Test with a dedicated server, not only an integrated server.

## P12-04 — Remote client workspace

- [ ] Implement remote `WorkspacePort`.
- [ ] Add handshake/capability state.
- [ ] Add read/list/write operations.
- [ ] Add chunked transfer.
- [ ] Add checksum verification.
- [ ] Add conflict detection.
- [ ] Add disconnect cancellation.
- [ ] Clearly distinguish local and remote workspace in the UI.

## P12-05 — Remote security and reliability

- [ ] Reject path traversal.
- [ ] Reject symlink escape.
- [ ] Enforce server permissions for every request.
- [ ] Enforce file-size and rate limits.
- [ ] Audit file changes and reload requests.
- [ ] Use atomic writes and backups.
- [ ] Verify sender identity.
- [ ] Test malformed and replayed requests.

## P12-06 — Paper Companion Plugin

**Future module:** `platform/paper`

- [ ] Keep Paper independent of Fabric/NeoForge client code.
- [ ] Depend only on shared pure-JVM modules and protocol.
- [ ] Implement server-side workspace access.
- [ ] Implement permission checks.
- [ ] Implement data pack listing and supported reload operations through Paper APIs.
- [ ] Implement Plugin Messaging channel registration.
- [ ] Support protocol handshake and version negotiation.
- [ ] Chunk large file transfers.
- [ ] Handle the fact that Plugin Messaging is carried through a connected player.
- [ ] Test with the targeted Paper 26.1.2 API.

Do not assume Plugin Messaging is an always-on TCP service. The server must authorize every
operation and must not trust client-supplied paths or permission claims.

**P12 exit gate:** Fabric, NeoForge, and Paper remote workspace operations are permission-checked,
versioned, bounded, auditable, and recoverable.

---

# P13 — Multi-version and External Tooling

**Objective:** Expand compatibility without allowing version-specific logic to leak through the
product.

## P13-01 — Add a second Minecraft version

- [ ] Select the next supported version explicitly.
- [ ] Verify Java, Loader, Kotlin runtime, Loom, and Gradle compatibility.
- [ ] Add a Stonecutter cell.
- [ ] Add a version profile.
- [ ] Add versioned command/schema fixtures.
- [ ] Isolate API differences in platform/version adapters.
- [ ] Run the complete language fixture suite for both versions.

Do not add a second version solely to prove Stonecutter works. Add it when its support matrix and
maintenance cost are understood.

## P13-02 — Versioned data update pipeline

- [ ] Record schema source and commit/version.
- [ ] Import generated vanilla data.
- [ ] Convert supported MCDoc definitions.
- [ ] Diff schema changes between Minecraft versions.
- [ ] Add tests for changed/removed resource types.
- [ ] Document unsupported or uncertain definitions.

## P13-03 — LSP adapter

- [ ] Keep internal language APIs independent of LSP.
- [ ] Add LSP4J only when external editor integration is approved.
- [ ] Map document lifecycle and source ranges.
- [ ] Expose diagnostics, completion, hover, definition, references, rename, formatting, and code
  actions.
- [ ] Add protocol compatibility tests.
- [ ] Keep Minecraft runtime data optional and capability-based.

## P13-04 — External project workflows

Evaluate and implement in priority order:

- Open/import local data pack folder.
- Import/export ZIP pack.
- Pack templates and examples.
- Optional CLI validation.
- Optional Git integration.

These features must reuse the same workspace and language APIs; do not create a second language
engine.

**P13 exit gate:** another Minecraft version or external client can reuse the same core language
model without copying feature implementations.

---

# P14 — Release Hardening and Maintenance

**Objective:** Make the IDE reliable, supportable, and maintainable.

## P14-01 — Performance and memory

- [ ] Benchmark large files and workspaces.
- [ ] Profile editor rendering.
- [ ] Profile parsing and indexing.
- [ ] Bound caches and background queues.
- [ ] Cancel stale jobs.
- [ ] Verify no unbounded thread creation.
- [ ] Verify workspace shutdown releases resources.

## P14-02 — Recovery and data safety

- [ ] Test backup creation and restore.
- [ ] Test interrupted writes.
- [ ] Test refactoring failure and rollback.
- [ ] Test external modification conflicts.
- [ ] Test world close while saving/indexing/reloading.
- [ ] Add a clear recovery path for unsaved documents.

## P14-03 — Cross-loader acceptance

Run the same scenario on Fabric and NeoForge:

1. Open world.
2. Open DataBench.
3. Create/open a pack.
4. Open and edit `.mcfunction`.
5. Open and edit supported JSON.
6. Completion.
7. Diagnostics.
8. Go to Definition.
9. Find Usages.
10. Rename Function.
11. Save All.
12. Validate.
13. Reload.
14. Run Function.
15. Close world while DataBench is open.

Record any loader-specific differences.

## P14-04 — UX acceptance

- [ ] Test all supported GUI scales.
- [ ] Test narrow and wide screens.
- [ ] Test keyboard-only workflow.
- [ ] Test IME and CJK.
- [ ] Test keymap conflicts.
- [ ] Test empty/loading/error/read-only states.
- [ ] Test tool-window restoration.
- [ ] Test all actions through Find Action.

## P14-05 — Documentation and release

- [ ] Update README to link to `DESIGN.md` and `PLAN.md`.
- [ ] Remove the old `ROADMAP.md` or leave only a short migration pointer; never maintain duplicate
  plans.
- [ ] Update ADR index.
- [ ] Document supported file/resource types.
- [ ] Document unsupported language features honestly.
- [ ] Document backup and conflict behavior.
- [ ] Document Fabric/NeoForge version matrix.
- [ ] Prepare release notes and known limitations.

**P14 exit gate:** reproducible builds, test matrix, user workflows, backup/recovery, and
documentation are complete.

---

## 2. Feature completeness matrix

Do not claim “IntelliJ-like IDE support” as a single checkbox. Track each feature family.

| Feature family                   | Required milestone |
|----------------------------------|--------------------|
| Project/workspace tool window    | P5                 |
| Dockable tool windows            | P5                 |
| Action System / Find Action      | P5                 |
| Search Everywhere                | P10                |
| Configurable keymap              | P5                 |
| Editor tabs and split            | P5                 |
| Syntax highlighting              | P6                 |
| Smart editing / multi-caret      | P6                 |
| Code folding                     | P6                 |
| Find/Replace                     | P6                 |
| MCFunction parser                | P7                 |
| JSON CST                         | P7                 |
| Versioned schemas                | P7                 |
| Project symbol index             | P7                 |
| Basic and Smart Completion       | P8                 |
| Context-aware command completion | P8                 |
| JSON schema completion           | P8                 |
| Hover/documentation              | P8                 |
| Diagnostics and Problems         | P8                 |
| Go to Definition                 | P9                 |
| Find Usages                      | P9                 |
| Rename Function                  | P9                 |
| Rename Namespace                 | P9                 |
| Move Function                    | P9                 |
| Safe Delete                      | P9                 |
| Extract Function                 | P9                 |
| Inspections                      | P8/P10             |
| Quick Fix / Intentions           | P10                |
| Formatter                        | P10                |
| Templates/snippets               | P10                |
| Structure view                   | P10                |
| Call hierarchy                   | P9                 |
| Save All                         | P4                 |
| Validate Pack                    | P11                |
| Reload Data Packs                | P11                |
| Run Function                     | P11                |
| Runtime registry awareness       | P7/P11             |
| Dedicated Server                 | P12                |
| Paper                            | P12                |
| Multi-version                    | P13                |
| External LSP                     | P13                |

---

## 3. Required test commands

The current repository root test task must be expanded as modules are introduced.

Expected command set after P4 module creation:

```bash
./gradlew :modules:core:test
./gradlew :modules:language:test
./gradlew :modules:application:test
./gradlew :modules:presentation:test
./gradlew :modules:common:test
./gradlew checkArchitecture
./gradlew :26.1.2-fabric:build
./gradlew :26.1.2-neoforge:build
./gradlew build
```

The root `build` task must depend on:

- All pure-JVM tests.
- Architecture checks.
- Fabric build.
- NeoForge build.

A local Agent must not report a task complete if the relevant build/test command was not run. If the
environment prevents a command from running, record the exact failure and leave the task blocked or
partially complete.

---

## 4. ADR policy

The current ADRs remain useful, but some were written before the actual implementation and need
review after P4.

Create/update an ADR for:

- Module topology after adding language/application/presentation.
- MVVM and state update model.
- Action System and keymap.
- Language parser and semantic model.
- Incremental indexing.
- WorkspaceEdit/refactoring transactions.
- Runtime snapshot/thread ownership.
- Architectury API adoption, if chosen.
- Remote protocol and Paper.
- Multi-version support.

Every ADR must include:

1. Status.
2. Context.
3. Decision.
4. Alternatives.
5. Consequences.
6. Verification plan.
7. Reassessment conditions.

Never silently change an Accepted ADR in code.

---

## 5. First implementation sequence

The next Agent session should not begin by redesigning the whole UI or adding completion.

Execute in this exact order:

1. P4-01 — Freeze and characterize the P3 baseline.
2. P4-02 — Fix modern 26.1.2 pack metadata and tests.
3. P4-03 — Correct Revert/Reload semantics and add Save All.
4. P4-04 — Introduce the Application layer and use cases.
5. P4-05 — Introduce Presentation and ViewModels.
6. P4-06 — Convert Screen/widgets into Views.
7. P4-07 — Enforce architecture rules.
8. P4-08 — Pass the dual-loader P4 gate.
9. Begin P5 workbench implementation.

Do not start P5 by adding decorative icons to the existing screen. Build the layout manager,
tool-window model, and action system first.

---

## 6. Final product bar

DataBench is not finished when it can open and save a `.mcfunction` file.

The first full in-game IDE release is complete only when a user can:

1. Open a world workspace.
2. Navigate packs and namespaces.
3. Edit `.mcfunction` and supported JSON resources comfortably.
4. Receive context-aware completion.
5. Understand syntax, semantic, schema, and compatibility diagnostics.
6. Navigate to definitions and find usages.
7. Rename and move supported symbols safely.
8. Extract a function with a preview.
9. Apply quick fixes and format supported files.
10. Save all documents.
11. Validate the data pack.
12. Reload the data pack in the current world.
13. Run a function and inspect results.
14. Perform the same workflow on Fabric and NeoForge.

A smaller feature set may be released as an intermediate development build, but it must not be
described as the finished DataBench IDE.

---

**Execution rule:** implement the next incomplete task in order, preserve the architecture contract,
and require evidence for every completion claim.
