# DataBench Implementation Roadmap

> Version: 1.0-draft  
> Status: Proposed execution baseline (pending project lead approval)  
> Planning baseline date: 2026-12-07  
> Target platforms: Minecraft Java 26.1.2 · Fabric + NeoForge  
> MVP: Complete datapack editing, diagnostics, saving, and Reload workflow in single-player worlds  
> ADR index: [`docs/adr/README.md`](docs/adr/README.md)

------------------------------------------------------------------------

## 0. Document Conventions

This roadmap is a newly developed implementation plan. The previously uploaded ROADMAP is used only
as a source of project background and candidate technical information. Its phases, module list, task
order, estimates, and architectural decisions are not inherited automatically.

### 0.1 Sources of Truth

- `ROADMAP.md` defines delivery order, tasks, dependencies, and acceptance criteria.
- `docs/adr/` records product, architecture, build, and runtime decisions.
- `docs/REFERENCES.md` records dependency versions and external references.
- Actual source code, build scripts, and CI are the final sources of truth. If documentation and
  code disagree, first determine whether an undocumented decision exists, then update the
  documentation.
- Any PR that changes the MVP scope, platform support, file-safety policy, runtime dependencies, or
  module dependency direction must update the relevant ADR at the same time.

### 0.2 Task Conventions

- A Task ID (for example, `P0-03`) can be used directly as an issue title.
- Every task must produce inspectable code, tests, documentation, or a decision record.
- A task should normally correspond to one small PR. If it takes more than two days, split it into
  independently verifiable subtasks.
- Phase exit criteria may not be skipped. If a target is unreasonable, update the plan and ADR
  first.
- Estimates are rough ranges in effective person-days for one developer, not delivery commitments.
  They exclude waiting for upstream releases, code review, and environment failures.

### 0.3 General Definition of Done

A task is complete only when all of the following are true:

1. Code formatting, naming, and package structure follow the agreed conventions.
2. New logic has automated tests; in-game behavior that cannot be automated has reproducible manual
   steps.
3. Error, cancellation, and resource-release paths are handled.
4. No unapproved runtime dependencies, dynamic versions, SNAPSHOTs, or unpinned downloads are
   introduced.
5. User-visible behavior, shortcuts, file writes, and permission behavior provide understandable
   feedback.
6. Relevant ADRs, README files, test checklists, or version tables are updated.
7. Local acceptance commands succeed and PR CI passes.

------------------------------------------------------------------------

## 1. Product Definition and MVP Scope

### 1.1 Product Assumptions

DataBench is a datapack IDE that runs inside the Minecraft client. The first release prioritizes
developers who are playing a single-player world and want to edit that world's datapacks directly.

Current assumptions:

- Target version is Minecraft Java `26.1.2`.
- Fabric and NeoForge clients are supported.
- The MVP supports only world datapacks in a single-player world (Integrated Server).
- Regular directory-based datapacks are editable; ZIP datapacks are visible but read-only.
- At minimum, `.mcfunction`, JSON data files, and `pack.mcmeta` are supported.
- Core workflow: open workspace → open file → edit → diagnostics/completion → save → Reload →
  inspect the result.
- When connected to a multiplayer server, DataBench explicitly reports that the workspace is
  unavailable. It must not pretend that the local client has access to remote files.

These are product assumptions adopted by this roadmap, not established commitments inferred from a
requirements document that has not been provided. If the product target differs, update ADR-0001
first.

### 1.2 MVP User Scenarios

**Open a workspace**

1. The player enters a single-player world and opens DataBench using a keyboard shortcut.
2. DataBench identifies the current world's datapack directory.
3. The file tree lists directory-based datapacks, namespaces, and supported files.
4. ZIP datapacks are shown as read-only.

**Edit mcfunction**

1. Open an `.mcfunction` file and display line numbers, the current line, selection, and caret.
2. Keyboard input, Chinese IME, copy/paste, undo, and redo work correctly.
3. Command completion is based on the current world's command tree.
4. Parse errors point to the source file's line and column.
5. Saving writes the content to the correct datapack directory.

**Edit JSON**

1. Open a supported JSON file.
2. Syntax errors point to the exact character range.
3. Semantic validation runs for the data types explicitly listed as supported by the MVP.
4. A type without implemented semantic validation must not be reported as “validation passed”; show
   only the syntax result or “semantic validation not supported yet.”

**Reload**

1. Offer a Reload operation after a file is saved.
2. The Integrated Server performs the Reload.
3. Success, failure, and any available error information appear in the Output/Problems panel.
4. A failed Reload must not roll back or overwrite the user's files.

**External modification conflicts**

1. A file is modified by an external editor after it has been opened in DataBench.
2. Detect the version or content change before saving.
3. By default, reject the overwrite and offer reload or compare-and-retry options.
4. External modifications must never be silently lost.

### 1.3 Excluded from the MVP

- Remote file editing on Dedicated Servers and the Paper plugin.
- Arbitrary local-folder workspaces, Git, branches, diff, and commit.
- Writing to ZIP datapacks.
- Multiple Minecraft versions and a Stonecutter multi-version build tree.
- LSP Server / VS Code plugin.
- Full MCDoc, SNBT, and NBT support.
- Semantic validation for every registry and every Codec.
- Automatic execution of arbitrary commands, automatic function execution, and background autosave.
- Multiple cursors, code folding, and Minimap.

These items move to P7+ and each requires its own requirements, risk assessment, and ADR.

### 1.4 Overall MVP Acceptance Matrix

| Capability  | Required result                                                                                           |
|:------------|:----------------------------------------------------------------------------------------------------------|
| Loader      | Both Fabric and NeoForge can build, launch, and open the DataBench Screen                                 |
| Workspace   | Directory-based datapacks in a single-player world are visible; ZIP datapacks are read-only               |
| Editor      | Single caret, multiline editing, selection, line numbers, undo/redo, and clipboard                        |
| Input       | Consistent UTF-16 offsets; surrogate pairs are not corrupted; one IME commit creates one edit transaction |
| Files       | Read, create, save, rename, and delete operations have safety protections and failure feedback            |
| mcfunction  | Lexical highlighting, Brigadier parse diagnostics, and basic command completion                           |
| JSON        | General syntax diagnostics; semantic validation for at least three explicitly selected data-file types    |
| Reload      | Can trigger a real Integrated Server Reload and display the result                                        |
| Data safety | Tests cover path traversal, symlinks, external modification conflicts, and atomic-write failures          |
| CI          | Core unit tests, Fabric build, NeoForge build, and architecture checks pass                               |

------------------------------------------------------------------------

## 2. Technical Baseline

### 2.1 Recommended Versions

The following is the candidate planning baseline as of 2026-12-07. `Verified` means that public
information supports the version or compatibility range; `Gate` means it must be verified through a
real build/run during P0; `Optional` means it is not introduced in the MVP.

