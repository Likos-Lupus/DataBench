# ADR-0002: Dual-Loader Platform Topology

- Status: Accepted / P1
- Date: 2026-12-07
- Related roadmap: P0, P1, P2, P3, P5
- Related ADRs: 0001, 0003, 0004, 0006

## Context

DataBench must support both Fabric and NeoForge. Most features (editor, document model, language
services, and workspace UI) should not be implemented twice because the Loader differs. However, the
two Loaders have different entrypoints, event registration, dependency declarations, and metadata.

Starting with 26.1, Minecraft classes are no longer obfuscated. Architectury Loom requires
`loom-no-remap` for this version line. The Architectury API runtime library and the Architectury
Loom build plugin are different concepts; adopting Loom does not mean the Architectury API must
automatically be added as a runtime dependency.

## Decision

Use three architecture modules and two Stonecutter Loader cells:

- `modules/core`: pure JVM.
- `modules/common`: shared Minecraft code.
- `modules/probe`: temporary P0 verification code; never a product dependency.
- `26.1.2-fabric`: Fabric entrypoint and platform adapters.
- `26.1.2-neoforge`: NeoForge entrypoint and platform adapters.

The two platform entrypoints are responsible only for initialization, shortcut registration, and
platform-specific adapters. Shared UI and business logic belong in `modules/common` or
`modules/core`. The cells are build projects, not separate source modules.

The MVP uses Architectury Loom no-remap as its build foundation. Do not add an Architectury API
runtime dependency by default. Introduce it through an ADR change only when a specific feature
actually needs a cross-platform event or capability provided by that API.

## Alternatives

### A. Completely Separate Fabric and NeoForge Projects

Advantages: The platform boundary is clearest.

Disadvantages: Shared UI, editor, and business logic are likely to be duplicated; the two
implementations will gradually drift apart.

### B. Shared Modules + Two Loader Cells (Selected)

Advantages: Shared code is centralized; Loader entrypoints remain thin; the structure follows the
common / fabric / neoforge project layout recommended by Architectury 26.1.x documentation.

Disadvantages: Build configuration must correctly handle common sources and the classpaths for both
platforms; Loom is experimental and must be pinned and validated through P0.

### C. One Loader as the Primary Implementation, the Other Through a Compatibility Layer

Advantages: Initial configuration may be simpler.

Disadvantages: It cannot guarantee that the two Loaders' APIs and lifecycles are consistent; the
compatibility layer may become a long-term maintenance burden.

## Constraints

- `core` must not import Minecraft or Loader types.
- `common` must not import Fabric or NeoForge types.
- Fabric and NeoForge must not have project dependencies on each other.
- Do not use reflection in shared code to detect the Loader.
- Platform differences must be expressed through narrow interfaces or platform-specific adapters.
- Do not move all business logic into Loader entrypoints just to avoid a few lines of
  platform-specific code.

## Consequences

Positive: The editor and language services have one implementation; Loader differences are tested at
the boundary; future Paper support does not require introducing Paper API into `common`.

Negative: The Loom configuration for the common project must be validated in P0/P1; some lifecycle
and event handling requires platform adapters rather than direct calls to Architectury API.

## Verification

P0-02 validates the no-remap build; P1-05/P1-06 validate the JARs for both sides; P1-07 validates
that both entrypoints open the same Screen; P6 validates behavioral consistency across both sides.
