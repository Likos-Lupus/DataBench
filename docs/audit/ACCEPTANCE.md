# New UI and IDE acceptance, 2026-12-20

This is a development verification record. The [archived P3 comparison](P3-BASELINE.md) and
[release notes](../RELEASE-NOTES.md) describe the starting point and remaining limitations.

## Automated verification

Linux x86-64, Temurin 25.0.5.1, Gradle 9.7.0. The following combined run completed with all 78
Gradle tasks executed. Omit `--offline` when provisioning dependencies on a new machine.

```sh
./gradlew --offline --daemon :modules:core:test :modules:language:test \
  :modules:application:test :modules:presentation:test :modules:common:test \
  test checkArchitecture :26.1.2-fabric:build :26.1.2-neoforge:build build \
  :modules:language:test262 :26.2-fabric:build :26.2-neoforge:build \
  -Ppaper :platform:paper:build --continue --max-workers=4 --rerun-tasks
```

| Gradle test target | Executions |
|--------------------|-----------:|
| core               |        101 |
| language, 26.1.2   |        138 |
| language, 26.2     |        138 |
| application        |         41 |
| presentation       |        137 |
| common             |         82 |
| protocol           |          3 |
| tooling            |          8 |
| Paper              |          5 |
| Total              |        653 |

The totals count the two language profiles separately. There were no failures, errors or skips in
the XML reports. The run included the architecture check, four loader JARs, the standalone tooling
distribution and the opt-in Paper plugin. Each mod JAR contained the matching Minecraft version
marker, loader version range, both language files and all 60 textures. The Paper artifact contained
its entry point and plugin descriptor with no packaged Bukkit or Minecraft client classes. All five
JARs passed ZIP integrity checks. Gradle reported upstream deprecations.

| Feature              | Regression coverage                                                                                                                                                             |
|----------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Workspace and editor | Shared undo, multi-caret edits, visual rows, CJK, zoom, scrolling, overflow, keymaps, dirty tabs and save-before-close conflicts                                                |
| Live analysis        | Both profile fixture suites, stale document and runtime generations, malformed JSON, schema ranges, command context, typed references, late completion and incremental outlines |
| Project edits        | Multi-pack resolution, ambiguous symbols, dynamic references, UTF-16 edits, namespace changes, collisions, extraction, rollback and external modifications                      |
| Runtime              | Saved-content validation, unambiguous source mapping, denied operations, pending requests at world close, conflicts and edits during save                                       |
| Recovery             | Interrupted write, backup and restore, queue saturation, closing a workspace with writes pending, stale draft review, reopen and isolated world IDs                             |
| Networking           | Frame and session bounds, replay, identity mismatch, revoked permissions, checksum failures, disconnect, rate limits, remote workspace round trips and queued sends             |
| External tools       | CLI archive round trip and bad inputs, catalog provenance and diffs, framed stdio requests, versioned overlays, Unicode, edit capability checks                                 |

Regenerating textures with `java -Djava.awt.headless=true tools/GenerateIcons.java` reproduced all
60 PNGs byte for byte. Each image uses 16×16 RGBA pixels with only 0 and 255 alpha.
See [the enlarged grid](new-ui-icons.png). English and simplified Chinese resources each have 481
keys with matching placeholder counts.

## Symbol navigation

The navigation pass used a Fabric 26.1.2 client on Xvfb and a separate loopback server. The
temporary client driver sent screen input events and checked the selected paths and ranges. The
function jump also used keyboard and mouse input through X11 on the isolated display. The test left
server data unchanged.

- The [editor](navigation-vision.png) showed four usages for a function and two for its scoreboard
  objective. Three function tags and one command referenced the function. Ctrl+click on a JSON
  string delimiter stayed in the file. A plain click moved the caret. Ctrl+click on the second ID on
  the same line opened that ID's definition.
- The [usage popup](navigation-usages.png) opened at the count. Down and Enter selected the second
  result. The JSON selection contained only `demo:large`. Back and Forward restored the two
  positions. Ctrl+Alt+F7 showed usages, Esc dismissed them, Ctrl+B at the declaration showed them
  again and Alt+F7 opened the full search.
- Holding Ctrl over a [function reference](navigation-control.png) underlined the ID and displayed
  its destination below the line. Left-click opened the function. Ctrl+click on a scoreboard
  reference selected its declaration. Ctrl+click there
  opened [the two objective usages](navigation-objective.png). Enter selected the first.

## Console and command links

The dedicated Fabric 26.1.2 smoke test used a disposable server on loopback and a 1440×900 client on
an isolated Xvfb display. Both English and simplified Chinese clients were exercised. The command
history, toolbar and error checks used Chinese.