| Component              |      Recommended value | Status           | Notes                                                                                               |
|:-----------------------|-----------------------:|:-----------------|:----------------------------------------------------------------------------------------------------|
| Minecraft              |               `26.1.2` | Verified         | Only target version                                                                                 |
| Java                   |                   `25` | Verified         | Minecraft 26.1 requires Java 25; use JDK 25 for both the Gradle JVM and toolchain                   |
| Gradle Wrapper         |                `9.7.0` | Verified + Gate  | KGP 2.4.21's full tested upper bound is 9.7.0; Java 25 has been supported since Gradle 9.1          |
| Kotlin / KGP           |               `2.4.21` | Verified + Gate  | Aligns with both Loader runtimes; actual class loading and packaging still need verification        |
| Architectury Loom      |             `1.17.495` | Verified + Gate  | Use `dev.architectury.loom-no-remap`; Minecraft classes are no longer obfuscated starting with 26.1 |
| architectury-plugin    |              `3.5.170` | Verified + Gate  | Build plugin; does not mean the Architectury API runtime must be included                           |
| Fabric Loader          |               `0.19.5` | Verified         | Used by the official 26.1.x template                                                                |
| Fabric API             |       `0.155.2+26.1.2` | Verified         | Maven coordinate is resolvable                                                                      |
| Fabric Language Kotlin | `1.14.2+kotlin.2.4.21` | Verified + Gate  | Release file explicitly lists Minecraft 26.1.2                                                      |
| NeoForge               |           `26.1.2.130` | Verified + Gate  | Present in the Maven repository; official 26.1.x minimum is 26.1.2.99+                              |
| Kotlin for Forge       |                `6.5.0` | Verified + Gate  | Release file explicitly lists 26.1.2; Kotlin 2.4.21 runtime                                         |
| Architectury API       |              `20.1.17` | Optional         | Do not include a runtime API dependency by default in the MVP                                       |
| JUnit                  |                `6.1.3` | Verified         | Pure JVM module tests                                                                               |
| Brigadier              | Game-provided `1.3.10` | Verify classpath | Do not declare it again in pure JVM `core`                                                          |
| Gson                   | Game-provided `2.13.2` | Verify classpath | Do not declare it again in pure JVM `core`                                                          |
| kotlinx.coroutines     |     Not introduced yet | Deferred         | Matching transitive runtime versions on both sides have not been established                        |
| kotlinx.serialization  |         Do not include | Decision         | MVP does not need a cross-platform serialization framework                                          |
| Stonecutter            |               `0.10.1` | Adopted          | Multi-loader cell layout: `26.1.2-fabric` and `26.1.2-neoforge` share the same source tree          |
| Paper API              |     Not introduced yet | Deferred         | Paper is outside the MVP                                                                            |

### 2.2 Important Version-Check Conclusions

After rechecking the actual release files for Fabric Language Kotlin and Kotlin for Forge, the
compatibility conclusions in the old roadmap for these two dependencies and Minecraft 26.1.2 were
confirmed to be correct:

- The release file for Fabric Language Kotlin `1.14.2+kotlin.2.4.21` explicitly lists Minecraft
  26.1.2.
- The release file for Kotlin for Forge `6.5.0` also explicitly lists NeoForge 26.1.2 and uses
  Kotlin 2.4.21.
- Therefore, Kotlin 2.4.21 can be used as the shared compile/runtime baseline on both sides. P0 must
  still verify actual loading, dependency packaging, and class-loading behavior.

Gradle is the component that needs adjustment: the full tested Gradle range for KGP 2.4.21 ends at
Gradle 9.7.0. Gradle 9.9.3 has been released, but it is outside that KGP's full tested range. This
plan therefore pins Gradle 9.7.0 rather than 9.9.3.

Stonecutter 0.10.1 is adopted from the start. The project uses two cells,
`26.1.2-fabric` and `26.1.2-neoforge`, so the loader entrypoints can share one source tree without
maintaining two divergent Gradle builds. Stonecutter is a build-layout tool, not a second Minecraft
target: both cells resolve 26.1.2. `loom-back-compat` 0.4.3 supplies the Architectury Loom variant
and the `modImplementation` aliases used by the cell scripts. Recheck Stonecutter's requirements
before adding another Minecraft target.

### 2.3 Version Pinning Rules

1. Centralize all versions in `gradle/libs.versions.toml` or `gradle.properties`.
2. Use exact versions for external dependencies; do not use `+`, dynamic ranges, or SNAPSHOTs.
3. Use Minecraft libraries provided by the Loader only through the Loom/Minecraft classpath. Pure
   JVM `core` must not reference Minecraft classes.
4. At the end of P0, record the actual resolved coordinates, repositories, JAR manifest versions,
   and runtime results in ADR-0003.
5. Upgrade Minecraft, Kotlin, Loom, Loader, or JDK through a separate upgrade PR.
6. Do not add Gradle dependency verification metadata; the version catalog and pinned wrapper are
   the project's dependency policy.

------------------------------------------------------------------------

## 3. Architecture

### 3.1 Initial Gradle Projects

Start with three architecture modules and two Loader cells:

```text
DataBench/
├── modules/
│   ├── core/                     # Pure JVM: documents, text model, parsers, diagnostic DTOs
│   ├── common/                   # Shared Minecraft code: Screen, Widget, game adapters
│   └── probe/                    # Temporary P0 probes; removed at the end of P1
├── platform/
│   ├── fabric/                   # Fabric entrypoint, fabric.mod.json, platform adapters
│   └── neoforge/                 # NeoForge entrypoint, neoforge.mods.toml, platform adapters
├── versions/                     # Stonecutter-generated cell work directories
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/
├── docs/
│   ├── adr/
│   └── REFERENCES.md
├── settings.gradle.kts
├── stonecutter.gradle.kts
├── build.fabric.gradle.kts
├── build.neoforge.gradle.kts
├── gradle.properties
├── gradlew
└── gradlew.bat
```

Do not create a dozen Gradle modules on day one. Initially, organize `core` by package:

```text
modules/core/src/main/kotlin/<package>/
├── document/
├── diagnostic/
├── language/
│   ├── mcfunction/
│   └── json/
└── workspace/model/
```

Organize `common` around Minecraft boundaries:

```text
modules/common/src/main/kotlin/<package>/
├── bootstrap/
├── client/
│   ├── screen/
│   ├── widget/
│   ├── input/
│   └── render/
├── workspace/minecraft/
├── language/minecraft/
└── runtime/
    ├── reload/
    └── command/
```

`modules/probe` is not a product module. It exists only for P0 verification and is included in a
Loader cell only with `-Pwith_probe=true`.

### 3.2 Dependency Direction

```text
modules/core
  ↑
modules/common
  ↑
26.1.2-fabric      26.1.2-neoforge

modules/probe ──→ modules/common, modules/core   (P0 only, never a product dependency)
```

Rules:

- `modules/core` must not depend on Minecraft, Brigadier, Fabric, NeoForge, Architectury, or UI
  APIs.
- `modules/common` may depend on `modules/core` and Minecraft APIs; it must not depend on Loader
  APIs.
