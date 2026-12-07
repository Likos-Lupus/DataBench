# ADR-0001: Product Scope and MVP Boundary

- Status: Proposed
- Date: 2026-12-07
- Related roadmap: P0–P6
- Related ADRs: 0002, 0007, 0011

## Context

DataBench is defined as a datapack IDE running inside the Minecraft client. The old plan covered
single-player worlds, Dedicated Servers, Paper, a remote file protocol, arbitrary local folders,
Git, and multi-version support at the same time. These goals are related, but they are not
prerequisites for delivering the first usable release.

If the first release tries to solve client UI, remote permissions, network protocols, Paper APIs,
filesystem abstraction, and multi-version builds at once, the team will incur substantial
infrastructure costs before users can complete the “edit and Reload” workflow.

There is currently no separate product requirements document and no actual source-code repository
available for inspection. This ADR therefore adopts verifiable MVP assumptions rather than treating
every feature in the old roadmap as an approved requirement.

## Decision

The MVP supports only:

1. Minecraft Java 26.1.2.
2. Fabric and NeoForge clients.
3. The Integrated Server in a single-player world.
4. The current world's datapack directory.
5. Editable regular directory-based datapacks; ZIP datapacks are read-only.
6. `.mcfunction`, JSON, and `pack.mcmeta`.
7. A complete workflow for saving, diagnostics, basic completion, and Reload.

The MVP does not support remote writes to Dedicated Servers, Paper, arbitrary local directories,
Git, multiple versions, LSP, SNBT/NBT, or full MCDoc.

When connected to a remote server, the editor must show that the workspace is unavailable. It must
not mistake a local world path for a remote server path.

## Alternatives Considered

### A. Plan for Every Goal at Once

Advantages: Looks comprehensive and allows a unified architecture to be designed early.

Disadvantages: Introduces protocols, permissions, auditing, and multi-platform runtimes before
requirements are validated; significantly expands the MVP schedule and failure surface.

### B. Single-Player First, Remote Capabilities Later (Selected)

Advantages: Validates the core value of the editor, file safety, language services, and Reload
first; WorkspaceBackend preserves a future replacement point.

Disadvantages: Server components and protocols must be added later; the first release cannot claim
multiplayer-server support.

### C. Build Only a Plain-Text Editor, Without Reload

Advantages: Simplest initial implementation.

Disadvantages: Does not validate DataBench's main differentiator compared with external editors;
users still need to leave the game to validate their work.

## Rationale

A single-player world is the smallest product boundary that can be validated end to end. It allows
the team to verify whether the game API, world datapack path, file-write safety, Brigadier, and
Reload can form a reliable workflow together.

Remote service support is not simply a matter of replacing a file path with a network request. It
adds permissions, authentication, protocol versions, disconnects, retries, auditing, and conflict
handling. It should therefore be designed after the local workspace contract is stable.

## Consequences

### Positive

- The MVP delivery boundary is clear.
- File access and Reload can both be reproduced in a local environment.
- No custom network protocol needs to be maintained in the MVP.
- Paper does not impose dependencies on the client modules.

### Negative

- The first release cannot edit remote-server datapacks.
- Read-only ZIP packs may limit some users.
- Remote capabilities of WorkspaceBackend must be reassessed in a later phase.

## Verification

P0-05 must prove that the current Integrated Server can safely provide the current world's datapack
directory. P5 must prove that saving and Reload work in a single-player world. P6 must complete
end-to-end acceptance separately on Fabric and NeoForge.

## Reassessment Conditions

If the project lead confirms that Dedicated Server support is a hard requirement for the first
release, this ADR must not be silently expanded. Create a replacement ADR, redesign the server
components, permissions, and network boundaries, and re-estimate P3–P6.
