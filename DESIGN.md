# DataBench — Product and Technical Design

> **Document:** `DESIGN.md`  
> **Status:** Product design and historical baseline.
> See [the current verification record](docs/audit/ACCEPTANCE.md).
> **Reviewed repository snapshot:** 2026-12-07  
> **Target baseline:** Minecraft Java 26.1.2, Fabric + NeoForge, Java 25, Kotlin 2.4.21  
> **Product reference:** JetBrains IDEs, especially IntelliJ IDEA, WebStorm, and Rider

---

## 0. How to use this document

This document defines what DataBench is, what a finished feature should feel like, and the
architecture that future implementation must follow.

It is not a list of optional ideas. It is the product and engineering design contract for all work
after P3.

1. Read this document before changing product behavior, UI structure, module boundaries, or language
   tooling.
2. Use `PLAN.md` for ordered implementation tasks and acceptance criteria.
3. Use the existing ADRs for decisions that remain valid. If a proposed change contradicts an
   accepted ADR, write or update an ADR before implementing it.
4. Do not invent a smaller interpretation of a feature. If a task says *Rename Function*, it means a
   semantic, cross-file refactoring with preview and safe application—not a text replacement.
5. Do not mark a feature complete because a button or popup exists. The underlying behavior, error
   handling, tests, and user workflow must all work.

P0–P3 are treated as delivered project history, as confirmed by the project owner. This design does
not ask the team to rebuild those phases. It does require preserving their useful foundations and
fixing defects discovered in the current implementation.

## 1. Product definition

### 1.1 Product statement

**DataBench is a full-featured, Minecraft-aware Data Pack IDE that runs inside the Minecraft
client.**

DataBench is intended to make Minecraft data pack development feel like working in a mature
JetBrains IDE, while taking advantage of the fact that the game and its runtime data are available
to the application.

It must understand more than text:

- Minecraft data pack structure and version metadata.
- `.mcfunction` command syntax and execution context.
- JSON resource types and their schemas.
- Resource locations, tags, functions, and cross-file references.
- The current Minecraft command tree.
- The current runtime registries and, where safely available, mod-provided registry entries.
- Data pack loading order, compatibility, validation, and reload results.

The product is not a file browser with an editor attached. The editor is the central work surface of
an IDE whose project model, language services, navigation, inspections, refactorings, and runtime
workflow are designed around Minecraft data packs.

### 1.2 Product goals

DataBench must provide the following end-to-end capabilities.

| Goal                   | Required outcome                                                                                       |
|------------------------|--------------------------------------------------------------------------------------------------------|
| IDE workbench          | A stable, navigable, keyboard-first workspace with editor tabs and tool windows                        |
| Project understanding  | Understand packs, namespaces, resources, tags, and workspace structure                                 |
| Intelligent editing    | Context-aware completion, syntax highlighting, formatting, folding, and editing assistance             |
| Semantic understanding | Resolve declarations and references across files and supported languages                               |
| Navigation             | Go to Definition, Find Usages, Structure, Search Everywhere, and call relationships                    |
| Refactoring            | Safe Rename, Move, Extract Function, Safe Delete, and multi-file edits                                 |
| Inspections            | Syntax, semantic, schema, compatibility, and project-level diagnostics                                 |
| Quick actions          | Context actions, quick fixes, intentions, and documentation                                            |
| Runtime integration    | Save All, validate, reload data packs, execute functions, and inspect results                          |
| Platform support       | One shared implementation for Fabric and NeoForge                                                      |
| Extensibility          | Leave clean boundaries for dedicated servers, Paper, more Minecraft versions, and external LSP clients |

### 1.3 What “JetBrains-like” means

JetBrains is a product and interaction reference, not merely a color palette.

DataBench should adopt the following recognizable IDE concepts:

- A persistent workbench rather than a sequence of unrelated screens.
- A central editor surrounded by tool windows.
- A Project tool window with a real project tree and context actions.
- Editor tabs, split editors, navigation breadcrumbs, and a meaningful status bar.
- A centralized Action System so menus, toolbar buttons, context menus, and shortcuts invoke the
  same actions.
- Search Everywhere and Find Action.
- A consistent keymap with discoverable shortcuts.
- Context-aware completion with ranked items, detail text, documentation, and replacement ranges.
- A Problems tool window connected to editor highlights and gutter markers.
- Inspections, intentions, quick fixes, and refactorings.
- Previewable, transactional multi-file refactoring.
- Background indexing and analysis that never blocks the editor.
- Consistent empty, loading, error, read-only, and progress states.

The goal is **comparable IDE workflows and engineering quality for the DataBench language domain**,
not full feature parity with every general-purpose IntelliJ IDEA language plugin.

### 1.4 Non-goals

Unless a later product decision explicitly changes scope, DataBench is not intended to become:

- A general-purpose Kotlin, Java, C#, or JavaScript IDE.
- A replacement for IntelliJ IDEA as a general software development environment.
- A direct embedding of the IntelliJ Platform UI inside Minecraft.
- A general-purpose operating-system file manager.
- A full Minecraft world editor.
- A first-release remote server administration suite.
- A promise of support for every Minecraft version at launch.
- A debugger with arbitrary JVM breakpoints.

The project now includes optional remote editing, a Paper companion, stdio LSP and a 26.2 build
profile. See [the implementation plan](PLAN.md) for the verification status. Advanced NBT/SNBT
support and in-game Git operations remain outside the first stable release.

## 2. Historical P3 repository audit

### 2.1 Audited baseline

The supplied repository snapshot contains:

- `modules/core`
- `modules/common`
- Fabric and NeoForge platform source trees
- Two Stonecutter cells for Minecraft 26.1.2
- Existing ADRs, tests, and a P3 roadmap

The snapshot contains approximately 5,983 lines of main Kotlin source, 51 main Kotlin files, and 18
Kotlin test files.

Pinned build baseline in the supplied repository:

| Component                  |            Current pin |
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

Do not combine the IDE architecture refactor with an unrelated dependency upgrade. Keep this
baseline until a separate compatibility check proves that a change is safe on both loaders.

Kotlin 2.4.21 is documented as fully supported through Gradle 9.7.0. The repository's current
Gradle/Kotlin pairing is therefore a deliberate baseline, not a reason to upgrade during the UI
refactor.

### 2.2 Existing work worth preserving

The following implementation is useful and should be retained unless a concrete defect is
demonstrated:

**Document and editor foundation**

- `core/document/EditorDocument`
- `core/document/GapBuffer`
- `core/document/LineIndex`
- `core/document/TextRange`
- `core/document/TextBoundaries`
- `core/document/UndoManager`
- `core/editor/EditorController`
- UTF-16 offset handling and half-open text ranges
- Clipboard and IME adapter boundaries

**Workspace and file safety**

