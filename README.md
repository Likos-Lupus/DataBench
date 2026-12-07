# DataBench

DataBench is an in-game datapack editor for Minecraft. The MVP targets single-player worlds and
Minecraft 26.1.2 on Fabric and NeoForge.

The project currently has the P2 text editor: a shared document model, keyboard and mouse editing,
selection, undo/redo, clipboard and IME handling, and a dual-Loader editor screen. The datapack
workspace, language services, and save/reload workflow are not implemented yet.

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
./gradlew clean test build
```

## Layout

- `modules/core` — pure JVM document model and language tooling.
- `modules/common` — shared Minecraft screens, input, and game adapters.
- `platform/fabric` — Fabric entrypoint and metadata.
- `platform/neoforge` — NeoForge entrypoint and metadata.
- `versions/` — Stonecutter-generated cell directories.

## Documentation

- `ROADMAP.md` — phased delivery plan.
- `docs/adr/` — architecture decisions.
- `docs/REFERENCES.md` — version and reference record.

## License

Apache-2.0. See `LICENSE`.
