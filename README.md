# DataBench

DataBench is an in-game datapack editor for Minecraft. The MVP targets single-player worlds and
Minecraft 26.1.2 on Fabric and NeoForge.

The project currently has the P4 architecture: a shared document model and editor, a world datapack
file tree, directory-pack editing, read-only ZIP packs, tabs, safe file reads/writes, backup and
conflict checks, create/rename/delete operations, modern `pack.mcmeta` handling, Save All, and
Revert File. The workspace orchestration now lives in pure-JVM application and presentation modules.
Language services and the Reload workflow are not implemented yet.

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

- `modules/core` — pure JVM document model, workspace primitives, and version profiles.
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