- The Fabric cell may depend only on `modules/common`, `modules/core`, and Fabric API.
- The NeoForge cell may depend only on `modules/common`, `modules/core`, and NeoForge API.
- The two Loader cells must not depend on each other as projects.
- `modules/probe` may depend on `modules/common` and `modules/core`, but product code must not
  depend on `modules/probe`.
- Pure business logic must not be duplicated in the two Loader entrypoints.
- `modules/common` is the composition point for shared Minecraft code; `modules/core` is the
  composition point for pure JVM logic.

### 3.3 Platform Boundaries

The Fabric and NeoForge entrypoints do only four things:

1. Register the client entrypoint.
2. Register keyboard shortcuts.
3. Create platform-adapter objects.
4. Call the initialization function in `common`.

File I/O, editor models, language analysis, diagnostics, and Reload orchestration must not be
implemented twice.

### 3.4 Thread Boundaries

- Minecraft UI, Screen, Widget, and client state are accessed only on the Client Thread.
- The Integrated Server's command tree, datapack Repository, Reload, and server state are accessed
  only on the Server Thread.
- Pure JVM work such as text editing, JSON parsing, lexical analysis, and indexing may run on a
  controlled worker executor.
- Workers must not access Minecraft Registry, Screen, or Widget objects directly.
- Worker results must carry a document version/request token. Discard the result if it is stale when
  it returns to the main thread.
- Do not run file scans, full JSON validation, or synchronous Reload operations inside render
  frames, keyboard events, or mouse events.
- Do not introduce coroutines in the MVP; use explicit executors, `CompletableFuture`, or platform
  task queues.

------------------------------------------------------------------------

## 4. Phase Overview and Dependencies

| Phase | Deliverable                                                         |     Estimate     | Prerequisites     |
|:------|:--------------------------------------------------------------------|:----------------:|:------------------|
| P0    | Technical risk validation, real version matrix, build PoCs          | 2–4 person-days  | None              |
| P1    | Four-project build, both Loaders launch, CI                         | 2–4 person-days  | P0                |
| P2    | Editable Screen editor with input and undo                          | 5–8 person-days  | P1                |
| P3    | World datapack workspace, safe file operations, file tree, and tabs | 4–7 person-days  | P1, P2            |
| P4    | mcfunction / JSON language services and diagnostics UI              | 6–10 person-days | P2, P3            |
| P5    | Complete save, validation, Reload, and result-display workflow      | 3–5 person-days  | P3, P4            |
| P6    | Stability, performance, release, and MVP acceptance                 | 3–6 person-days  | P5                |
| P7+   | Remote servers, Paper, multiple versions, Git, LSP, etc.            | Separate project | After MVP release |

Dependency graph:

```text
P0 → P1 → P2 ─┬→ P3 → P4 → P5 → P6
              └────────→ P4
P7+ is proposed only after P6 passes
```

P3 must not develop file UI in parallel with P2: the workspace interface must stabilize before the
editor connects to real files. Pure JVM parsers can be developed during the latter part of P3, but
index UI must not be implemented before the Workspace API is frozen.

------------------------------------------------------------------------

## 5. P0: Technical Feasibility and Risk Reduction

**Goal:** Use minimal PoCs to verify the build, Kotlin runtime, 26.1 GUI, single-player world file
access, and Brigadier. P0 does not build product features.  
**Estimated effort:** 2–4 person-days.

### Entry Criteria

- The actual project repository has been obtained.
- The current branch, uncommitted changes, and existing build status have been checked.
- The target has been confirmed as 26.1.2, not 26.2/26.3.

### Tasks

| ID    | Action                                                                                                                                                                                          | Deliverable                      | Acceptance                                                                                                                                           |
|:------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:---------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------|
| P0-01 | Inspect the actual repository: run `git status --short --branch` and `git log -5 --oneline`; inspect settings, wrapper, Gradle scripts, source, and License. Do not overwrite existing content. | Verification record              | List files that exist/do not exist, build status, uncommitted changes, and code that must be preserved                                               |
| P0-02 | Establish a minimal build PoC: JDK 25, Gradle 9.7.0, KGP 2.4.21, Loom no-remap 1.17.495, architectury-plugin 3.5.170, Stonecutter 0.10.1                                                        | `modules/probe/`, build scripts  | `./gradlew --version` shows the correct JDK/Gradle; a pure Kotlin module compiles; both Stonecutter cells configure                                  |
| P0-03 | Run the same Kotlin code in Fabric FLK 1.14.2 and NeoForge KFF 6.5.0 environments; cover data classes, extension functions, collections, reflection, exceptions, and standard-library calls     | Client verification logs         | Both sides launch and pass the same assertions; no linkage, metadata, or duplicate-class errors                                                      |
| P0-04 | Establish a 26.1.2 GUI spike: empty Screen, one Widget, shortcut, text input, clipboard, IME preedit/commit                                                                                     | `modules/probe/` (`ProbeScreen`) | Both sides can open/close the Screen; scaling, focus, and IME commit work; `GuiGraphicsExtractor` is used                                            |
| P0-05 | Establish a Workspace spike: obtain the datapack root directory through the Integrated Server / LevelStorage API; do not construct a `saves/<name>/datapacks` string                            | `modules/probe/`                 | Can list directory-based datapacks in the current world and distinguish ZIPs; releases handles after leaving the world; does not access other worlds |
| P0-06 | Establish a Brigadier spike: obtain the Dispatcher from the Integrated Server, test parse and completion, and confirm the function-compilation permission context                               | `modules/probe/`                 | At least 10 vanilla commands parse; completion returns asynchronously; Client Thread is not blocked                                                  |
| P0-07 | Establish a JSON/Codec spike: verify the JSON parser, Minecraft Codec/DataFixerUpper call path, and error-location mapping                                                                      | `modules/probe/`                 | One valid and three invalid examples produce reproducible results; limitations of Codec error locations are documented                               |
| P0-08 | Update ADR-0003, 0004, 0006, 0007, and 0008 based on results; lock versions and fallback strategy                                                                                               | Updated ADRs                     | Gate is marked Pass or an explicit Fail/Decision is recorded; do not enter P1 with an unresolved Kotlin Runtime failure                              |

### P0 Fallback Strategy

- If Kotlin 2.4.21 artifacts cannot run reliably on the KFF 6.5.0 Runtime, switch to Java 25 before
  production code begins. Do not hide the conflict by shading a Kotlin Runtime or copying the
  standard library.
- If Loom no-remap cannot build both Loaders reliably, pause P1 and evaluate separate Fabric Loom
  and NeoForgeGradle builds; update ADR-0002/0003.
- If a standalone Screen cannot handle IME reliably, run a second spike using a combination of
  vanilla controls. Consider Mixin only if evidence shows it is necessary.
- If the current world's datapack path cannot be obtained through the game API, do not guess the
  directory structure. Trace the 26.1 LevelStorage API and treat this as a blocker.
- If Codec errors cannot be mapped to source locations, ship syntax diagnostics and limited semantic
  diagnostics first; do not fabricate field-level locations.

