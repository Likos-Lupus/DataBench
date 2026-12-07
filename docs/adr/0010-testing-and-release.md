# ADR-0010: Testing, CI, and Release Gates

- Status: Proposed
- Date: 2026-12-07
- Related roadmap: P1, P2, P3, P4, P5, P6
- Related ADRs: 0001, 0003, 0007, 0008

## Context

A DataBench bug may be only a display issue, or it may corrupt a user's world datapacks. Pure JVM
algorithms, Minecraft API integration, dual-Loader loading, and file safety require different
testing layers. “It launches locally” is not sufficient.

## Decision

### Automated Tests

1. `core`: JUnit 6.1.3 tests for the document model, Buffer, Undo, LineIndex, parsers, offset
   mapping, and path policy.
2. `common`: contract/integration tests for Minecraft API adapters, Codec, Brigadier, and Reload.
3. `fabric` / `neoforge`: build and load smoke tests.
4. Workspace: temporary-directory tests for symlinks, path traversal, conflicts, atomic writes, and
   backup failures.
5. Parser: golden fixtures and fixed-random-seed tests.

### Manual Tests

At the end of each phase, run the following once on Fabric and once on NeoForge:

- New worlds and existing worlds.
- Regular directory-based packs and ZIP packs.
- Chinese IME.
- Clipboard and undo/redo.
- Window scaling, fullscreen, and Alt-Tab.
- External file-modification conflicts.
- Successful and failed Reload.

### CI

Every PR must pass:

- Core tests.
- Fabric build.
- NeoForge build.
- Architecture checks.
- Dependency-version and metadata checks.

Do not force an interactive game client to start in PR CI. Game integration tests that can be
scripted should be established separately; behavior that cannot be scripted is recorded in the
manual matrix.

### Release

- `main` always remains buildable.
- A Release tag builds separate JARs for both Loaders.
- Release artifacts receive SHA-256 checksums.
- Release notes list supported Minecraft versions, Loader versions, and known limitations.
- Publish the MVP only after all P6 gates pass.
- Keep dependency upgrades separate from feature PRs.

## Consequences

- CI takes more time and maintenance than building for a single platform.
- User-data safety has reproducible tests.
- The manual matrix becomes a formal delivery record rather than an ad hoc check.

## Verification

P6-01 through P6-08 must be completed; end-to-end workflows must pass on both Loaders; no unresolved
data-loss or path-escape issues may remain.
