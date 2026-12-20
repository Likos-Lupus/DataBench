# ADR-0019 — Remote workspace sessions over player connections

## Status

Accepted for the opt-in dedicated server adapter and Paper companion. This decision supersedes the
deferral in proposed ADR-0011. Remote release remains gated on live integration tests.

## Context and threat model

The local workspace uses a server-selected data pack root, optimistic file stamps, read-only ZIPs,
backups and atomic saves. A connected player can submit forged paths, lengths, checksums,
capabilities, repeated operations and incomplete transfers. A plugin channel can disconnect at any
time. A file mutation can finish after a lost acknowledgement.

## Decision

Use a pure JVM protocol module depending only on core. The application exposes a WorkspacePort
client and a server session per authenticated player. Fabric and NeoForge use the same raw frames as
the Paper plugin channel, databench:workspace. A transport passes the actual connection identity on
every frame and discards the session on disconnect. An operator can be authorized to read, modify or
reload by the server. WRITE and RELOAD also require READ. The adapter must check its actual server
permissions in the receiving context. Recheck the operation immediately before dispatch. Never trust
player identity, a root path, capability claims or file state asserted by a packet.

A versioned hello negotiates supported operations and creates a random session identifier.
Subsequent requests carry this identifier and increasing request numbers. Reject duplicate or stale
numbers, unknown tags, malformed UTF-8, extra data, invalid lengths, unexpected chunk order and
checksum errors. Use big-endian binary fields and SHA-256 over each complete message. Checksums
detect transfer corruption. Authentication relies on the established game connection.

Limit each frame to 24 KiB, each file to 8 MiB, the assembled message to 9 MiB, path depth to 64,
logical paths to 4 KiB, listing size to 20,000 entries, and pending requests to 16 per player. Each
direction receives one ordered partial message at a time. A partial transfer expires after 15
seconds and pending client requests time out after 30 seconds. Allow 128 logical requests and 640
frames per second per connection. Teardown drops partial transfers and fails pending futures. A
timeout never retries writes. Refresh the workspace and reconcile stamps before retrying manually.

Only validated pack-relative paths and the adapter's WorkspacePort reach disk. Directory writes and
moves use existing guarded backend operations. The server records time, connection UUID, logical
operation, path, request number and result for changes and reloads. Never expose native paths or
server exceptions on the wire. The client receives categorized errors and current conflict stamps. A
disconnect cannot revoke a mutation already accepted by the backend. Audit its final outcome.

## Alternatives

A separate TCP listener would require another authentication and deployment model. Sending a full
file as one payload would exclude plugin messaging. A transport-specific editor would duplicate
workspace logic and weaken client consistency.

## Consequences

The protocol has no Minecraft dependencies. The connection must preserve ordered frames within one
message and serialize sends. Server adapters own their backend lifetime separately from each player
session. A remote workspace has no direct server registry or command access. Namespace transactions
are not advertised as a remote capability.

## Verification plan

Exercise the binary codec and loopback workspace with fragmented messages, Unicode, failures,
replay, mismatched sender, stale stamps, malformed lengths, revoked permissions, overload and
disconnect. Run the same edit and reload on dedicated Fabric, NeoForge and Paper before release.

## Reassessment conditions

Revisit v1 for bulk indexing, persistent connections without players, new operation types or
server-side multi-file transactions. Negotiate future versions before sending a changed payload.

## Fabric and NeoForge

The dedicated adapters use Minecraft's `Commands.LEVEL_OWNERS` permission check on the server.
Transport queues bound per-tick work. Read [live verification limits](../audit/DEDICATED-SMOKE.md)
before enabling access. Integrated worlds use their local workspace directly.

## Paper 26.1.2 companion

Build with `./gradlew -Ppaper :platform:paper:build` on Java 25. The opt-in project compiles against
Paper API 26.1.2.build.74-stable. Its JAR in `platform/paper/build/libs` bundles the shared JVM
modules, Kotlin runtime and six platform-independent workspace files. Paper supplies its own API.
Install the JAR in the server's `plugins` directory and restart the server.

The plugin grants `databench.read`, `databench.write` and `databench.reload` to operators by
default. Grant write access only to trusted pack authors. Even without reload permission, an author
can change executable functions and load or tick tags that run after a future reload. An
administrator can grant read access separately. Both other grants also require read access. The
server logger records change attempts and outcomes. Backups live in
`plugins/DataBench/backups/<workspace-id>`.

Use [Server.getLevelDirectory()](https://jd.papermc.io/paper/26.1.2/org/bukkit/Server.html#getLevelDirectory())
and its direct `datapacks` child. Capture world pack metadata from
[DatapackManager](https://jd.papermc.io/paper/26.1.2/io/papermc/paper/datapack/DatapackManager.html)
at startup and after resource reloads. New directories containing a regular `pack.mcmeta` are
editable before discovery. ZIPs must be known world packs and are read-only. Perform file I/O on a
single worker with a bounded queue. Only the server thread calls player and datapack APIs.

Both ends must register `databench:workspace`. A session belongs to the exact online player instance
and ends on channel unregistration, quit, plugin shutdown or output queue overflow. Use at most
1,024 queued replies per connection and deliver up to 32 frames per server tick. Recheck read access
before forwarding queued content. A new connection must negotiate again.

Reload through `Server.reloadData()`. Accept one outstanding reload and leave five seconds between
attempts. Confirm success on a plugin-caused
[ServerResourcesReloadedEvent](https://jd.papermc.io/paper/26.1.2/io/papermc/paper/event/server/ServerResourcesReloadedEvent.html).
Fail the request after 20 seconds without confirmation. Paper reports a cause without a caller
identifier, so another plugin's overlapping reload can also satisfy that event check.