- `WorkspacePath` and `WorkspacePathRules`
- `PathPolicy`
- `VersionGuard`
- `WorkspaceBackend`
- `LocalWorkspaceBackend`
- `AtomicFileWriter`
- `BackupManager`
- `ZipPackReader`
- `ProjectTreeModel`
- Integrated-server workspace resolution
- Read-only ZIP pack behavior
- File-stamp conflict detection and backups

**Platform/build foundation**

- The shared `common` source set
- Separate Fabric and NeoForge entrypoints
- Stonecutter loader cells
- Existing dual-loader build configuration
- Existing pure-JVM tests
- Existing architecture-check task

Do not replace these systems with ad hoc alternatives just to make a new design appear cleaner.

### 2.3 Problems confirmed in the current implementation

The following observations come from the supplied source snapshot.

| Area                      | Current state                                                                                           | Required direction                                                               |
|---------------------------|---------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------|
| `DataBenchScreen.kt`      | 517 lines; layout, workflow, business decisions, and error handling are mixed                           | Thin Screen/View backed by ViewModels and use cases                              |
| `WorkspaceSession.kt`     | 408 lines; tabs, workspace operations, dirty state, templates, and asynchronous orchestration are mixed | Split application use cases, presentation state, and domain models               |
| `CodeEditorWidget.kt`     | 493 lines; rendering and input directly operate on editor session state                                 | Separate editor presentation, rendering, input, and language decorations         |
| `ProjectTree`             | Directly reads and mutates `WorkspaceSession`                                                           | Bind to immutable view state and dispatch intents                                |
| `TabStrip`                | Directly operates on `WorkspaceSession`                                                                 | Bind to editor/workbench state and actions                                       |
| Screen lifecycle          | Several actions recreate `DataBenchScreen`                                                              | Keep one workbench screen alive; update state without rebuilding the application |
| Editor rendering          | Visible text is rendered with one text color                                                            | Add lexer/parser-backed syntax highlighting and semantic decorations             |
| Editor model              | Single selection/caret                                                                                  | Plan multi-caret, richer selection, and editor features                          |
| Language tooling          | No independent language-engine package/module exists                                                    | Build a real language engine and project index                                   |
| Save                      | `saveActive()` saves only the active tab                                                                | Add Save All and transactional workspace edits                                   |
| Reload label              | The current `reloadActive()` re-reads a file from disk and can discard edits                            | Rename it to Revert/Reload File; create a separate Reload Data Packs action      |
| Project tree              | Fixed-width, basic tree                                                                                 | Dockable/resizable Project tool window with filtering and context actions        |
| Tool windows              | No IDE tool-window framework                                                                            | Add Project, Structure, Problems, Run/Reload, Output, and other tool windows     |
| Action model              | Buttons call screen methods directly                                                                    | Central action registry and dispatcher                                           |
| Presentation architecture | No explicit ViewModel layer                                                                             | MVVM with unidirectional state flow                                              |
| Architecture checks       | Current checks cover selected imports and Gradle project dependencies                                   | Enforce the complete module and package dependency contract                      |

The screenshot is consistent with this audit: the current screen resembles a basic file
manager/editor, not a mature IDE workbench.

### 2.4 Confirmed Minecraft 26.1 metadata defect

The current `PackScanner.readMetadata()` requires `pack.pack_format`. The current `WorkspaceSession`
pack metadata template also emits `pack_format` only. The existing `PackScannerTest` fixtures use
that old field, so they do not exercise the modern metadata shape.

Modern data pack metadata uses `min_format` and `max_format` from the 1.21.9 format transition
onward. Minecraft 26.1.2 uses data pack format `101.1`.

Required behavior:

- Read modern `min_format` and `max_format`.
- Preserve legacy metadata support for older formats when a future version profile requires it.
- Do not encode minor versions as decimal JSON numbers.
- For a 26.1.2-only template, represent the exact version as `[101, 1]` for both minimum and
  maximum.
- Handle `description` as a text component, not only a JSON primitive string.
- Prefer the game's own metadata interpretation where the public API allows it; otherwise use a
  tested version-aware parser.
- Add directory-pack and ZIP-pack tests using modern metadata.

This defect must be fixed before relying on the Project tool window as the authoritative list of
available packs.

### 2.5 Architectury API status

The repository uses Architectury Loom and the Architectury Gradle plugin. It does **not** currently
declare the Architectury API runtime artifacts or call `dev.architectury` runtime APIs.

That is not automatically a defect. Loom and the Architectury API are separate products.

Decision:

- Do not add Architectury API merely to satisfy a naming expectation.
- Keep the current shared source-set design while it remains simple and reliable.
- Re-evaluate Architectury API when shared cross-loader events, networking, or other supported
  runtime abstractions materially reduce duplicated code.
- If adopted, add it through an explicit ADR and test Fabric and NeoForge behavior.

### 2.6 Verification limitation

The supplied ZIP does not include Git history. The review environment also could not download the
Gradle distribution because DNS resolution for `services.gradle.org` failed. This document therefore
records a source-level audit, not a successful local build.

The project owner or local Agent must run the repository's actual Gradle verification after applying
changes. Do not claim that the current snapshot passes a build based on this review.

## 3. Product workflows

DataBench features must be designed around complete user workflows.

### 3.1 Open a world workspace

1. The user opens DataBench from the Minecraft client.
2. DataBench identifies the current Integrated Server workspace.
3. The Project tool window lists discovered data packs.
4. The user selects a pack and sees its namespaces and resource folders.
5. DataBench loads project metadata and starts background indexing.
6. The workbench remains usable while indexing proceeds.
7. The UI clearly distinguishes writable directory packs from read-only ZIP packs.

If no world, no packs, or an unsupported remote server is present, show a useful empty state with
available actions. Do not show a blank tree with no explanation.

### 3.2 Edit a function

1. Open a `.mcfunction` file.
2. Show syntax highlighting, line numbers, current line, and diagnostics.
3. Provide command completion based on the actual Minecraft command tree and function execution
   context.
4. Complete function/resource references from the current workspace.
5. Show documentation and command syntax on demand.
6. Resolve `function namespace:path` to its target file.
7. Show usages and call relationships.
8. Save the document and report whether it is saved, conflicted, or read-only.

### 3.3 Edit a JSON resource

1. Detect the resource type from its path and project context.
2. Parse JSON while preserving source ranges and recovering from incomplete edits.
3. Offer schema-aware field, enum, resource ID, and nested-object completion.
4. Validate against versioned schemas.
5. Validate against the runtime Codec where available.
6. Show diagnostics at the most precise source range the available information supports.
7. Offer safe quick fixes and documentation.

### 3.4 Refactor a resource

1. Invoke Rename, Move, Safe Delete, or Extract Function from the editor or Project tool window.
2. Resolve the target semantic symbol.
3. Calculate all known references.
4. Display a preview of affected files and edits.
5. Let the user review and confirm.
6. Apply a transactional `WorkspaceEdit`.
7. Preserve backups and detect external file changes.
8. Re-index affected files and refresh diagnostics.
9. Never silently rewrite ambiguous dynamic strings as if they were proven references.