### P0 Exit Criteria

1. Minimal PoCs run on both Fabric and NeoForge.
2. Kotlin Runtime compatibility has real runtime results, or a switch to Java has been explicitly
   made.
3. The 26.1.2 Screen/Widget rendering entrypoint compiles and runs.
4. The method for discovering the Integrated Server datapack directory is verified.
5. The Brigadier parse/completion path is verified.
6. The limits of JSON semantic validation are documented.
7. The relevant ADRs are updated with the verified toolchain and P0 decisions.

------------------------------------------------------------------------

## 6. P1: Build Skeleton, Dual Loader, and CI

**Goal:** Establish a stable four-project Gradle build. Both Loaders must launch to the title screen
and open an empty Screen.  
**Estimated effort:** 2–4 person-days.

### Tasks

| ID    | Action                                                                                                                                                                                                            | Deliverable                                                                | Acceptance                                                                                                       |
|:------|:------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|:---------------------------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------|
| P1-01 | Organize root settings and the architecture modules plus Stonecutter cells based on the actual repository state. Preserve valid existing content; do not copy the old document's assumption that files are empty. | `settings.gradle.kts`, `stonecutter.gradle.kts`, module/cell build scripts | `./gradlew projects` lists `:modules:core`, `:modules:common`, `:26.1.2-fabric`, and `:26.1.2-neoforge`          |
| P1-02 | Commit the Gradle Wrapper, version catalog, repository configuration, and version-pinning strategy                                                                                                                | `gradle/wrapper/*`, `gradle/libs.versions.toml`                            | `./gradlew --version` uses the pinned version; dependencies resolve from a clean cache                           |
| P1-03 | Configure `core` as a pure JVM module; add only JUnit 6.1.3                                                                                                                                                       | `modules/core/build.gradle.kts`                                            | `./gradlew :modules:core:test` does not download Minecraft or Loader artifacts                                   |
| P1-04 | Configure `common` with Loom no-remap and common source; depend only on `core`                                                                                                                                    | `modules/common/build.gradle.kts`                                          | `./gradlew :modules:common:compileKotlin` or an equivalent task succeeds                                         |
| P1-05 | Configure the Fabric cell entrypoint, `fabric.mod.json`, and Fabric dependencies                                                                                                                                  | `platform/fabric/`, `build.fabric.gradle.kts`                              | `./gradlew :26.1.2-fabric:build` succeeds; JAR metadata is correct                                               |
| P1-06 | Configure the NeoForge cell entrypoint, `neoforge.mods.toml`, and NeoForge dependencies                                                                                                                           | `platform/neoforge/`, `build.neoforge.gradle.kts`                          | `./gradlew :26.1.2-neoforge:build` succeeds; JAR metadata is correct                                             |
| P1-07 | Both entrypoints call the same `DataBenchBootstrap.initialize()`; the shortcut only opens the Screen                                                                                                              | `modules/common/`, both entrypoints                                        | Both sides can enter a world and open the empty Screen; closing returns to the game; no duplicate initialization |
| P1-08 | Establish CI: JDK 25, core tests, Fabric build, NeoForge build, and architecture checks                                                                                                                           | `.github/workflows/ci.yml`                                                 | PRs automatically run every job; any failure blocks merging                                                      |

### P1 Architecture Checks

Start with simple, maintainable checks rather than writing a convention plugin immediately:

- Forbid `net.minecraft`, `com.mojang`, `net.fabricmc`, `net.neoforged`, and `dev.architectury`
  imports in `modules/core`.
- Forbid `net.fabricmc` and `net.neoforged` imports in `modules/common`.
- Forbid `neoforge` dependencies in the Fabric cell, and `fabric` dependencies in the NeoForge cell.
- Do not allow cycles in the dependency graph.
- Checks can initially use a script or Gradle task. Extract them into `build-logic` only when
  repeated logic makes that worthwhile.

### P1 Exit Criteria

1. `./gradlew clean test build` succeeds.
2. Both Fabric and NeoForge clients launch.
3. Both sides use the same common Screen.
4. CI passes on a clean runner.
5. Build scripts contain no dynamic versions or SNAPSHOT dependencies.
6. Temporary P0 code has not leaked into product modules; retained verification logic has been
   converted into automated tests or removed.

------------------------------------------------------------------------

## 7. P2: Document Core and Usable Editor

**Goal:** First complete a reliable text editor that does not depend on language services. P2 does
not implement a file tree, remote workspace, or full language analysis.  
**Estimated effort:** 5–8 person-days.

### 7.1 Document Model Tasks

| ID    | Action                                                                                                                                                 | Deliverable                                | Acceptance                                                                                                                           |
|:------|:-------------------------------------------------------------------------------------------------------------------------------------------------------|:-------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------------------|
| P2-01 | Define `DocumentId`, `DocumentSnapshot(version,text)`, `TextRange(start,end)`, and `TextEdit`; use UTF-16 code-unit offsets consistently               | `core/document/`                           | Ranges use half-open intervals `[start,end)` and match Java String/Brigadier cursor semantics                                        |
| P2-02 | Implement a single-caret Gap Buffer; support insert, replace, delete, and snapshot                                                                     | `core/document/GapBuffer.kt`               | Compare 100,000 edits using a fixed random seed against a `StringBuilder` reference model                                            |
| P2-03 | Implement `LineIndex`: offset ↔ line/column; correctly handle LF, CRLF, isolated CR, and EOF                                                           | `core/document/LineIndex.kt`               | Tests cover empty files, no trailing newline, mixed line endings, and blank lines                                                    |
| P2-04 | Implement Undo/Redo transactions; merge continuous typing; treat paste as one transaction; clear redo after a new edit                                 | `core/document/UndoManager.kt`             | One undo reverses 30 continuous typed characters; one undo reverses a 500-character paste                                            |
| P2-05 | Implement Selection: anchor, caret, reversed selection, keyboard extension, and word/line expansion                                                    | `core/document/Selection.kt`               | Reversed and multiline selections work; ranges never exceed document bounds                                                          |
| P2-06 | Define `EditorCommand` / `Keymap`, separating keyboard semantics from the Minecraft Input API                                                          | `core/editor/`                             | Core unit tests can test movement, selection, copy, paste, undo, and redo                                                            |
| P2-07 | Implement input adaptation: receive input by code point and convert it to a UTF-16 String for insertion; caret movement must not split surrogate pairs | `common/client/input/`                     | Pasting and deleting `𠮷`, `😀`, and family emoji never leaves half a surrogate pair                                                 |
| P2-08 | Separate IME preedit from commit: preedit does not modify the document; commit is one edit transaction                                                 | `common/client/input/ImeBridge.kt`         | The document remains unchanged while composing Chinese Pinyin; after candidate selection, one undo removes the entire committed text |
| P2-09 | Implement clipboard bridging; preserve text and use/document one consistent newline policy                                                             | `common/client/input/ClipboardBridge.kt`   | Copy/paste of Chinese, emoji, LF, and CRLF text loses no content                                                                     |
| P2-10 | Implement `CodeEditorWidget`: line numbers, text, current line, selection, caret, vertical/horizontal scrolling, and clipping                          | `common/client/widget/CodeEditorWidget.kt` | Can edit 5,000 lines of text; after scaling, caret, selection, and mouse hit-testing remain aligned                                  |
| P2-11 | Implement font-advance caching; do not assume the Minecraft font is monospaced                                                                         | `common/client/render/FontMetricsCache.kt` | Measurements for `i`, `W`, Chinese text, and emoji are consistent before and after caching                                           |
| P2-12 | Implement Screen lifecycle: focus, ESC, close confirmation, and restoration of the current document after reopening                                    | `common/client/screen/DataBenchScreen.kt`  | Closing/reopening the Screen does not lose the buffer; unsaved content triggers a clear prompt                                       |
| P2-13 | Write and execute the dual-Loader manual test matrix                                                                                                   | Manual verification record                 | Input tests are completed once on Fabric and once on NeoForge                                                                        |

