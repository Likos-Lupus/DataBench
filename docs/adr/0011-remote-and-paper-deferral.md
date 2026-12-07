# ADR-0011: Deferring Remote Servers and Paper

- Status: Proposed
- Date: 2026-12-07
- Related roadmap: P7+
- Related ADRs: 0001, 0002, 0007, 0009, 0010

## Context

Remote-server support and the Paper plugin change file-access, permission, and runtime boundaries.
Paper does not have the Fabric/NeoForge Loader API; the client cannot directly access a remote
server's disk. Plugin Messaging, CustomPacketPayload, or other transport mechanisms do not replace
server-side permission checks.

The old plan designed a custom protocol, chunked transfer, audit logs, and a Paper plugin before the
MVP. This would consume substantial effort on features that have not yet been validated.

## Decision

Defer both remote Dedicated Server support and Paper support until after the MVP release.

Before entering the remote phase, confirm:

1. There is a clear user need and use case.
2. The server component's installation method and support scope are defined.
3. The server permission model has been reviewed.
4. Conflict detection, atomic writes, backups, and auditing for file writes are defined.
5. Protocol handshake, version negotiation, size limits, timeouts, cancellation, and disconnect
   behavior are defined.
6. Client UI cannot bypass server-side permission checks.

Paper implements only server-side workspace and Reload capabilities. It does not duplicate the
editor or language-analysis logic.

## Alternatives

- **Implement a custom protocol from the start of the MVP**: Rejected. There is no real protocol
  consumer yet; chunking, retries, and version compatibility add substantial implementation and
  testing costs.
- **Use Architectury Networking directly**: It can handle transport between Fabric/NeoForge, but the
  Paper side still needs another transport mechanism. If adopted in the future, distinguish the
  transport layer from the pure JVM protocol layer.
- **Single-player-first MVP, remote capabilities later (Selected)**: Stabilize local contracts such
  as WorkspaceBackend and FileStamp first, then design the remote implementation based on actual
  server requirements.

## Minimum Security Requirements for a Future Protocol

- The server revalidates all paths and permissions.
- Do not trust file paths, sizes, hashes, or capability declarations supplied by the client.
- Validate all length fields before allocating memory.
- File writes use an expected stamp and reject conflicting writes.
- Set limits for individual file and request sizes.
- Provide request timeouts, cancellation, and rate limits.
- Audit records include operator, time, path, operation, and result.
- Failed remote writes must not leave partial files.
- Fully validate Paper Plugin Message contents.
- Return an explicit Unsupported result for unknown messages; they must not crash the server.

## Consequences

- The MVP does not support remote worlds.
- A separate `protocol` project and server component may be needed in the future.
- Recheck Paper API versions when entering P7; do not treat coordinates from the old roadmap as a
  permanent baseline.

## Reassessment Conditions

After the MVP release, start P7-A if user needs demonstrate that remote-server support has higher
priority than local folders, Git, or more complete JSON validation. Otherwise, continue to defer it.
