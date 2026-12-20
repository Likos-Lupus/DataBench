# DataBench

DataBench is an in-game data pack IDE for Minecraft Java Edition. Open a world, press **F8**, then
expand a pack in Project. Directory packs are editable. ZIP packs open read-only. For a first test,
use a disposable single-player world with commands enabled.

![Function references, macro hints and file problems](docs/audit/ide-file.png)

## Try the editing workflow

1. Create a directory pack or open an existing one under the world's `datapacks` directory. Open a
   function under `data/<namespace>/function/`. Use the Project context menu for file operations.
   Two views of a file share text and undo history, with independent carets and scroll.
2. Type part of a command and press **Ctrl+Space**. Use arrows and Enter or Tab to accept. Check
   Problems with **Alt+4**. **F2** moves to the next problem.
3. Use **Ctrl+B** on a function ID, **Alt+F7** for usages, or **Shift+F6** to rename. Review the
   proposed paths and replacements before applying a multi-file change.
4. **Ctrl+S** saves all edited documents. Search for **Validate Data Pack** via **Ctrl+Shift+A**.
   Validation can also inspect the saved files while you have unsaved changes.
5. **Reload Data Packs** updates the game and refreshes the runtime index. Select a function and
   confirm **Run Function** to run the loaded version as the world owner. Both actions require the
   corresponding command permission. Revert File only reloads a document from disk.

| Default shortcut                     | Command                                                                         |
|--------------------------------------|---------------------------------------------------------------------------------|
| Double Shift, Ctrl+Shift+A           | Search Everywhere, Find Action                                                  |
| Ctrl+mouse wheel, Ctrl+0             | Zoom the workbench, reset to 100%                                               |
| Alt+1, Alt+2, Alt+3                  | Project, Structure, Data Packs                                                  |
| Alt+4 through Alt+7                  | Problems, Run, Console, Search Results                                          |
| Ctrl+Shift+F12, Esc                  | Hide or restore tool windows, dismiss the current popup or return to the editor |
| Ctrl+Tab, Alt+Left or Right, Ctrl+F4 | Switch tabs, adjacent tab, close current tab                                    |
| Ctrl+F, Ctrl+R, F3                   | Find, replace, next match                                                       |
| Ctrl+W, Ctrl+Shift+W, Alt+J          | Extend selection, shrink selection, add next occurrence                         |
| Ctrl+D, Ctrl+Y, Ctrl+Shift+Z         | Duplicate, delete line, redo                                                    |
| Ctrl+Shift+Space, Ctrl+Q, Alt+Enter  | Smart completion, documentation, context actions                                |
| Ctrl+B, Ctrl+Alt+F7, Alt+F7          | Go to Declaration or Usages, Show Usages, Find Usages                           |
| Ctrl+Alt+Left, Ctrl+Alt+Right        | Navigate back and forward                                                       |
| Ctrl+Alt+H, Ctrl+Alt+N               | Call hierarchy, inline a standalone function call                               |
| Ctrl+Alt+L, Ctrl+Alt+Shift+T         | Format selection or file, Refactor This                                         |
| Ctrl+Alt+S                           | Settings, including appearance, editor, keymap and plugins                      |

The workbench uses a dark New UI layout with [16×16 pixel icons](docs/audit/new-ui-icons.png). Zoom
scales the entire interface, including dialogs. At 100% it selects a pixel grid for the window size.
Adjust the editor font and soft wrapping separately. Settings are stored in
`databench/settings.json` in the instance directory. See [custom live templates](docs/SNIPPETS.md)
for snippet variables and Tab navigation.

## Navigate and inspect

- Hold Ctrl and left-click a reference to open its declaration. If several packs define the same
  symbol, choose a destination. Ctrl+click a declaration or Ctrl+Shift+click a reference to see its
  usages. Ctrl+B follows the symbol at the caret.
- Ctrl+click a vanilla command name or press Ctrl+B to open its Minecraft Wiki page. Use Ctrl+click
  in the Console prompt or on an echoed command. Ctrl+B also works in the prompt. The editor
  recognizes nested commands after `execute … run` and
  `return run`. The link contains only the command name. Minecraft asks before opening the browser.
  Chinese clients use the Chinese wiki. Other languages use the English wiki.
- Click the gray usage count beside a declaration to choose a reference with the mouse or arrow keys
  and Enter. Esc dismisses the popup. Alt+F7 opens the full search, including text matches. Toggle
  **Code Vision — Usages** in **Settings → Editor**. A function or JSON resource declared by its
  path shows its count on the first line.
- Use **Navigate** or the editor context menu for callers and callees. Click a breadcrumb to select
  a JSON property, a nested command or a macro parameter.
- **Problems → File** follows the active editor. **Project Errors** runs an inspection across
  indexed files, including read-only packs. It groups errors by file. Use F5 inside the list to
  refresh it. F2 and Shift+F2 navigate the visible results.