### 7.2 Performance Thresholds

Do not promise “stable 60 FPS on every computer” without a baseline machine. First record the test
machine's CPU, memory, resolution, GUI scale, and game frame rate, then measure:

- Time to open a 5,000-line file.
- Time to open 100 KB, 500 KB, and 1 MB text files.
- p50/p95 for caret movement, typing, deletion, and paste.
- Actual lines laid out and drawn per frame during viewport scrolling.
- GC pauses and memory-allocation trends during text editing.

First-round targets:

- For a 5,000-line file, lay out and draw only the visible region plus a small number of overscan
  lines.
- Normal typing must not trigger a full-file relayout.
- Parsing, indexing, and file I/O must not run on the render thread.
- If Gap Buffer snapshot cost becomes a bottleneck, evaluate Piece Table. Do not maintain two Buffer
  implementations without benchmark results.

### P2 Exit Criteria

1. Document-model unit tests pass and randomized edit tests are reproducible.
2. Chinese IME, clipboard, undo, and redo work on both Loaders.
3. 5,000 lines of text can be scrolled and edited.
4. Closing/reopening the Screen does not silently lose unsaved content.
5. P2 manual test steps and environment are recorded.

Do not implement: multiple cursors, folding, Minimap, semantic highlighting, or a full completion
popup.

------------------------------------------------------------------------

## 8. P3: Single-Player World Datapack Workspace and Safe File Operations

**Goal:** Connect the editor's in-memory text to real world datapacks. Establish file-safety
boundaries before exposing write operations in the UI.  
**Estimated effort:** 4–7 person-days.

### 8.1 Workspace Contract

Recommended minimal interface:

```kotlin
interface WorkspaceBackend {
    fun list(path: WorkspacePath): CompletionStage<List<FileEntry>>
    fun read(path: WorkspacePath): CompletionStage<FileContent>
    fun write(
        path: WorkspacePath,
        content: ByteArray,
        expected: FileStamp
    ): CompletionStage<WriteResult>
}
```

Do not introduce kotlinx.coroutines in the MVP just because the interface is asynchronous.
Implementations can return `CompletableFuture` or use an executor wrapper.

### 8.2 Tasks

| ID    | Action                                                                                                                                              | Deliverable                                            | Acceptance                                                                                                   |
|:------|:----------------------------------------------------------------------------------------------------------------------------------------------------|:-------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------|
| P3-01 | Define `WorkspacePath`, `PackId`, `FileEntry`, `FileContent`, `FileStamp`, and `WriteResult`                                                        | `core/workspace/model/`                                | Paths are not arbitrary absolute paths; models have explicit error types                                     |
| P3-02 | Obtain the current world's datapack directory through the game API/Integrated Server                                                                | `common/workspace/minecraft/WorldWorkspaceResolver.kt` | World A and B are never mixed; workspace becomes invalid after leaving a world                               |
| P3-03 | Enumerate datapacks: directories are editable; ZIPs can be listed but are read-only                                                                 | `common/workspace/minecraft/PackScanner.kt`            | Directory and ZIP classifications are correct; ZIP writes are disabled                                       |
| P3-04 | Implement path jail: normalize relative paths; reject absolute paths, `..`, symlinks, and escapes from the root directory                           | `core/workspace/PathPolicy.kt`                         | Temporary-directory tests cover traversal, symlinks, case differences, and nonexistent paths                 |
| P3-05 | Implement safe reads: size limit, UTF-8 decoding, unreadable-file errors, and file-type detection                                                   | `common/workspace/`                                    | Oversized files are not opened in the editor; errors are displayed instead of crashing                       |
| P3-06 | Implement safe writes: same-directory temporary file, flush, and atomic replacement; use a controlled fallback if atomic replacement is unsupported | `common/workspace/AtomicFileWriter.kt`                 | An interrupted write does not leave a partial target file; the original file can be recovered                |
| P3-07 | Implement external-change detection: compare FileStamp (size, mtime, hash) before saving                                                            | `core/workspace/VersionGuard.kt`                       | Saving after an external modification returns Conflict; overwrite is rejected by default                     |
| P3-08 | Implement backup policy: back up before overwrite; retain the most recent N copies; backup cleanup failure does not affect the primary write result | `common/workspace/BackupManager.kt`                    | Backups can be restored; insufficient disk space produces a clear error                                      |
| P3-09 | Implement file tree: World → Pack → Namespace → Registry/Folder → File                                                                              | `common/client/widget/ProjectTree.kt`                  | A 500-file fixture can be expanded; sorting is stable; ZIPs are marked read-only                             |
| P3-10 | Implement multiple tabs, dirty markers, close confirmation, and file reload                                                                         | `common/client/widget/TabStrip.kt`                     | Switching among five files does not lose buffers, undo stacks, or carets                                     |
| P3-11 | Implement file creation and basic templates; allow writes only to supported directory-based packs                                                   | `common/workspace/`, file-tree UI                      | New paths follow datapack structure; invalid paths cannot be created                                         |
| P3-12 | Implement delete/rename; confirm before the operation and restore UI state on failure                                                               | `common/workspace/`                                    | Delete/rename cannot escape the workspace; occupied paths or insufficient permissions produce clear messages |

### 8.3 File-Safety Rules

- All write operations must go through WorkspaceBackend.
- The UI must not construct or write file paths directly.
- WorkspacePath can represent only a workspace-relative path.
- `normalize()` alone is not sufficient to prevent symlink escapes; filesystem checks are also
  required.
- Check for conflicts before writing.
- Write to a temporary file first and replace the target only after the write succeeds.
- Create a backup before overwriting an existing file.
- Do not autosave.
- Initial recommended single-file limit: 8 MiB. Larger files are read-only and display the reason.
- ZIP datapacks must not be modified through the ordinary file writer.
- Release listeners, tasks, and file handles when switching worlds or destroying the Screen.

### P3 Exit Criteria