### 3.5 Validate and reload

1. Save All.
2. Run static and runtime validation.
3. Show errors in Problems and link each result to its source.
4. Let the user fix issues before reload.
5. Reload data packs through the current Integrated Server.
6. Show progress and server output.
7. Link reload failures to the closest known source location.
8. Keep the editor usable and preserve unsaved work if reload fails.

## 4. IDE workbench and JetBrains UX contract

### 4.1 Main layout

Use an IDE workbench, not a Minecraft chest-menu layout.

```text
┌─────────────────────────────────────────────────────────────────────────────┐
│ Main Menu   DataBench / Workspace     Search Everywhere     Run / Reload    │
├─────────────────────────────────────────────────────────────────────────────┤
│ Navigation Bar / Pack / Namespace / Resource Breadcrumbs                    │
├───────────────┬───────────────────────────────────────┬─────────────────────┤
│               │ Editor Tabs                           │                     │
│ PROJECT       ├───────────────────────────────────────┤ STRUCTURE / DATA     │
│ Tool Window   │                                       │ Tool Window          │
│               │                                       │                     │
│ Packs         │             Code Editor               │ Symbols              │
│ Namespaces    │                                       │ Resource Details     │
│ Files         │                                       │ Registry Information  │
│               │                                       │                     │
├───────────────┴───────────────────────────────────────┴─────────────────────┤
│ Tool Window Stripe / Problems / Run / Output / Search Results / TODO         │
├─────────────────────────────────────────────────────────────────────────────┤
│ Status: Workspace | Indexing | Line/Column | Encoding | Language | Server    │
└─────────────────────────────────────────────────────────────────────────────┘
```

The layout is a target composition, not a requirement to show every panel simultaneously.

### 4.2 Required tool windows

| Tool window          | Default location | Responsibility                                                         |
|----------------------|------------------|------------------------------------------------------------------------|
| Project              | Left             | Packs, namespaces, files, create/import, context actions               |
| Structure            | Right            | Current file's functions, JSON structure, symbols, and sections        |
| Data Pack / Registry | Right            | Pack metadata, enabled state, pack order, registries, resource details |
| Problems             | Bottom           | Errors, warnings, inspections, and quick-fix entry points              |
| Run / Reload         | Bottom           | Validate, reload, execute function, progress, result summary           |
| Output               | Bottom           | Detailed operation and server output                                   |
| Search Results       | Bottom           | Find Usages and project search results                                 |
| TODO / Bookmarks     | Bottom, later    | Project markers and saved navigation points                            |

Tool windows must support:

- Show/hide through a tool-window stripe and action.
- Dock to supported sides.
- Resize through splitters.
- Pin/unpin where appropriate.
- Preserve their open/closed state and size.
- Restore the last layout.
- Keep keyboard focus behavior predictable.

Minecraft does not need detachable operating-system windows. Docking, resizing, and hiding inside
the game screen are sufficient.

### 4.3 Toolbar and action placement

Do not put every file operation on the main toolbar.

The main toolbar should expose a small set of frequent, workspace-level actions:

- Workspace/project selector.
- Search Everywhere.
- Find Action.
- Save All.
- Validate.
- Reload Data Packs.
- Run Function, when a run target is available.
- Settings.

New File, Rename, Move, Delete, Copy Path, and other file actions belong in the Project tool window
context menu and the central Action System.

### 4.4 Editor tabs

Editor tabs must support:

- Active/inactive states.
- Dirty marker.
- Read-only marker.
- Close action.
- Pinned tabs.
- Tab overflow navigation.
- Recent files.
- Optional preview tab behavior.
- Split editor groups.
- Per-document caret, selection, scroll, and folding state.
- Unsaved-close confirmation.

Switching tabs must not recreate the entire workbench or discard editor state.

### 4.5 Navigation bar and status bar

The navigation bar should show a useful path such as:

`Workspace > my_pack > data > example > function > tick.mcfunction`

Where the current file has meaningful internal structure, the final segment can navigate its
symbols.

The status bar should expose relevant state without becoming noisy:

- Workspace and pack.
- Indexing state.
- Current line and column.
- Selection size where useful.
- Language/file type.
- Encoding and line endings.
- Read-only or dirty state.
- Current Minecraft version profile.
- Runtime/server connection state.

### 4.6 Search and action discovery

Provide two distinct entry points:

- **Search Everywhere**: files, symbols, resource IDs, actions, recent files, and later settings.
- **Find Action**: commands and operations by name, even if they do not have a shortcut or visible
  toolbar button.

Recommended Windows/Linux-inspired defaults:

| Shortcut           | Action                        |
|--------------------|-------------------------------|
| `Shift` twice      | Search Everywhere             |
| `Ctrl+Shift+A`     | Find Action                   |
| `Alt+1`            | Project tool window           |
| `Ctrl+Shift+N`     | Go to File                    |
| `Ctrl+E`           | Recent Files                  |
| `Ctrl+B`           | Go to Definition              |
| `Alt+F7`           | Find Usages                   |
| `Shift+F6`         | Rename                        |
| `Alt+Enter`        | Context Actions / Quick Fixes |
| `Ctrl+Space`       | Basic Completion              |
| `Ctrl+Shift+Space` | Smart Completion              |
| `Ctrl+S`           | Save All                      |
| `Ctrl+Alt+L`       | Reformat Code                 |
| `F2` / `Shift+F2`  | Next / Previous Problem       |
| `Ctrl+Alt+Shift+T` | Refactor This                 |

These are defaults, not hard-coded assumptions. The keymap must be configurable and conflicts must
be visible. Minecraft movement/gameplay keys must never leak through while a text editor or modal
IDE control owns focus.

### 4.7 Action System

Every user operation must have one stable action ID.

Example action IDs:

- `databench.workspace.open`
- `databench.workspace.refresh`
- `databench.file.new`
- `databench.file.save`
- `databench.file.saveAll`
- `databench.file.revert`
- `databench.datapack.validate`
- `databench.datapack.reload`
- `databench.editor.complete`
- `databench.navigation.goToDefinition`
- `databench.navigation.findUsages`
- `databench.refactor.rename`
- `databench.refactor.move`
- `databench.refactor.extractFunction`
- `databench.inspection.showContextActions`

Each action provides:

- Stable ID.
- Localized label.
- Optional icon and description.
- Default shortcuts.
- Enablement predicate.
- Visibility predicate where needed.
- Handler/use-case binding.
- Optional confirmation/preview policy.

Toolbar buttons, menus, context menus, keybindings, and Find Action must invoke the same action. Do
not implement separate behavior in each widget.

### 4.8 Visual design system

Use a deliberately designed IDE visual language:

