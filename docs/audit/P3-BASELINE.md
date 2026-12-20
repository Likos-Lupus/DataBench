# P3 baseline

The last pre-P4 revision is `f013e3e874ea9898f9db9cdcb2f5c4dc1c105acd`. The starting revision for
this pass was `4553f64` (P7). No branch or tag was created. These are retrospective captures of the
archived code, taken on 2026-12-20.

## Reproduction

Export the revision with `git archive f013e3e` into an empty temporary directory. Use JDK 25. The
unmodified export passed
`./gradlew --offline --no-daemon test checkArchitecture build --max-workers=3`
in 32 seconds. Core ran 59 tests and common ran 14 with zero errors, failures or skips. Both 26.1.2
loader artifacts built.

The subsequent live runs used that temporary copy with a tick driver calling the original workspace
session, the normal DataBench screen and Minecraft's screenshot function. Run each loader's
`runClient` in its own virtual display with a disposable 1440×900 world. Use a directory pack named
`demo` containing `main.mcfunction` and `tick.mcfunction`, plus a
`frozen.zip` containing `locked.mcfunction`. Include `pack_format: 101` and both modern format
bounds `[101, 1]` in the fixture metadata.

| Loader   | Minecraft GUI scale | Capture                        | Observed result                                                        |
|----------|---------------------|--------------------------------|------------------------------------------------------------------------|
| Fabric   | 2                   | [P3 Fabric](p3-fabric.png)     | Listed, opened, saved, renamed, deleted, ZIP rejected save, clean exit |
| NeoForge | 1                   | [P3 NeoForge](p3-neoforge.png) | Same outcome                                                           |

1. Join the world. Open the workbench through the F8 handler's `openEditor` entry point. Expand
   `demo/data/demo/function`. The visible tree contains both function files.
2. Open `main.mcfunction` and capture the editor. Insert `# checked` and a line break at the start.
3. Save, rename the file to `renamed.mcfunction`, then delete that file. All three session
   operations completed without an error. Each loader retained three backup files, of 94, 104 and
   104 bytes. The deleted function was absent from the pack.
4. Open `frozen.zip/data/frozen/function/locked.mcfunction` and try to save it. Both clients
   reported `readOnly=true` and returned a `ReadOnly` error.
5. Stop the client with the editor open. The shutdown callback saw the active session and the
   subsequent leave callback saw no current session. Both Gradle invocations succeeded.

The [current acceptance record](ACCEPTANCE.md) covers the replacement editor and new features.