1. The current single-player world's datapack file tree is correct.
2. Directory-based packs can be read and written; ZIP packs are explicitly read-only.
3. Create, rename, delete, and save operations are protected by the path jail.
4. External-modification conflicts are never silently overwritten.
5. Atomic-write and backup fault-injection tests pass.
6. The file tree and tabs do not lose unsaved documents.

------------------------------------------------------------------------

## 9. P4: mcfunction and JSON Language Services

**Goal:** Provide real diagnostics and completion with source locations. Implement an MVP subset for
two languages first; do not implement a full language server.  
**Estimated effort:** 6–10 person-days.

### 9.1 Shared Language API

Recommended DTOs:

```kotlin
data class Diagnostic(
    val range: TextRange,
    val severity: Severity,
    val code: String,
    val message: String
)

data class CompletionItem(
    val label: String,
    val insertText: String,
    val kind: CompletionKind,
    val replacementRange: TextRange
)
```

`core` must not expose Minecraft types such as `CommandDispatcher`, `CommandSourceStack`,
`RegistryAccess`, or `JsonElement`.

### 9.2 Tasks

| ID    | Action                                                                                                                                         | Deliverable                                           | Acceptance                                                                                                               |
|:------|:-----------------------------------------------------------------------------------------------------------------------------------------------|:------------------------------------------------------|:-------------------------------------------------------------------------------------------------------------------------|
| P4-01 | Define LanguageService, CompletionRequest/Result, Diagnostic, and Location DTOs                                                                | `core/language/`                                      | DTOs have no Minecraft imports; ranges use UTF-16 half-open intervals                                                    |
| P4-02 | Implement a JSON tokenizer/parser that produces a CST with offsets; recover from missing commas, unterminated strings, and mismatched brackets | `core/language/json/`                                 | 50 valid/invalid fixtures produce stable nodes and error ranges                                                          |
| P4-03 | Establish JSON syntax-error recovery tests                                                                                                     | `core/language/json/JsonParserTest.kt`                | Input `{"a": 1,` does not throw an unhandled exception; the next expected token can be located                           |
| P4-04 | Implement mcfunction lexer: ordinary command lines, blank lines, comments, strings, macro lines, and tag lines                                 | `core/language/mcfunction/`                           | Token ranges are correct for vanilla fixtures and hand-written fixtures                                                  |
| P4-05 | Implement macro source mapping: maintain bidirectional offset mapping between expanded text and original text                                  | `core/language/mcfunction/MacroMapping.kt`            | Completion replacement ranges near macro parameters map correctly back to source text                                    |
| P4-06 | Implement Minecraft Brigadier Adapter: parse on the correct Integrated Server thread and with the correct permission context                   | `common/language/minecraft/BrigadierAdapter.kt`       | Commands such as `execute`, `function`, and `data` parse; cursor maps to source file                                     |
| P4-07 | Implement Completion request management: debounce, cancellation, request token, timeout, and stale-result discard                              | `common/language/minecraft/CompletionCoordinator.kt`  | Rapidly typing 30 times never displays stale results; UI does not wait for synchronous completion                        |
| P4-08 | Merge command completion: Brigadier syntax candidates + current-workspace function/tag candidates                                              | `core/language/`, `common/`                           | Typing `function` shows available functions; candidates are deduplicated and insertion ranges are correct                |
| P4-09 | Implement JSON semantic-validation Adapter: call available Minecraft Codec/data-loading validation for an explicit allowlist of data types     | `common/language/minecraft/CodecValidationAdapter.kt` | MVP covers at least recipes, advancements, and loot tables; valid fixtures pass and invalid fixtures produce diagnostics |
| P4-10 | Implement semantic-error location mapping; mark Codec errors that cannot be located precisely as node-level or file-level                      | `core/language/json/`, `common/`                      | Ranges actually cover the erroneous node; if no trustworthy location exists, show a file-level error                     |
| P4-11 | Implement minimal semantic highlighting: comments, strings, numbers, command tokens, and error ranges                                          | `common/client/render/SemanticHighlighter.kt`         | Computes only the visible region; scrolling does not reparse the entire file                                             |
| P4-12 | Implement CompletionPopup: virtual list, keyboard selection, Enter to accept, Esc to close, and mouse click                                    | `common/client/widget/CompletionPopup.kt`             | 1,000 candidates can be scrolled; popup does not cover the current caret line or can reposition itself                   |
| P4-13 | Implement ProblemsPanel: group by file, sort by severity, and click to navigate                                                                | `common/client/widget/ProblemsPanel.kt`               | Old diagnostics become invalid after document updates; diagnostics are cleared after a file is deleted                   |
| P4-14 | Establish golden fixtures and regression suite                                                                                                 | `core/src/test/resources/fixtures/`                   | All fixtures run after every parser change; failures report filename and offset                                          |

### 9.3 Language-Support Boundaries

MVP `.mcfunction`:

- Command tokenization, comments, and blank lines.
- Brigadier syntax parsing.
- Basic command completion.
- In-project function/tag completion.
- Macro-text source-location mapping.
- No full cross-file call graph.

MVP JSON:

- General JSON syntax diagnostics.
- Semantic validation for explicitly selected data types with available Codecs.
- Prefer mapping diagnostic locations to JSON CST nodes.
- Do not promise complete field-level validation for every Registry.
- No full MCDoc parser.
- No SNBT/NBT support.

### P4 Exit Criteria

1. `.mcfunction` syntax errors have accurate locations.
2. Command completion comes from the real game Dispatcher.
3. In-project function completion comes from the current Workspace.
4. JSON syntax errors have precise ranges.
5. At least three JSON file types have reproducible semantic-validation fixtures.
6. Stale Completion results are discarded.
7. Language analysis does not block the UI.
8. Parser and source-location mapping unit tests run in CI.

------------------------------------------------------------------------

## 10. P5: Complete Save, Validation, and Reload Workflow

**Goal:** Deliver DataBench's core value: datapacks can be saved, validated, and reloaded in the
current single-player world.  
**Estimated effort:** 3–5 person-days.

### Tasks

| ID    | Action                                                                                                                   | Deliverable                              | Acceptance                                                                                                        |
|:------|:-------------------------------------------------------------------------------------------------------------------------|:-----------------------------------------|:------------------------------------------------------------------------------------------------------------------|
| P5-01 | Define SaveCoordinator: collect dirty documents, check conflicts, validate paths, back up, and write                     | `common/runtime/save/SaveCoordinator.kt` | Every write failure has a file-level result; failures are never marked clean                                      |
| P5-02 | Run current language diagnostics before saving; by default, allow saving files with errors but warn that Reload may fail | Save UI                                  | User can choose to continue saving; text is not discarded because of diagnostics                                  |
| P5-03 | Define ReloadService: obtain the service only from the current Integrated Server; call the real resource Reload API      | `common/runtime/reload/ReloadService.kt` | Reload runs on the correct thread; button is disabled when there is no world or when connected to a remote server |
| P5-04 | Preserve Reload states: queued, running, success, failed, cancelled                                                      | `common/runtime/reload/ReloadState.kt`   | Repeated clicks do not trigger concurrent duplicate Reloads; state can be restored                                |
| P5-05 | Collect Reload results and available structured error information                                                        | `common/runtime/reload/ReloadReport.kt`  | Both success and failure are displayed; do not invent line numbers when source line information is unavailable    |
| P5-06 | Implement Output panel: time, level, message, copy, and clear                                                            | `common/client/widget/OutputPanel.kt`    | Large log volumes do not block the UI; limits and cleanup policy exist                                            |
| P5-07 | Implement Save → Validate → Reload → Report workflow                                                                     | Screen/Toolbar                           | Complete the workflow once in a real fixture world                                                                |
| P5-08 | Write failure-scenario tests: file conflict, full disk, Reload failure, world closure, and duplicate requests            | Manual verification record               | Every scenario has expected feedback; no file is silently lost                                                    |