- **Refactor This** includes copy, inline, rename, move, extract and safe delete. Shift+F6 resolves
  the symbol at the caret. Renaming a macro parameter also updates top-level keys in resolved
  literal argument compounds. Storage-backed calls require manual review. Save open edits before
  previewing a refactoring.
- The bell opens notification history. Run keeps the detailed runtime output.
- **Alt+6** opens or focuses **Console**. Press it again to hide the window. Esc dismisses
  completion or search, then returns to the editor. Right-click the stripe icon to move the window.
  The command prompt accepts commands with or without a leading slash. Tab completes a command,
  Enter sends it as the current player, and Up and Down recall history and restore your draft.
  Ctrl+Alt+E opens command history. Selecting an entry loads it into the prompt for editing.
- Console captures system messages while visible. Select text and press Ctrl+C, or right-click a
  line to copy it. Ctrl+F searches output. Enter and Shift+Enter step through matches. Scroll up to
  pause following new output. Use the toolbar to resume following or toggle soft wraps. Shift+wheel
  scrolls unwrapped lines. Ctrl+L clears output and keeps the draft and history until the workspace
  closes or the plugin is disabled.
- **Settings → Plugins** controls the
  five [bundled plugins and installed providers](docs/PLUGINS.md).

## Language coverage

- `pack.mcmeta` supports modern format ranges. The target data pack formats are 101.1 on Minecraft
  26.1.2 and 107.1 on 26.2.
- `data/<namespace>/function/**/*.mcfunction` supports command analysis, typed references,
  completion, symbol navigation, call hierarchy and previewed refactorings.
- JSON support includes tags such as `tags/function`, advancements, recipes, loot tables, predicates
  and item modifiers. Use the singular directories `advancement`, `recipe`,
  `loot_table`, `predicate` and `item_modifier`. Schema coverage varies by resource.
- Live command analysis uses the integrated server's Brigadier dispatcher. Runtime Codec checks
  cover advancements, recipes and loot tables. Static checks cannot predict every serializer, macro
  expansion, dynamic function call or mod-specific command. Review unresolved and ambiguous
  references before applying a change.

## Saving and recovery

Saving checks the original file stamp. A conflict keeps your editor dirty. Compare the external file
before reverting or saving a reconciled copy. Backups retain the five latest versions per path under
`databench/backups/<workspace>/<pack>/<relative-path>/`. To recover an older version, close the
world, preserve the current file and copy the chosen `.bak` to the original path.

Local drafts live in `databench/recovery/`. Reopen the same file in the same world to preview a
draft. Applying it is undoable and leaves saving to you. An interrupted process can lose changes
that are still queued. See [recovery and retention](docs/adr/0022-recovery.md).

## Build and install

Use **JDK 25** and the Gradle wrapper. Copy the matching JAR from
`versions/<minecraft>-<loader>/build/libs/` to the instance's `mods` directory. Include Fabric API
and Fabric Language Kotlin on Fabric, or Kotlin for Forge on NeoForge.

| Minecraft | Fabric Loader | Fabric API     | NeoForge   | Verification                               |
|-----------|---------------|----------------|------------|--------------------------------------------|
| 26.1.2    | 0.19.5        | 0.155.2+26.1.2 | 26.1.2.130 | Both builds and integrated-world workflows |
| 26.2      | 0.19.5        | 0.161.0+26.2   | 26.2.0.88  | Both builds and integrated-world workflows |

The build pins Fabric Language Kotlin 1.14.2+kotlin.2.4.21 and Kotlin for Forge 6.5.0.

```sh
./gradlew test checkArchitecture build :modules:language:test262
./gradlew :26.1.2-fabric:build :26.1.2-neoforge:build
./gradlew :26.2-fabric:build :26.2-neoforge:build
./gradlew -Ppaper :platform:paper:build
./gradlew :modules:tooling:installDist
```

## Dedicated servers and external editors

Remote workspaces are experimental. Use matching server and client mods or the opt-in Paper 26.1.2
companion. The server controls access. Grant write access only to trusted authors because a pack can
execute functions on load. Read
the [permissions, protocol limits and deployment instructions](docs/adr/0019-remote-workspace-protocol.md)
before testing. The
[multiplayer smoke tests](docs/audit/DEDICATED-SMOKE.md) used local dedicated servers and offline
development accounts.

The [standalone CLI and stdio language server](docs/adr/0020-external-tooling.md) work with local
packs outside the game. After `installDist`, run these commands from the project root.

```sh
modules/tooling/build/install/tooling/bin/tooling validate path/to/pack
modules/tooling/build/install/tooling/bin/tooling --minecraft 26.2 lsp path/to/pack
```

## Project documentation

[Design](DESIGN.md) · [Implementation plan](PLAN.md) · [Decisions](docs/adr/README.md) ·
[Verification](docs/audit/ACCEPTANCE.md) · [Release notes and limitations](docs/RELEASE-NOTES.md) ·
[References](docs/REFERENCES.md) · [Apache-2.0](LICENSE)