- Holding Ctrl over [the command name](ide-command-wiki.png) showed its localized Minecraft Wiki
  address. Ctrl+click opened the Minecraft confirmation dialog. Esc returned to the same file. The
  test did not launch an external browser. Ctrl+click on the function argument still navigated to
  its local definition.
- Alt+6 opened the [docked Console](ide-console.png) alongside the editor. Tab completed `/lis` to
  `/list`. Enter sent the command as the player. The server returned the player list and answered
  `time query gametime`. Ctrl+click on the echoed `/list` opened a Chinese Wiki confirmation without
  executing it again.
- Selecting an entry from [command history](ide-console-history.png) populated the prompt without
  executing it. The wrap button, output selection and copy,
  [Ctrl+F](ide-console-find.png), Esc, Ctrl+L, Up and Down, hiding and reopening preserved the
  editor text. Ctrl+B in the prompt opened a confirmation without sending the draft.
- Moving Console to the right kept completion above its prompt.
  A [narrow window](ide-console-more.png)
  provided the toolbar actions through a menu. An invalid timeline yielded
  [red server feedback](ide-console-error.png). Changing zoom preserved the command draft. Disabling
  the plugin removed the stripe entry and cleared the session.

## Editor, inspections and plugin checks

The follow-up used disposable 26.1.2 worlds under Xvfb on both Fabric and NeoForge. The client
loaded five bundled plugins and a sample service provider included in the test class path. This
verifies discovery in the development runtime. The packaged artifacts exclude the sample. A
separately distributed third-party mod was outside this check.

- The [File tab](ide-file.png) shows an unresolved function in the active editor. Running
  [Project Errors](ide-project.png) inspected 12 files. F2 opened the error in a JSON document under
  the read-only ZIP pack.
- Ctrl+Tab in Settings reached [Plugins](ide-plugins.png).
- On Fabric, Shift+F6 opened a [macro rename preview](ide-refactor.png) for two placeholders and an
  argument key in a different file. The preview was cancelled. Both Ctrl+B and Ctrl+click navigated
  from the caller to the macro function. Ctrl+0 restored the page to 100%. Clicking the Project
  Errors tab with the logical canvas scaled by two-thirds launched the inspection. After disabling
  the Console plugin, Alt+6 left the editor open. Automated backend tests covered applying the edit,
  a dynamic argument conflict, copying a resource and preserving CRLF on inline.

The 26.2 loader builds and the language tests cover the new code. The following cross-version
gameplay checks were recorded during the earlier workbench pass.

## Integrated worlds

Test clients ran in isolated Xvfb displays with a 1600×1000 framebuffer and software rendering. Each
loader had a separate temporary game directory and disposable world. The 26.2 runs upgraded copies
of the 26.1.2 test world after making backups. The packs used the matching format bounds. No player
pack was used for edits.

| Game   | Loader   | Registry count | Command roots | Outcome |
|--------|----------|---------------:|--------------:|---------|
| 26.1.2 | Fabric   |            141 |            71 | Passed  |
| 26.1.2 | NeoForge |            154 |            78 | Passed  |
| 26.2   | Fabric   |            142 |            71 | Passed  |
| 26.2   | NeoForge |            155 |            78 | Passed  |

The client driver ran only in temporary source copies. It called the workbench opening handler,
expanded project paths, opened files, dispatched Minecraft key and character events and invoked
registered actions. The common four-cell run invoked review callbacks directly after checking the
preview. It did not test mouse hit boxes or physical F8 input. Reproduce the same sequence using the
shortcuts in the [README](../../README.md).

1. Join a disposable world with commands enabled. Open DataBench, list directory pack `demo`
   and read-only `frozen.zip`. Open `data/demo/function/main.mcfunction`. Use a comment, a
   `say Hello, world!` line, `execute as @a at @s run function demo:tick` and `say Ready`.
2. Complete `say` with Ctrl+Space and inspect the usage line and Problems. The fixture yielded
   `say` and two diagnostics. Open Find, focus Project, return to the editor, split right, type X
   and undo. Close one split with Ctrl+F4. One tab remained. Open Find Action and Settings.
3. Open `data/demo/tags/function/pulse.json` containing `{"values":["demo:tick"]}`. Ctrl+Alt+L
   formatted the tag. Save All, then use Ctrl+B from the caller. The target was
   `tick.mcfunction`. Alt+F7 found the command at 3:34 and the tag entry at 3:9.