### P5 Exit Criteria

1. After modifying an `.mcfunction`, saving produces the correct disk content.
2. After modifying JSON, diagnostics are updated after saving.
3. Reload executes on the Integrated Server.
4. Both successful and failed Reloads display a result.
5. Reload failure does not affect saved files or backups.
6. When leaving a world, background tasks are cancelled or finish safely.
7. The workflow is consistent across both Loaders.

Do not implement: automatic Reload, background scheduled Reload, automatic command execution, or
automatic function execution. Evaluate function execution as a separate P1 feature.

------------------------------------------------------------------------

## 11. P6: Stability, Performance, Release, and MVP Acceptance

**Goal:** Move from “usable in the development environment” to “users can install it, edit, and use
it safely.”  
**Estimated effort:** 3–6 person-days.

### Tasks

| ID    | Action                                                                                                                     | Deliverable                     | Acceptance                                                                        |
|:------|:---------------------------------------------------------------------------------------------------------------------------|:--------------------------------|:----------------------------------------------------------------------------------|
| P6-01 | Complete core unit tests, JSON/mcfunction golden tests, path-safety tests, and file-write fault tests                      | Test report                     | CI is fully green; failing cases are reproducible                                 |
| P6-02 | Complete Fabric/NeoForge manual matrix: new world, existing packs, multiple packs, ZIP, external modifications, and Reload | Manual verification record      | Each Loader is tested and its version, steps, and results are recorded            |
| P6-03 | Establish performance measurements: file open, scrolling, editing, diagnostics, and completion                             | `docs/performance-baseline.md`  | Hardware, GUI scale, file sizes, and p50/p95 are recorded                         |
| P6-04 | Run stability tests: repeatedly open/close Screen, switch worlds, exit game, fail Reload, and edit for a long time         | Test record                     | No persistent task leaks, stale UI, or data loss                                  |
| P6-05 | Review mod metadata, dependency declarations, minimum Loader versions, and client/server loading scope                     | Metadata for both Loaders       | Dependency declarations are consistent and minimal                                |
| P6-06 | Check License, NOTICE, third-party schema/fixture sources, and redistribution licenses                                     | `LICENSE`, `NOTICE`             | Packaged resource sources are traceable; no unauthorized copies                   |
| P6-07 | Write installation, shortcut, support-scope, known-limitations, backup-location, and feedback instructions                 | `README.md`, `CHANGELOG.md`     | A new user can install and complete the first edit by following the documentation |
| P6-08 | Establish Release workflow: build both Loader JARs, verify artifacts, generate checksums, and upload artifacts             | `.github/workflows/release.yml` | A tag build produces installable Fabric and NeoForge JARs                         |

### P6 Pre-Release Checklist

- [ ] Fabric JAR loads in a clean instance.
- [ ] NeoForge JAR loads in a clean instance.
- [ ] Users do not need to install development-time test dependencies.
- [ ] The shortcut can be changed or disabled if it conflicts with another mod.
- [ ] A clear state is shown when no world is open.
- [ ] When connected to a remote server, no usable local-file write entrypoint is shown.
- [ ] ZIP datapacks are read-only.
- [ ] External-modification conflicts are never silently overwritten.
- [ ] The pre-write backup policy is actually enforced.
- [ ] Reload errors have clear output.
- [ ] All MVP scenarios pass on both Loaders.
- [ ] README explicitly states that only Minecraft 26.1.2 is supported.

Only after all checks above pass may the release be marked as a Release Candidate. Complete at least
one end-to-end regression of a real user workflow and retain the test record.

------------------------------------------------------------------------

## 12. P7+: Expansion After the MVP

### P7-A: Dedicated Server Remote Workspace

Entry criteria:

- There are explicit user requests for editing Dedicated Server datapacks.
- The MVP's WorkspaceBackend, FileStamp, PathPolicy, and SaveCoordinator are stable.
- Server installation and permission models have been defined.

Task directions:

1. Define server components and the client/server permission boundary.
2. Define capability negotiation and version handshake.
3. Define file read/write, conflicts, chunking, checksums, and timeouts.
4. Enforce path jail, permission validation, and audit logs on the server.
5. Test protocol errors, disconnects, and reconnection.
6. Integrate-test against a real Dedicated Server.

Do not pre-create a `protocol` module or implement custom chunked transfer during the MVP.

### P7-B: Paper Plugin

Entry criteria: the Dedicated Server protocol is stable, and the Paper side only needs to provide
workspace, file, and Reload services. Paper implements server capabilities only; it does not
duplicate the editor or language analysis. `paper-api:26.1.2.build.74-stable` from the old materials
is only a candidate; recheck the official documentation and Maven repository when entering this
phase.

### P7-C: More Languages and Data Formats

Recommended order:

1. Expand JSON Codec coverage.
2. Select an MCDoc subset based on real fixtures.
3. SNBT.
4. NBT.
5. Advanced mcfunction macros and cross-file reference analysis.
6. Quick Fix, Rename, Go to Definition, and Find Usages.

### P7-D: Developer Workflow

- Arbitrary local-folder workspaces.
- Git status and diff.
- Datapack packaging/export.
- Multiple Minecraft versions.
- Stonecutter or a separate version-branch strategy.
- LSP Adapter / VS Code integration.

Do not add Stonecutter canary before multi-version support is confirmed. Once there is a real
requirement for a second version, evaluate the version tree, source overlays, and CI cost.

------------------------------------------------------------------------

## 13. Testing Strategy