- Dark theme first, with a restrained neutral palette inspired by JetBrains Darcula.
- Clear hierarchy between workbench, tool windows, editor, popups, and status.
- Subtle borders and splitters.
- Consistent spacing and component heights.
- Distinct hover, focus, selected, disabled, active, error, warning, and success states.
- Icons with consistent size and visual weight.
- A dedicated icon atlas or original icon assets; do not use arbitrary text glyphs as substitute
  icons.
- Separate UI text and code text roles.
- A readable monospaced editor font with tested CJK and IME behavior.
- Avoid excessive colored backgrounds and decorative gradients.
- Keep Minecraft-native rendering and input integration.

Do not copy proprietary JetBrains icons, logos, or other assets. Reproduce interaction patterns with
original DataBench assets.

Suggested initial token categories:

```text
color.background
color.panel
color.panel.secondary
color.editor
color.border
color.text.primary
color.text.secondary
color.text.disabled
color.accent
color.selection
color.hover
color.focus
color.error
color.warning
color.info
color.success

space.1 / space.2 / space.3 / space.4 / space.6 / space.8
size.toolbar
size.statusBar
size.toolWindowHeader
size.editorTab
size.treeRow
size.icon.small
size.icon.normal
```

The existing `DataBenchTheme` and `UiMetrics` are starting points. Replace scattered constants with
named tokens and layout rules.

### 4.9 Responsive behavior

The game UI can be opened at different GUI scales and window sizes.

- Use Minecraft GUI-scaled coordinates, not physical desktop pixels.
- Keep the editor as the highest-priority region.
- Let the Project window collapse or become an overlay at narrow widths.
- Hide or stack optional right-side panels when space is insufficient.
- Keep bottom tool windows collapsible.
- Enforce minimum usable widths for editor and project tree.
- Recalculate splitters and clipping on resize.
- Never draw tool windows over the editor without an intentional overlay state.

### 4.10 Empty and exceptional states

Provide explicit states for:

- No world loaded.
- Remote server connected without an available or authorized workspace.
- No data packs found.
- Pack scan in progress.
- Pack scan failed.
- No file selected.
- Read-only ZIP pack.
- Workspace invalidated because the world closed.
- File changed externally.
- Save conflict.
- Indexing in progress.
- Runtime validation in progress.
- Reload failed.

Every empty/error state should explain what happened and offer the next valid action.

## 5. Application architecture

### 5.1 Chosen pattern

Use **Clean Architecture boundaries with MVVM and unidirectional data flow**.

This is a practical fit for a Minecraft Screen-based UI:

- Minecraft `Screen` and widgets are Views.
- ViewModels own presentation state and translate user intents into application calls.
- Application use cases coordinate operations.
- Domain models and language models contain rules and data.
- Infrastructure adapters interact with Minecraft, files, loaders, and future servers.

Do not force a full Android-style lifecycle framework into Minecraft. Implement the pattern with
small Kotlin classes and explicit lifecycle ownership.

### 5.2 Layer responsibilities

| Layer                            | Responsibility                                                                                             | Must not contain                                  |
|----------------------------------|------------------------------------------------------------------------------------------------------------|---------------------------------------------------|
| Domain (`core`)                  | Documents, workspace value objects, editor primitives, core rules                                          | Minecraft classes, loader APIs, rendering         |
| Language (`language`)            | Lexers, parsers, syntax trees, symbols, references, indexes, completion, diagnostics, refactoring planning | Screen/widgets, Minecraft mutable runtime objects |
| Application (`application`)      | Use cases, orchestration, ports, transactional workflows                                                   | Rendering, direct Minecraft API calls             |
| Presentation (`presentation`)    | ViewModels, immutable UI state, intents, effects, actions, navigation state                                | File I/O, direct game API calls                   |
| Minecraft UI/adapters (`common`) | Screens, widgets, rendering, input adapters, game/runtime adapters                                         | Business rules duplicated from Application        |
| Loader adapters (`platform/*`)   | Loader entrypoints, registration, loader-specific lifecycle/events                                         | Shared product logic                              |

### 5.3 Target Gradle module topology

Introduce only the modules needed to enforce real boundaries:

```text
modules/
  core/             Existing pure-JVM document and workspace primitives
  language/         Pure-JVM language analysis and semantic engine
  application/      Pure-JVM use cases and ports
  presentation/     Pure-JVM ViewModels, actions, and UI state
  common/           Minecraft-facing shared UI and runtime adapters

platform/
  fabric/            Fabric entrypoint and Fabric-only adapters
  neoforge/          NeoForge entrypoint and NeoForge-only adapters

Additional targets:
  modules/tooling/   CLI, catalog generation and stdio LSP
  modules/protocol/  Versioned remote protocol DTOs and serialization
  platform/paper/    Paper companion plugin
```

Four Stonecutter cells build the two supported versions on both loaders.

Dependency direction:

```text
                 ┌──────────────┐
                 │     core     │
                 └──────┬───────┘
                        │
              ┌─────────▼─────────┐
              │     language     │
              └─────────┬─────────┘
                        │
              ┌─────────▼─────────┐
              │   application    │
              └─────────┬─────────┘
                        │
              ┌─────────▼─────────┐
              │   presentation   │
              └─────────┬─────────┘
                        │
              ┌─────────▼─────────┐
              │     common       │
              └─────────┬─────────┘
                        │
                ┌───────┴────────┐
                ▼                ▼
             Fabric           NeoForge
```

`language` depends on `core`, not on `application`. `application` depends on `core` and the language
API/implementation. `presentation` depends on application contracts and core models. `common`
composes the layers and implements Minecraft-facing adapters.

If an implementation requires a reverse dependency, stop and redesign the interface. Do not solve
cycles with service locators or reflection.

### 5.4 Suggested package layout

```text
modules/core/src/main/kotlin/.../core/
  document/
  editor/
  workspace/model/
  diagnostics/model/

modules/language/src/main/kotlin/.../language/
  api/
  document/
  mcfunction/
  json/
  snbt/
  schema/
  semantic/
  symbols/
  references/
  index/
  completion/
  diagnostics/
  inspections/
  refactoring/
  formatting/

modules/application/src/main/kotlin/.../application/
  port/
  usecase/
  workspace/
  editor/
  language/
  runtime/
  settings/

modules/presentation/src/main/kotlin/.../presentation/
  workbench/
  project/
  editor/
  toolwindow/
  search/
  actions/
  keymap/
  settings/
  state/

modules/common/src/main/kotlin/.../
  client/workbench/
  client/layout/
  client/toolwindow/
  client/editor/
  client/project/
  client/popup/
  client/render/
  client/input/
  client/theme/
  minecraft/workspace/
  minecraft/runtime/
  minecraft/language/
```

This is a target package map. Migrate incrementally; do not move every file in one large change.

### 5.5 MVVM contract

A ViewModel owns immutable state and accepts explicit intents.

Example:

