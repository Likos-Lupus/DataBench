# DataBench

DataBench is an in-game datapack editor for Minecraft. The MVP targets single-player worlds and
Minecraft 26.1.2 on Fabric and NeoForge.

The project currently has the P5 workbench, the P6 editor foundation, and the P7 language/index
foundation: a six-zone IntelliJ-style tool window layout, action system, configurable keymap,
Project tree with data pack actions and filtering, editor tabs and split views, Problems/Output/Run
panels, navigation breadcrumbs, and a persistent status bar. The central editor has shared document
sessions with one undo history, per-view caret/scroll/fold state, multi-caret editing, smart editing
commands, lexical highlighting for `.mcfunction` and JSON, bracket matching, lexical folding, inline
Find/Replace, persisted editor settings, and a 50% default workbench zoom.

The underlying P4 workspace remains: directory-pack editing, read-only ZIP packs, safe file
reads/writes, backups, conflict checks, create/rename/delete, modern `pack.mcmeta`, Save All, and
Revert File. P7 adds pure-JVM JSON CST and mcfunction parsing, recoverable parse issues, a versioned
Minecraft 26.1.2 schema registry, typed declarations/references, an in-memory incremental project
index, runtime-data snapshots, and server-thread Brigadier/Codec adapters. Completion UI, a
diagnostics store, hover, navigation/refactoring, and the runtime Reload workflow are not
implemented yet; in-game adapter smoke checks remain outstanding.

## Requirements

- JDK 25
- No global Gradle installation; use the wrapper

## Build

```bash
./gradlew :modules:core:test
./gradlew :26.1.2-fabric:build
./gradlew :26.1.2-neoforge:build
```

Build both Loader cells and run the verification tasks:

```bash
./gradlew clean test build checkArchitecture
```

## Layout

- `modules/core` — pure JVM document model, editing primitives, workspace primitives, and version
  profiles.
- `modules/language` — pure JVM lexers, parsers/CST, schemas, semantic model and project index.
- `modules/application` — pure JVM workspace use cases and ports.
- `modules/presentation` — pure JVM ViewModels, UI state, intents, and effects.
- `modules/common` — shared Minecraft screens, input, and game adapters.
- `platform/fabric` — Fabric entrypoint and metadata.
- `platform/neoforge` — NeoForge entrypoint and metadata.
- `versions/` — Stonecutter-generated cell directories.

## Documentation

- `PLAN.md` — phased delivery plan.
- `DESIGN.md` — product and architecture design.
- `docs/adr/` — architecture decisions.
- `docs/REFERENCES.md` — version and reference record.

## License

Apache-2.0. See `LICENSE`.
