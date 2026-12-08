# ADR-0013: Workbench Chrome, Six-Zone Tool Windows, and Actions

## Status

Accepted / P5; amended in P6 (editor actions).

## Context

P4 introduced a state-bound `DataBenchScreen` and pure-JVM presentation state, but the screen still
had a fixed vertical tree, a single editor area, hard-coded toolbar buttons, and hard-coded key
handling. P5 replaces that with a workbench modelled on IntelliJ IDEA 2026.3's new UI:

- The tool window strip is the primary way to open and hide tool windows.
- Tool windows dock to six positions: Left Top, Left Bottom, Bottom Left, Bottom Right, Right
  Bottom, Right Top.
- Closing a tool window must not open a different window in the same zone.
- The navigation bar lives in the status bar by default.
- Toolbar, menus, context menus, and keyboard shortcuts must invoke the same actions.

The target was verified against the installed IntelliJ IDEA 2026.3 theme resources and platform UI
sources, not inferred from older screenshots.

## Decision

### Workbench layout

`WorkbenchLayout` in `modules/presentation` computes all rectangles from immutable
`ToolWindowLayoutState`. The Minecraft-facing `WorkbenchChrome` only renders those rectangles and
dispatches resize/open/hide intents.

- Left and right stripes span the content height.
- Side tool window columns sit above the bottom dock.
- The bottom dock spans the full width between the two stripes, including underneath open side
  windows.
- Bottom windows share one horizontal dock and are split by a draggable vertical splitter.
- The editor keeps a minimum width and height; narrow screens hide side docks and short screens hide
  the bottom dock.
- Each zone stores an open window, a size fraction, a split fraction, and a pinned flag.

### Tool windows

`ToolWindowId` is the stable registry. Each id has an anchor, an action id, a localized label, and
an icon. Stripe buttons are grouped as IntelliJ does:

- Left top: Left Top and Left Bottom zones.
- Left bottom: Bottom Left zone.
- Right top: Right Top and Right Bottom zones.
- Right bottom: Bottom Right zone.

Clicking the active stripe button hides that window and leaves the zone empty. Clicking another
button in the same zone switches windows. `ToolWindowManager` never opens a fallback window when one
is closed.

### Actions and keymap

Every visible operation has an `ActionId`. `ActionRegistry` is the only source of labels, icons,
default shortcuts, and availability. `WorkbenchViewModel.performAction` is the only execution entry
point. Toolbar buttons, main menus, context menus, stripe buttons, and key chords dispatch action
ids.

`KeymapConfig` supports chords, double-Shift, conflict detection, per-action reset, and persisted
overrides. Editor text commands remain in the core editor keymap; workbench shortcuts are resolved
before forwarding input to the editor.

### Settings

`modules/presentation` defines the immutable settings model and `WorkbenchSettingsStore`. The
Minecraft adapter writes `<gameDirectory>/databench/settings.json` with the existing atomic writer
on a worker executor. The store tolerates missing, unknown, and corrupt data by falling back to
defaults.

### Visual assets

Colours, spacing, sizes, and typography are semantic tokens in `modules/common/client/theme`. Icons
are original 16x16 PNG files under `assets/databench/textures/gui/icons/`, rendered through
`IconRenderer`; no text glyph is used as a UI icon.

## Consequences

- The workbench no longer recreates the screen to change panels or tabs.
- Layout and keymap state survive closing and reopening the workbench.
- New tool windows only require registry metadata and a content model.
- Tool window closing behaves predictably and matches IntelliJ.
- P5 still cannot show real language diagnostics or runtime reload results; those actions are
  registered as disabled with a localized reason.
- Split editor groups share one document but keep per-group caret and scroll state; richer
  per-document editor features remain P6 work.

## P6 Amendment — editor actions and inline Find/Replace

P6 extends the existing Action System rather than adding a second action layer. Find in File,
Replace in File, Find Next/Previous, Delete Line, Duplicate Line or Selection, Join Lines,
Indent/Unindent, Add Caret Above/Below, Select Next Occurrence, Clear Secondary Carets, Fold,
Unfold, Collapse All and Expand All have stable action ids and localized labels.

Shortcuts were verified against the installed IntelliJ IDEA 2026.3 Windows/Linux keymap
(`keymaps/$default.xml`): `Ctrl+F`, `Ctrl+R`, `F3`, `Shift+F3`, `Ctrl+Y`, `Ctrl+D`,
`Ctrl+Shift+J`, `Alt+J`, `Alt+Shift+J`, `Ctrl+Minus`, `Ctrl+Equals`, their `Ctrl+Shift` variants,
and double `Ctrl+Up`/double `Ctrl+Down` for cloning carets. Ctrl+Y is no longer a redo binding.

Find and Replace are an inline bar inside the editor viewport, not a bottom tool window. Escape is
contextual: it closes the inline bar, cancels IME composition or clears secondary carets before it
closes the workbench.

## Verification

- `./gradlew clean test build checkArchitecture`
- Presentation tests cover six-zone layout, bottom-dock spanning, side stacking, narrow/short
  screens, tool-window hiding/switching, persistence round trips, action dispatch, and keymap.
- Fabric client was launched with a real world and the workbench was inspected during P5.
- The final chrome adjustment was verified by the build and layout tests; the remaining in-game UX
  matrix was deferred at the project owner's request.
- NeoForge remains part of the dual-Loader build; visual parity is checked before release.