```kotlin
data class WorkbenchUiState(
    val workspace: WorkspaceUiState,
    val project: ProjectTreeUiState,
    val editors: List<EditorTabUiState>,
    val activeEditorId: DocumentId?,
    val toolWindows: ToolWindowLayoutState,
    val notifications: List<NotificationUiState>,
    val isBusy: Boolean,
)

sealed interface WorkbenchIntent {
    data object RefreshWorkspace : WorkbenchIntent
    data class OpenFile(val path: WorkspacePath) : WorkbenchIntent
    data class ActivateTab(val documentId: DocumentId) : WorkbenchIntent
    data object SaveAll : WorkbenchIntent
    data object ValidatePack : WorkbenchIntent
    data object ReloadDataPacks : WorkbenchIntent
}

sealed interface WorkbenchEffect {
    data class ShowMessage(val message: UiMessage) : WorkbenchEffect
    data class Confirm(val request: ConfirmationRequest) : WorkbenchEffect
    data class Navigate(val destination: WorkbenchDestination) : WorkbenchEffect
}
```

The exact implementation can differ, but the responsibilities cannot:

- The View renders state.
- The View sends intents.
- The ViewModel updates state and invokes application use cases.
- One-shot effects handle navigation, confirmations, and notifications.
- Widgets do not mutate `WorkspaceSession`, `WorkspaceBackend`, or domain objects directly.
- Application use cases do not depend on Minecraft widgets or Screen classes.

Use immutable state snapshots. If the project keeps the existing JDK `CompletionStage` approach,
ViewModels must publish state updates on the Minecraft client executor. Do not add a coroutine/Flow
dependency without revisiting the Kotlin runtime compatibility ADR.

### 5.6 Application use cases

At minimum, provide explicit use cases for:

- `OpenWorkspace`
- `RefreshWorkspace`
- `ListDataPacks`
- `OpenDocument`
- `CloseDocument`
- `SaveDocument`
- `SaveAllDocuments`
- `RevertDocument`
- `CreateFile`
- `RenameFile`
- `DeleteFile`
- `ApplyWorkspaceEdit`
- `SearchWorkspace`
- `ValidatePack`
- `ReloadDataPacks`
- `ExecuteFunction`
- `GetRuntimeContext`

A use case must have one clear responsibility, a testable input/output contract, and no UI
dependency.

### 5.7 Ports and adapters

Define interfaces at the boundary where the application needs an external capability.

Examples:

```kotlin
interface WorkspacePort {
    fun listRoot(): CompletionStage<List<FileEntry>>
    fun list(path: WorkspacePath): CompletionStage<List<FileEntry>>
    fun read(path: WorkspacePath): CompletionStage<FileContent>
    fun write(
        path: WorkspacePath,
        content: ByteArray,
        expected: FileStamp
    ): CompletionStage<WriteResult>
    fun create(path: WorkspacePath, content: ByteArray): CompletionStage<WriteResult>
    fun rename(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: FileStamp
    ): CompletionStage<WriteResult>
    fun delete(path: WorkspacePath, expected: FileStamp): CompletionStage<WriteResult>
}

interface MinecraftRuntimePort {
    fun snapshotContext(): CompletionStage<RuntimeContextSnapshot>
    fun validate(packId: PackId): CompletionStage<ValidationResult>
    fun reloadDataPacks(packId: PackId?): CompletionStage<ReloadResult>
    fun executeFunction(functionId: ResourceLocation): CompletionStage<FunctionExecutionResult>
}
```

The concrete interfaces should be refined as implementation proceeds. Do not expose Minecraft
`Server`, `RegistryAccess`, `CommandSourceStack`, or mutable game objects to pure-JVM modules.

## 6. Threading, lifecycle, and state

### 6.1 Thread ownership

| Work                                      | Thread                    |
|-------------------------------------------|---------------------------|
| Minecraft Screen rendering and input      | Minecraft client thread   |
| ViewModel state application               | Minecraft client thread   |
| File I/O, ZIP scanning, hashing           | Workspace worker executor |
| Parsing, indexing, inspections            | Language worker executor  |
| Command dispatcher and registry snapshots | Minecraft server thread   |
| Runtime reload / server mutations         | Minecraft server thread   |

### 6.2 Rules

- Never block the client thread with file I/O, parser work, index building, or network requests.
- Never call `.get()` or `.join()` on a future from the client thread or server thread.
- Do not read mutable Minecraft server state from a worker thread.
- Capture immutable runtime snapshots on the server thread, then pass snapshots to the language
  engine.
- Every asynchronous analysis result must include the document version or workspace generation it
  analyzed.
- Discard stale results when a document or workspace has changed.
- Cancel obsolete completion and analysis work when a newer request supersedes it.
- Marshal all UI state updates back to the client executor.
- Invalidate the workspace and close worker resources when the Integrated Server closes.
- A closed workspace must not accept late callbacks that mutate a new workspace.

Lexing for drawing is line-bounded and synchronous. Whole-document lexical structure is derived only
for editor features that need it and carries a size guard; whole-document semantic analysis belongs
on the language worker executor with explicit version/generation guards.

Keep the current explicit executor/`CompletionStage` model unless a separate ADR proves a
coroutine-based design is compatible across both loader runtimes.

## 7. Document and editor model

### 7.1 Preserve the current offset contract

Keep the current core text rules:

- Text offsets use UTF-16 code units.
- Ranges are half-open: `[start, end)`.
- Caret movement and deletion must not split surrogate pairs.
- Line/column conversion is centralized in `LineIndex`.
- Parser, Brigadier adapter, JSON CST, completion, diagnostics, and refactoring all use the same
  offset convention.
- Document snapshots are immutable and versioned.
- A parse result for an old document version must never overwrite a newer result.

### 7.2 Editor capabilities

The editor must evolve beyond the current single-caret plain-text renderer.

Required editor capability set:

**Editing**

- Reliable typing, deletion, paste, clipboard, and IME.
- Undo/redo transactions.
- Smart Home/End behavior.
- Word and line navigation.
- Selection extension and selection by word/line.
- Indentation and unindentation.
- Smart newline and language-aware auto-indent.
- Auto-pairing and skip-over behavior where safe.
- Duplicate line/selection, delete line, join lines.
- Multi-caret editing.
- Rectangular selection if the input model can support it reliably.

**Presentation**

- Syntax highlighting.
- Semantic highlighting.
- Line numbers and current-line highlight.
- Selection and caret rendering.
- Bracket matching.
- Code folding.
- Error/warning gutter markers.
- Error stripe/overview markers.
- Breadcrumbs.
- Inlay hints where they provide real value.
- Optional soft wrap and whitespace rendering.
- Search match highlights.
- Completion and intention popups.
- Per-document scroll/caret/folding state.

**Navigation and discoverability**

- Go to Line.
- Go to Definition.
- Find Usages.
- Recent Files.
- Search in File.
- Search in Workspace.
- Action search.

Do not implement a minimap before the core editor, navigation, and diagnostics are reliable.

### 7.3 Editor presentation boundary

