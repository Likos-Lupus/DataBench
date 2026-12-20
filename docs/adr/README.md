# DataBench Architecture Decision Records

This directory records DataBench product, architecture, build, runtime, and release decisions.

## Status Conventions

- **Proposed**: A recommended approach awaiting project-lead approval or completion of the relevant
  verification task.
- **Accepted**: Approved; subsequent implementation must follow it.
- **Superseded**: Replaced by a later ADR.
- **Rejected**: Evaluated but not adopted.

Do not delete ADRs or overwrite historical conclusions. When a decision changes, create a new ADR
and mark the old ADR as Superseded.

## ADR Index

| ADR                                                  | Title                                     | Current status | Primary impact                                               |
|:-----------------------------------------------------|:------------------------------------------|:---------------|:-------------------------------------------------------------|
| [0001](0001-product-scope-and-mvp.md)                | Product Scope and MVP Boundary            | Proposed       | Single-player first; no remote server in MVP                 |
| [0002](0002-platform-topology.md)                    | Dual-Loader Platform Topology             | Accepted       | common + Fabric + NeoForge, with thin platform entrypoints   |
| [0003](0003-build-toolchain-and-kotlin-runtime.md)   | Build Toolchain and Kotlin Runtime        | Accepted / P0  | JDK, Gradle, Kotlin, Stonecutter, and Loader versions        |
| [0004](0004-project-layout-and-module-boundaries.md) | Project Layout and Module Boundaries      | Accepted / P1  | Three modules plus two Loader cells (amended by 0012)        |
| [0005](0005-document-model-and-text-offsets.md)      | Document Model and Text Offsets           | Proposed       | UTF-16 offsets, Gap Buffer, single caret                     |
| [0006](0006-minecraft-ui-and-input.md)               | Minecraft UI and Input                    | Accepted / P0  | GuiGraphicsExtractor, IME, clipboard                         |
| [0007](0007-workspace-and-file-safety.md)            | Workspace and File Safety                 | Accepted / P0  | Current-world datapacks, path jail, atomic writes            |
| [0008](0008-language-analysis.md)                    | Language Analysis Strategy                | Accepted / P0  | Brigadier, JSON CST, Codec                                   |
| [0009](0009-threading-and-async.md)                  | Threading and Async Model                 | Proposed       | UI/Server/worker boundaries; no default coroutine dependency |
| [0010](0010-testing-and-release.md)                  | Testing, CI, and Release Gates            | Proposed       | Dual-Loader, data-safety, and end-to-end tests               |
| [0011](0011-remote-and-paper-deferral.md)            | Deferring Remote Servers and Paper        | Proposed       | Remote protocol, Paper, LSP, etc. excluded from MVP          |
| [0012](0012-application-and-presentation-layers.md)  | Application and Presentation Layers       | Accepted / P4  | Pure-JVM use cases and MVVM state; common is the adapter     |
| [0013](0013-workbench-chrome-and-actions.md)         | Workbench Chrome, Tool Windows, Actions   | Accepted / P5  | Six-zone tool windows, action system, keymap, settings       |
| [0014](0014-editor-document-view-and-rendering.md)   | Editor Document/View Ownership, Rendering | Accepted / P6  | Shared document undo, per-view state, language module        |
| [0015](0015-language-engine-and-project-index.md)    | Language Engine, Schema and Project Index | Accepted / P7  | Typed parsers/semantics, in-memory index, runtime snapshots  |
| [0016](0016-live-workbench-analysis.md)              | Live Workbench Analysis                   | Accepted / P8  | Analysis snapshots and cancellation                          |
| [0017](0017-workspace-edits.md)                      | Workspace Edits                           | Accepted / P9  | Preview, conflict checks and rollback                        |
| [0018](0018-integrated-runtime.md)                   | Integrated Runtime                        | Accepted / P11 | Saved validation, reload and execution                       |
| [0019](0019-remote-workspace-protocol.md)            | Remote Workspace Protocol                 | Accepted / P12 | Authenticated sessions and Paper companion                   |
| [0020](0020-external-tooling.md)                     | External Tooling                          | Accepted / P13 | CLI, versioned catalogs and stdio LSP                        |
| [0021](0021-version-profiles.md)                     | Version Profiles                          | Accepted / P13 | Minecraft 26.2 and four build cells                          |
| [0022](0022-recovery.md)                             | Recovery                                  | Accepted / P14 | Draft recovery and interrupted writes                        |
| [0023](0023-workbench-plugins.md)                    | Workbench plugins                         | Accepted       | Client providers, extension points and lifecycle             |

## Decision Rules

1. Changes that affect user-data safety, platform boundaries, runtime dependencies, or public
   interfaces require an ADR.
2. Every ADR must list context, alternatives, decision, consequences, and verification method.
3. Before a P0 Gate passes, the related technical assumption must not be described as “verified.”
4. If implementation deviates from an Accepted ADR, update the ADR or create a replacement ADR
   first.
5. A dependency-version update does not automatically require a new ADR. However, changes to the
   Kotlin Runtime, Minecraft version, Loader topology, or major build-tool version must trigger an
   evaluation of ADR-0003.