| Layer                 | Test coverage                                                                                        | Execution environment        | Pass condition                                            |
|:----------------------|:-----------------------------------------------------------------------------------------------------|:-----------------------------|:----------------------------------------------------------|
| Unit                  | GapBuffer, LineIndex, UndoManager, Selection, JSON CST, mcfunction lexer, offset mapping, PathPolicy | `core:test`                  | Fixed random seed; failures are reproducible              |
| Contract              | WorkspaceBackend, FileStamp, WriteResult, Language DTOs                                              | core + fake backend          | Implementations satisfy contracts; error types are stable |
| Minecraft integration | Brigadier, Codec, Registry, Reload                                                                   | common + MC test runtime     | 26.1.2 API path passes                                    |
| Loader smoke          | Entrypoint, shortcut, Screen, metadata                                                               | Fabric / NeoForge runClient  | Both sides launch and open the UI                         |
| File safety           | symlink, `..`, absolute paths, conflicts, atomic write, backup                                       | Temporary directory + manual | No escape and no silent overwrite                         |
| UI manual             | IME, clipboard, focus, scaling, fullscreen, Alt-Tab                                                  | Both Loaders                 | Entire test matrix is recorded                            |
| End-to-end            | Edit, save, Reload, inspect world result                                                             | Single-player world fixture  | Complete workflow passes on both sides                    |
| Performance           | Open, type, scroll, diagnostics, completion                                                          | Fixed hardware               | Baselines and trends are recorded                         |

### Fixture Conventions

Keep only small, distributable, reviewable examples in `test-fixtures/`:

- One minimal datapack.
- At least two namespaces.
- `.mcfunction` files containing comments, macros, and invalid commands.
- Valid/invalid JSON for recipes, advancements, and loot tables.
- A function-reference example using tags.
- An external-modification conflict example.

Any fixture extracted from a Minecraft JAR must record its source and redistribution license. Do not
copy the entire game data directory into the repository.

------------------------------------------------------------------------

## 14. CI and Branch Rules

### 14.1 PR CI

```text
core-test:
  JDK 25
  ./gradlew :modules:core:test

loader-builds:
  JDK 25
  ./gradlew chiseledBuild

architecture:
  JDK 25
  ./gradlew checkArchitecture

full:
  JDK 25
  ./gradlew clean test build
```

Use the actual task names from the Gradle projects established in P1. If Loom's task model causes
the aggregate `build` to download dependencies repeatedly, split it into cacheable jobs, but do not
skip Loader builds just to shorten CI.

### 14.2 Caching

- Use the official `gradle/actions/setup-gradle`.
- Cache the Gradle dependency cache and Loom/Minecraft downloads.
- Do not cache user world saves.
- A cache hit does not replace build verification on a clean runner.

### 14.3 Branches and Commits

- `main` must always remain buildable.
- Name feature branches by Task ID, for example `p2-08-ime-bridge`.
- Keep each PR within one phase where possible.
- Submit dependency upgrades as separate PRs.
- A PR that violates an ADR must update the ADR first.
- Do not launch an interactive game client in PR CI; in-game verification is covered by the manual
  matrix.

------------------------------------------------------------------------

## 15. Risk Register

| Risk                                                          | Trigger signal                                                  | Impact                                                | Mitigation                                                                    |
|:--------------------------------------------------------------|:----------------------------------------------------------------|:------------------------------------------------------|:------------------------------------------------------------------------------|
| Kotlin Runtime class-loading or dependency-packaging conflict | Linkage/metadata error on NeoForge                              | May require changing implementation language          | P0-03; if it fails, switch to Java 25 before production code                  |
| Loom no-remap and Gradle combination issue                    | Gradle configuration or runClient fails                         | Blocks dual-Loader support                            | P0-02; pin a verifiable combination; Stonecutter cells are part of the layout |
| 26.1 GUI input/IME changes                                    | Preedit/commit does not reach the editor correctly              | Core experience fails                                 | P0-04; spike first; use a combination of vanilla controls if necessary        |
| 26.1 world-storage changes                                    | Manually constructed path cannot find datapacks                 | Workspace unavailable or writes to the wrong location | Resolve paths through the game API                                            |
| Incorrect Brigadier permission context                        | Valid commands are falsely rejected or permissions are too high | Diagnostic trustworthiness and security               | P0-06; use the correct function-compilation context                           |
| Codec errors lack source locations                            | Only a string error is available                                | Inaccurate JSON diagnostics                           | Map through JSON CST; downgrade to node/file-level if unreliable              |
| External file changes                                         | Saving overwrites external modifications                        | User data loss                                        | FileStamp + Conflict + Backup + Atomic write                                  |
| UI stalls on large files                                      | Input latency and frame-time degradation                        | Editor unusable                                       | Visible-line rendering, caching, background analysis, performance baseline    |
| Behavior drifts between Loaders                               | A feature fails on one Loader                                   | Release quality declines                              | Same manual matrix, dual-build CI, phase regression                           |
| Remote protocol is implemented too early                      | MVP has no usable end-to-end workflow for too long              | Scope expansion                                       | Keep remote/Paper in P7+; let real user needs trigger it                      |

------------------------------------------------------------------------

## 16. Starting Sequence: First 10 Reversible Commits

1. `docs: add repository inventory` — complete P0-01.
2. `build: add toolchain spike` — complete P0-02.
3. `test: verify Kotlin runtime on both loaders` — complete P0-03.
4. `test: add 26.1 GUI input spike` — complete P0-04.
5. `test: resolve integrated world datapack root` — complete P0-05.
6. `test: verify Brigadier integration` — complete P0-06.
7. `test: verify JSON codec validation path` — complete P0-07.
8. `docs: record architecture decisions` — complete P0-08.
9. `build: create four-project baseline` — start P1.
10. `ci: add dual-loader build matrix` — complete P1.

Each commit should be independently revertible. Before P0 passes, do not create the full module
tree, remote protocol, or language Schema pipeline.

------------------------------------------------------------------------

## 17. Items Awaiting Project Lead Confirmation

The following items do not block P0, but must be confirmed before entering the relevant phase:

1. **Is the MVP strictly limited to single-player worlds?** This roadmap assumes yes. If Dedicated
   Server support is mandatory for the first release, P3–P5 must be reordered and server components
   designed earlier.
2. **Is switching to Java 25 acceptable if the Kotlin runtime PoC fails?** This roadmap assumes it
   is, to avoid carrying version conflicts into production code.
3. **MVP JSON semantic-validation priority:** recipes, advancements, and loot tables are the initial
   choices. If users most often edit different types, adjust the allowlist before P4.
4. **Must ZIP datapack writing be supported?** The current default is read-only. Modifying ZIPs
   requires a safe rewrite, backup, and failure-recovery strategy.
5. **Release channels:** decide on Modrinth, CurseForge, and GitHub Releases in P6; this does not
   affect the early architecture.
6. **Existing project repository state:** only the old ROADMAP was provided for this planning
   exercise, not the actual source-code repository. P0-01 must inspect the real repository;
   descriptions of an “empty scaffold” in the old document must not be treated as facts.

------------------------------------------------------------------------

## 18. Change Log

| Date       | Version   | Change                                                                                                                                                    |
|:-----------|:----------|:----------------------------------------------------------------------------------------------------------------------------------------------------------|
| 2026-12-07 | 1.0-draft | Rebuilt the plan from product boundaries, technical risks, and an end-to-end delivery workflow; did not inherit the old roadmap's phases or module design |
| 2026-12-07 | 1.1-draft | Adopted Stonecutter with Fabric and NeoForge cells; moved the build to `modules/` and `platform/`; recorded the P0/P1 implementation layout               |