4. Rename the function to `demo:renamed`. Inspect the move and two reference edits. Insert
   `# checked` above `say Welcome!` in the renamed file. Save All. All three tabs were clean. Verify
   the bytes outside the running client. The old file was absent, the new file contained both lines,
   and both the caller and tag referenced the replacement ID on all four targets.
5. Validate the directory pack. Seven saved files included metadata, two functions, a tag, a
   shapeless recipe, an empty loot table and an advancement with an impossible trigger. All three
   Codec checks passed. There were no errors and one unused-function warning.
6. Reload packs. The runtime snapshot and index refreshed. Run the selected function. The Run panel
   reported `function demo:renamed` and the game confirmed execution under the test player.
7. Try typing X in the ZIP function. It remained read-only and its text remained `say Locked`. Stop
   the client with the editor open. All four clients shut down successfully.

The loader-specific registry and command counts differ. NeoForge 26.2 also displayed a Kotlin for
Forge warning about its deprecated logo metadata. The virtual display reported an unavailable
standard cursor on some screens. Offline development accounts could not sign in to Realms. None of
these prevented an integrated-world workflow.

## Display and input

- 26.1.2 ran at 1440×900 with GUI scale 2 on both loaders.
  See [Fabric completion](fabric-workbench.png)
  and [NeoForge rename](neoforge-rename.png).
- The Chinese runs exercised NeoForge at scale 1 and Fabric at 1080×720, scale 3. The latter used
  the small-window layout. A further Fabric pass at 1440×960, scale 4 captured the
  [Chinese workbench](fabric-zh-cn.png), [action search](find-action.png) and
  [preedit overlay](ime-preedit.png).
- The Find Action model returned all 94 registered action IDs. Ctrl+W expanded the selection and
  Ctrl+Shift+W restored the original caret. A simulated preedit was cancelled using Esc without
  closing the IDE. Committing 你好 and pressing Ctrl+Z once restored the initial text. Copying
  Welcome and pasting through the virtual display clipboard also undid in one step.
- In the final [NeoForge Chinese pass](neoforge-zh-cn.png), copying Welcome and pasting at two
  carets changed both lines. One undo restored them. The rename preview focused Apply. Reload and
  Run initially focused Cancel. Tab then Enter confirmed each operation through the actual buttons.
  The renamed function ran successfully. The driver still selected some files and actions through
  workbench APIs.
- Native OS input method candidates, every monitor and zoom combination, mouse-only workflows, every
  individual action in its enabled context, all transient error states, and rapid world switching
  still require manual checks. The game tests delivered preedit and character events directly to
  Minecraft. The tests did not control a desktop input method.

## Timing observations

The two primary 26.1.2 runs used English and GUI scale 2. Both 26.2 runs used Chinese at GUI
scale 2. These are individual measurements under shared load. The initial index interval includes
runtime capture and scheduling. Editor times measure CPU work in the renderer's extraction call,
excluding GPU presentation, and include both split views as individual samples. The command
measurements include 23 server-thread batches per run with one to four lines.

| Client          | Initial index ms | Editor samples | Median ms | p95 ms | Slowest command batch ms |
|-----------------|-----------------:|---------------:|----------:|-------:|-------------------------:|
| Fabric 26.1.2   |          179.090 |            381 |     0.086 |  0.510 |                    4.688 |
| NeoForge 26.1.2 |           97.993 |            631 |     0.101 |  0.329 |                    2.672 |
| Fabric 26.2     |          375.322 |            164 |     0.220 |  1.087 |                    8.939 |
| NeoForge 26.2   |          276.875 |            226 |     0.149 |  1.099 |                    6.760 |

A separate Chinese NeoForge 26.1.2 run had a 44.856 ms batch. These small fixtures cannot establish
worst-case server tick time or frame rate. See [large workspace benchmarks](P14-LANGUAGE.md)
for JFR measurements under controlled heap limits.

## Dedicated servers and external clients

The [dedicated multiplayer smoke tests](DEDICATED-SMOKE.md) passed in six read/write configurations
and two read-only Paper sessions. Separate client and server JVMs exchanged real game traffic over
loopback. All eight servers stopped normally. The checks included permission changes, save
conflicts, reload, command feedback, reconnect, 96 audit records and 24 byte-for-byte backup
comparisons. The accounts used offline mode.

The packaged CLI created and validated three-file example packs under both profiles with no
diagnostics. A 26.1.2 ZIP export and reimport preserved all bytes. Headless Neovim 0.12.6 started
the distributed stdio server on the example pack. From the load tag it obtained the load function
definition, references and formatting edits. Replacing the tag ID with
`example:missing` in the editor produced an unresolved-function diagnostic. Restoring the ID cleared
it, and the server shut down normally. The client did not write its overlay to disk.