Editor behavior and rendering meet at an immutable `EditorViewState`: document snapshot and version,
selection set, scroll, settings, folding, search and decorations. A document session owns text, the
saved baseline and undo history; each editor view owns caret, selection, scroll, fold and search
state. `CodeEditorWidget` is an input/focus adapter. Drawing, font-aware layout, hit testing and
token colors belong to the Minecraft adapter, not to the editor model.

Rendering is limited to visible logical rows. Token spans and line layouts live in bounded caches
keyed by document version and the layout inputs that affect them. Whole-document lexical structure
is used only for folding and bracket matching, is cached by version, and is never rebuilt from the
render callback.

### 7.4 Text buffer choice

Keep the current Gap Buffer until benchmarks show it is a bottleneck.

Do not replace it with Rope or Piece Table based on assumptions. Benchmark:

- Large documents.
- Repeated local edits.
- Random edits.
- Undo/redo memory.
- Snapshot creation.
- Parser workload.
- Rendering at large line counts.

Only adopt a different buffer after a measured performance problem and a migration ADR.

## 8. Language engine architecture

### 8.1 Pipeline

The language engine is the core differentiator of DataBench.

```text
DocumentSnapshot
      │
      ▼
File Type / Language Detection
      │
      ▼
Lexer / Parser ───────────────► Syntax Diagnostics
      │
      ▼
CST / AST with Source Ranges
      │
      ▼
Semantic Binder
      │
      ├──────────────► Declarations
      ├──────────────► References
      ├──────────────► Resource IDs
      └──────────────► Dependencies
      │
      ▼
Workspace / Project Index
      │
      ├──────────────► Completion
      ├──────────────► Hover / Documentation
      ├──────────────► Definition / References
      ├──────────────► Inspections
      ├──────────────► Code Actions
      └──────────────► Refactoring
```

Parsing, semantic binding, and indexing must be separate concepts. Do not attempt to implement Find
Usages or Rename with regular expressions over all files.

### 8.2 Language service API

Define a platform-neutral API in `language/api`.

Expected request/response concepts:

- `LanguageId`
- `DocumentSnapshot`
- `AnalysisResult`
- `CompletionRequest`
- `CompletionItem`
- `HoverRequest` / `HoverResult`
- `DefinitionRequest`
- `ReferencesRequest`
- `RenameRequest`
- `WorkspaceEdit`
- `Diagnostic`
- `CodeAction`
- `DocumentSymbol`
- `CallHierarchyItem`
- `FormattingRequest`

A `CompletionItem` should carry at least:

- Stable item identity.
- Label and kind.
- Detail text.
- Insert text or snippet.
- Replacement range.
- Sort/ranking metadata.
- Optional documentation.
- Optional source/provider identity.

A `Diagnostic` should carry:

- Stable code.
- Severity.
- Source.
- Message.
- Range.
- Optional related locations.
- Optional quick-fix/action identifiers.
- Document version.

### 8.3 Minecraft version profile

All version-dependent data must be behind a version profile.

A profile should identify:

- Minecraft version.
- Data pack format major/minor.
- Resource pack format major/minor.
- Supported resource folder names.
- Command capabilities.
- Registry/schema data version.
- Feature flags and known compatibility constraints.

For 26.1.2, the data pack format is `101.1` and the resource pack format is `84`.

Do not scatter version checks through UI widgets or generic parser code. A new Minecraft version
should add or update a profile and the smallest required platform adapters.

### 8.4 `.mcfunction`

Use a layered approach:

1. Lexer for comments, strings, line boundaries, macros, and source ranges.
2. Command parser/completion adapter using the actual Minecraft Brigadier command dispatcher.
3. Semantic analysis for functions, tags, objectives, teams, storage, and known resource references.
4. Project index for cross-file resolution.

Brigadier should be reused for command syntax and suggestions rather than reimplementing the entire
command grammar.

Important constraints:

- Use a function execution context, not blindly the current player's chat permission context.
- Respect the server's function permission configuration.
- Snapshot the command tree/context on the server thread.
- Preserve exact source ranges when mapping Brigadier cursor positions.
- Handle incomplete commands without crashing the editor.
- Treat function macros and dynamic command text conservatively.
- Distinguish syntax errors from unresolved project references.

### 8.5 JSON

Use a source-preserving JSON parser/CST rather than relying only on a tree parser that loses source
positions.

Required properties:

- Source ranges for keys, values, objects, arrays, and tokens.
- Error recovery for incomplete edits.
- Stable mapping from JSON pointer/schema path to source range.
- Formatting without changing semantics.
- Versioned schema completion.
- Required-field and type validation.
- Resource-location validation.
- Runtime Codec validation where available.

Codec errors do not always provide exact source positions. In those cases, map the reported
field/path to the closest known CST node and make the diagnostic range as precise as the evidence
allows. Do not fabricate a precise range.

### 8.6 Schema and MCDoc strategy

Study and use existing Minecraft data definitions rather than manually inventing every schema.

Reference projects:

- Spyglass: a mature Minecraft data pack language tooling project.
- `vanilla-mcdoc`: versioned MCDoc definitions for Minecraft data structures, JSON, NBT, and Codecs.
- `misode/mcmeta`: generated Minecraft version data and reports.

Do not embed the Spyglass Node.js language server as the core runtime. Use it as a behavior
reference, test corpus, and schema research source.

Recommended sequence:

1. Implement a small internal schema model for the first resource types.
2. Import or convert a controlled subset of vanilla MCDoc definitions.
3. Add versioned schema data and source/license provenance.
4. Expand coverage by resource type.
5. Consider a full MCDoc parser only when custom MCDoc authoring becomes a product requirement.

### 8.7 Runtime data provider

Static vanilla data is not enough for modded environments.

Build an adapter that can capture immutable snapshots of:

- Command dispatcher and command tree.
- Registry keys and entries.
- Tags.
- Enabled data packs and their order.
- Relevant runtime feature flags.
- Codec/validation outcomes where available.

Do not expose live registry objects to the language engine. The language engine consumes immutable,
versioned snapshots.

### 8.8 Project index and semantic model

Maintain separate indexes for:

- Files and resource paths.
- Namespaces.
- Function declarations.
- Function references and call edges.
- Tag declarations and tag entries.
- Resource IDs and typed resource references.
- Scoreboard objective declarations/references.
- Other supported symbols as parsers mature.

A reference must include its target kind and source range. Resolution must account for:

- Resource type.
- Namespace defaulting rules.
- Current pack and workspace scope.
- Enabled pack order and overrides where relevant.
- Runtime registry entries.
- Unknown/dynamic references.

Use incremental invalidation. Editing one file should not force a full project re-index for every
keystroke.

## 9. Code intelligence

### 9.1 Completion

Completion is not a static list of keywords.

Providers should contribute candidates from:

- Language keywords and syntax.
- Brigadier command tree.
- Command argument suggestions.
- Functions in the current workspace.
- Tags and resource IDs.
- Registry entries.
- JSON schema properties and enum values.
- Context-specific values.
- Snippets/templates.
- Modded runtime registries.

