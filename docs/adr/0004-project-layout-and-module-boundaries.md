# ADR-0004: Project Layout and Module Boundaries

- Status: Accepted / P1; module set amended by ADR-0012 (P4)
- Date: 2026-12-07
- Related roadmap: P1, P2, P3, P4
- Related ADRs: 0002, 0003, 0009

## Context

The old roadmap created more than ten Gradle modules from the start and required explicit API mode
in every module. Its goal—using compilation-unit boundaries to prevent architectural decay—is
reasonable. However, creating many modules before the domain model and APIs have stabilized
increases the complexity of build scripts, dependency graphs, test configuration, and published
classpaths.

Kotlin `internal` is scoped to a module/compilation unit, not a package. That does not mean the
project needs a dozen Gradle subprojects on day one. Package-level rules, architecture tests, and a
smaller number of projects can enforce boundaries initially.

## Decision

> P4 note: ADR-0012 adds `modules/application` and `modules/presentation`. The P1 decision to
> start with three modules remains the historical starting point; the current module graph is
> defined by ADR-0012.

Start with three architecture modules and two Stonecutter Loader cells:

- `modules/core`: pure JVM document model, text processing, diagnostic DTOs, and language parsers.
- `modules/common`: shared Minecraft code, UI, and game-service adapters.
- `modules/probe`: temporary P0 verification code. It is not a product module and is removed at the
  end of P1.
- `26.1.2-fabric`: the Fabric entrypoint, metadata, and Fabric adapters, built by
  `build.fabric.gradle.kts`.
- `26.1.2-neoforge`: the NeoForge entrypoint, metadata, and NeoForge adapters, built by
  `build.neoforge.gradle.kts`.

The cells are build projects created by Stonecutter; they are not source-architecture modules. Their
source sets point at `platform/fabric` and `platform/neoforge`, while shared code stays in
`modules/`.

Organize `core` internally by domain package rather than creating a Gradle subproject for each
feature. Organize `common` into packages by context, such as Screen, Workspace, Language, and
Runtime.

Do not create `build-logic`, `application`, `protocol`, `paper`, `index`, `refactor`, or similar
projects yet. Split them only when a concrete requirement appears and a compilation boundary
provides a benefit.

## Alternatives

### A. One Large Module

Advantages: Simple initial build.

Disadvantages: Pure JVM code can accidentally depend on Minecraft; tests are difficult to run
without the game.

### B. More Than Ten Gradle Modules (Not Adopted as the Initial Layout)

Advantages: Strong compile-time boundaries and independently testable modules.

Disadvantages: Fixes many APIs and dependencies before domain boundaries are validated, creating
high maintenance costs.

### C. Three Modules plus Two Loader Cells (Selected)

Advantages: Establishes a real boundary between pure JVM and Minecraft code; gives the two Loaders
separate entrypoints and Stonecutter cells; manages internal domains through packages and test rules
first.

Disadvantages: Kotlin `internal` declarations inside `core` are visible to other packages in the
same module, so architecture checks are needed to maintain boundaries. Stonecutter adds build-tool
configuration that must be maintained alongside the source modules.

## Dependency Rules

```text
modules/core
  ↑
modules/common
  ↑
26.1.2-fabric      26.1.2-neoforge

modules/probe ──→ modules/common, modules/core   (P0 only)
```

- `modules/core` does not depend on any Loader or Minecraft API.
- `modules/common` depends on `modules/core`.
- The Fabric and NeoForge cells depend on `modules/common`; project dependencies are routed so the
  NeoForge development launch sees the transformed common classes.
- The Loaders have no dependency on each other.
- `modules/probe` may depend on `common` and `core`, but no product project may depend on `probe`.
- Circular dependencies are forbidden.
- Shared business logic must not be placed in platform entrypoints.

## When to Split a Module

Consider splitting only when at least one of the following is true:

1. A domain needs an independent pure JVM testing and reuse boundary.
2. The domain has a stable, small public API and its internal implementation needs compile-time
   hiding.
3. Dependency checks show that the domain must be isolated from other domains.
4. A module must be reusable by Paper, a CLI, or another product without loading Minecraft.

A split must provide a package-migration checklist, new-module responsibilities, dependency
direction, proof that tests remain equivalent before and after migration, and updated architecture
checks.

## Consequences

Positive: P1 establishes a buildable product faster; pure JVM tests do not need Minecraft; both
Loaders share one source tree; the project does not commit to a large number of facades prematurely.

Negative: Architecture tests are needed to constrain `core`; if domains grow rapidly, a later
module-splitting migration will be required; the temporary probe module must be removed from the
default product build before P1 is considered complete.