Support:

- Automatic completion after appropriate triggers.
- Manual basic completion.
- Smart completion based on expected context.
- Filtering and ranking.
- Icons by item kind.
- Detail text and documentation.
- Replacement ranges.
- Tab/Enter commit behavior.
- Escape and focus behavior.
- Cancellation and stale-result rejection.

Do not show irrelevant candidates just because they share a textual prefix.

### 9.2 Hover and documentation

Hover should explain:

- Command syntax and argument information.
- Resource ID type and resolution.
- Function declaration and call information.
- JSON schema field meaning and constraints.
- Registry entry details.
- Compatibility/version information.
- Relevant data pack metadata.

Documentation should be concise by default, with a way to open a larger documentation view.

### 9.3 Diagnostics and inspections

Diagnostics should be grouped by source:

- Syntax.
- Semantic/reference.
- Schema.
- Runtime/Codec.
- Version compatibility.
- Project structure.
- Optional style/performance inspections.

Support severity levels, stable diagnostic codes, suppression/configuration, related locations, and
quick-fix associations.

The Problems tool window and editor must use the same diagnostic model.

### 9.4 Navigation

Required navigation:

- Go to Definition.
- Go to Declaration.
- Find Usages.
- Go to File.
- Go to Symbol.
- Recent Files.
- Structure view.
- Function call hierarchy.
- Search Everywhere.

All navigation must be based on the shared project index and semantic model where possible.

## 10. Refactoring architecture

### 10.1 Principle

A refactoring is a semantic operation that produces a previewable `WorkspaceEdit`.

It is not a text search-and-replace command.

### 10.2 Required refactorings

| Refactoring                 | Required behavior                                                              |
|-----------------------------|--------------------------------------------------------------------------------|
| Rename Function             | Rename declaration/file and all resolved references                            |
| Rename Namespace            | Move namespace paths and update resolved references                            |
| Move Function               | Move file and update known function references                                 |
| Safe Delete Function        | Find usages and warn/block when references remain                              |
| Rename Resource ID          | Update only references resolved to the target resource                         |
| Rename Scoreboard Objective | Update declaration and resolved command references                             |
| Extract Function            | Extract selected valid command lines to a new function and replace with a call |
| Inline Function             | Optional later; only when semantics can be preserved                           |

### 10.3 WorkspaceEdit

A workspace edit must support:

- Text edits by document ID and source range.
- File creation.
- File deletion.
- File move/rename.
- Expected file stamps/versions.
- Preview metadata.
- Conflict detection.
- Backup/rollback behavior.

Application rules:

1. Build the complete edit plan before writing.
2. Sort text edits in descending offset order per document.
3. Validate all target paths.
4. Verify expected document versions and file stamps.
5. Create backups for modified/deleted files.
6. Apply atomically where possible.
7. Roll back or report partial failure explicitly.
8. Re-index only after successful application.
9. Never silently overwrite external changes.

### 10.4 Ambiguous references

Dynamic strings, macro-generated identifiers, and unsupported resource contexts must not be treated
as guaranteed semantic references.

Offer a secondary textual occurrence preview where useful, but clearly distinguish:

- Resolved semantic usages.
- Potential textual matches.
- Unknown/dynamic references.

The user must be able to review potential matches before applying a refactoring.

## 11. Runtime integration

### 11.1 Separate editor reload from data pack reload

Use unambiguous names:

- `Revert File`: discard local document edits and re-read the file from disk.
- `Refresh Workspace`: refresh file discovery and project/index state.
- `Save All`: persist all dirty documents.
- `Validate Pack`: run static and runtime validation.
- `Reload Data Packs`: ask the current server to reload data packs.
- `Run Function`: execute a selected function through the server.

Never label a file revert action simply `Reload`.

### 11.2 Runtime boundary

The language engine and ViewModels must not call Minecraft server APIs directly.

Use a `MinecraftRuntimePort` implemented by a Minecraft adapter.

The adapter must:

- Execute server-only reads on the server thread.
- Capture immutable runtime snapshots.
- Validate permission and workspace state.
- Trigger reload through supported game APIs.
- Return structured results.
- Marshal progress/results to the client.
- Handle world shutdown and stale workspace handles.

### 11.3 Runtime workflow

The user should be able to:

1. Save All.
2. Validate the selected pack or workspace.
3. Review errors.
4. Reload data packs.
5. Inspect progress and output.
6. Navigate to relevant diagnostics.
7. Run a function and inspect its result.

A failed reload must not destroy open documents or silently discard edits.

## 12. IntelliJ Platform reuse decision

### 12.1 Reuse concepts, not the full application host

The IntelliJ Platform is a component-driven JVM IDE host with a rich editor, tool windows, project
model, PSI, indexing, completion, inspections, navigation, and refactoring infrastructure.

However, IntelliJ-based IDEs primarily use Swing/AWT for their UI. Minecraft's Screen/render/input
lifecycle is different.

**Decision: do not embed the IntelliJ Platform UI into Minecraft.**

Reasons:

- Swing/AWT components cannot be directly rendered as Minecraft GUI widgets.
- Input focus, keyboard routing, IME, clipboard, scaling, and lifecycle would require a second UI
  host.
- The platform is a complete IDE application framework, not a lightweight text editor library.
- Its dependency graph, startup model, indexing services, and upgrades would become a major
  maintenance commitment.

### 12.2 What to borrow

Borrow the architecture and user-facing concepts:

| IntelliJ concept           | DataBench implementation                 |
|----------------------------|------------------------------------------|
| Document                   | Existing versioned document model        |
| PSI / AST                  | DataBench CST/AST and semantic model     |
| PSI Reference              | DataBench typed symbol references        |
| Stub/File Index            | DataBench project and symbol indexes     |
| CompletionContributor      | DataBench completion providers           |
| Inspection                 | DataBench inspection framework           |
| IntentionAction / QuickFix | DataBench code actions                   |
| Find Usages                | DataBench reference index                |
| Rename Refactoring         | DataBench transactional refactor engine  |
| Tool Window                | DataBench dockable panels                |
| Action System              | DataBench action registry and dispatcher |
| Keymap                     | DataBench configurable keymap            |
| Search Everywhere          | DataBench unified search popup           |

The IntelliJ Platform documentation is a design reference for the feature model. DataBench should
implement its own small domain-specific equivalents.

### 12.3 External language tooling

In-game calls use an internal Kotlin API. The standalone stdio LSP adapter uses the same language
services. [ADR 0020](docs/adr/0020-external-tooling.md) describes its capabilities and the decision
to keep LSP dependencies outside the game.

Do not make the in-game editor speak JSON-RPC to its own language engine unless a separate process
or external service is actually needed.

## 13. Architectury strategy

The current build uses Architectury tooling but not the Architectury API runtime.

Continue using narrow platform adapters where they are sufficient.

Evaluate Architectury API when one of these becomes true:

- Cross-loader networking would otherwise be duplicated.
- A shared event abstraction removes meaningful platform-specific code.
- A supported common API materially simplifies runtime integration.

If adopted:

1. Create an ADR.
2. Add the appropriate common and loader runtime artifacts.
3. Keep Architectury types out of `core`, `language`, `application`, and `presentation`.
4. Verify both Fabric and NeoForge.
5. Do not let the API become a dependency of the language engine.

The optional Paper plugin remains independent of Architectury and Minecraft client classes.

## 14. Testing and quality model

### 14.1 Unit tests

- Document and editor behavior.
- UTF-16 offsets, surrogate pairs, CRLF, and IME boundaries.
- Parser recovery and source ranges.
- Semantic resolution.
- Completion ranking and replacement ranges.
- Diagnostics and code actions.
- Refactoring plans and WorkspaceEdit application.
- Application use cases with fake ports.
- ViewModel state transitions and effects.

### 14.2 Golden fixtures

Create versioned fixtures for:

- Valid and invalid `.mcfunction`.
- Commands with incomplete arguments.
- Function references and tags.
- JSON resources for every supported schema.
- Modern `pack.mcmeta` for 26.1.2.
- Invalid JSON with recoverable parser state.
- SNBT when supported.
- Modded registry snapshots.

Every language feature must have positive and negative fixtures.

### 14.3 Integration tests

- Real Brigadier dispatcher integration.
- Runtime registry snapshot integration.
- Codec validation integration.
- File operation and transaction integration.
- Workspace lifecycle invalidation.
- Save conflict and backup recovery.
- Both Fabric and NeoForge launch smoke tests.

### 14.4 UI acceptance

Test at multiple Minecraft GUI scales and screen sizes:

- Open/close workbench.
- Resize and collapse tool windows.
- Switch tabs without losing state.
- Type ASCII and CJK text.
- IME composition and commit.
- Clipboard.
- Completion popup navigation.
- Quick-fix popup.
- Search Everywhere.
- Context menus.
- Save All and dirty indicators.
- Read-only packs.
- No-world/no-pack states.
- Server close while the IDE is open.

### 14.5 Performance

Measure rather than guess.

Initial targets to validate and tune:

- No blocking file or parser work on the client thread.
- Completion popup remains responsive under normal project size.
- Incremental analysis cancels stale work.
- Only visible editor lines are rendered.
- Project indexing is incremental and reports progress.
- Large files do not cause repeated full-document copying on every keystroke.
- Background work is bounded and cancelled on workspace close.

Do not make an arbitrary FPS promise without a reproducible benchmark environment.

## 15. Definition of Done

A feature is not complete until all applicable items are true:

- [ ] It implements the product behavior described in this document.
- [ ] It has a clear action ID and is discoverable through the correct UI entry points.
- [ ] It follows the module dependency rules.
- [ ] UI logic is in a ViewModel/application use case, not a widget.
- [ ] It has tests for success, failure, cancellation, and stale state where relevant.
- [ ] It handles read-only, conflict, and workspace-invalid states where relevant.
- [ ] It does not block the client or server thread.
- [ ] It works on Fabric and NeoForge.
- [ ] It is localized.
- [ ] It has documentation and acceptance evidence.
- [ ] Any changed architectural decision is recorded in an ADR.

## 16. Reference material

The following references informed this design. Prefer the versioned official documentation when
implementing against Minecraft 26.1.x.

### JetBrains / IntelliJ IDEA

- [IntelliJ IDEA — User interface](https://www.jetbrains.com/help/idea/guided-tour-around-the-user-interface.html)
- [IntelliJ IDEA — Tool windows](https://www.jetbrains.com/help/idea/tool-windows.html)
- [IntelliJ IDEA — Search Everywhere](https://www.jetbrains.com/help/idea/searching-everywhere.html)
- [IntelliJ IDEA — Configure keyboard shortcuts](https://www.jetbrains.com/help/idea/configuring-keyboard-and-mouse-shortcuts.html)
- [IntelliJ IDEA — Editor basics](https://www.jetbrains.com/help/idea/using-code-editor.html)
- [IntelliJ IDEA — Predefined Windows keymap](https://www.jetbrains.com/help/idea/reference-keymap-win-default.html)
- Installed IntelliJ IDEA 2026.3 keymap source:
  `lib/intellij.platform.resources.jar!/keymaps/$default.xml`
- [IntelliJ IDEA — Rename refactorings](https://www.jetbrains.com/help/idea/rename-refactorings.html)
- [IntelliJ IDEA — Get results and fix problems](https://www.jetbrains.com/help/idea/resolving-problems.html)
- [IntelliJ Platform — Overview](https://plugins.jetbrains.com/docs/intellij/intellij-platform.html)
- [IntelliJ Platform — Custom Language Support](https://plugins.jetbrains.com/docs/intellij/custom-language-support.html)
- [IntelliJ Platform — Parser and PSI](https://plugins.jetbrains.com/docs/intellij/implementing-parser-and-psi.html)
- [IntelliJ Platform — Code Completion](https://plugins.jetbrains.com/docs/intellij/code-completion.html)
- [IntelliJ Platform — Indexing and PSI Stubs](https://plugins.jetbrains.com/docs/intellij/indexing-and-psi-stubs.html)
- [IntelliJ Platform — Rename Refactoring](https://plugins.jetbrains.com/docs/intellij/rename-refactoring.html)
- [IntelliJ Platform — UI Testing and Swing/AWT hierarchy](https://plugins.jetbrains.com/docs/intellij/integration-tests-ui.html)

### Minecraft and modding

- [Minecraft Java Edition 26.1 release notes](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-1)
- [Architectury API 26.1.x — Setup](https://docs.architectury.dev/api/26.1.x/getting-started/setup/)
- [Architectury API 26.1.x — Sending and Receiving](https://docs.architectury.dev/api/26.1.x/networking/sending-and-receiving/)
- [Mojang Brigadier](https://github.com/Mojang/brigadier)
- [Minecraft Wiki — `pack.mcmeta` format and version fields](https://minecraft.wiki/w/Pack.mcmeta)

### Data pack language research

- [Spyglass documentation](https://spyglassmc.com/)
- [SpyglassMC / vanilla-mcdoc](https://github.com/SpyglassMC/vanilla-mcdoc)
- [misode/mcmeta](https://github.com/misode/mcmeta)
- [Eclipse LSP4J](https://github.com/eclipse-lsp4j/lsp4j)

### Build and Kotlin

- [Kotlin Gradle Plugin compatibility](https://kotlinlang.org/docs/gradle-configure-project.html)
- [Gradle 9.7.0 release notes](https://docs.gradle.org/9.7.0/release-notes.html)

---

**Design rule:** if a future implementation decision makes DataBench easier to implement but less
like a coherent IDE, it must be challenged against this document before it is accepted.
