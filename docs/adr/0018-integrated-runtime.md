# ADR 0018 — Integrated runtime and saved pack validation

## Status

Accepted for integrated-server development. See
the [integrated-world checks](../audit/ACCEPTANCE.md) for coverage and remaining cases.

## Context

A game world can close while validation, reload or a server command is pending. Editors can contain
newer unsaved text than the files Minecraft sees. Two enabled packs can supply the same function.
The workbench must respect the owner's actual command permissions and the active pack order.

## Decision

The application exposes `MinecraftRuntimePort`. Each language session owns a `RuntimeWorkflow`
with one foreground operation at a time. The view model handles confirmation, Save All and client
thread publication. Closing the session completes outstanding operations and prevents queued work
from targeting a different world.

Validation reads saved files through `WorkspacePort`. It analyzes files in sequence using the
workspace's bounded executor and builds a temporary index. Other packs still participate in
resolution when the user validates a single pack. The open editor index remains independent. Pack
scanning supplies metadata compatibility. Static inspections and available registry-aware Codecs
report distinct diagnostic sources. An explicit JSON pointer may supply a field range. Messages with
no reliable field retain file-level locations and raw output.

The integrated adapter uses the connected world's owner as command source and checks the dispatcher
requirement on the server thread. Completion runs with the server's function compilation permissions
and a server-backed source for argument suggestion providers. Registry snapshots enumerate the live
registry access, including modded registries, and keep immutable identifiers. Command usage in the
snapshot includes only commands visible under function permissions.

Reload follows vanilla pack discovery, preserves explicit exclusions and calls
`MinecraftServer.reloadResources`. Only a successful server reload starts a runtime capture and
index refresh. A failure while refreshing is reported separately. Reload exceptions keep their
message. A unique resource identifier can link an inferred file location.

Run accepts a logical function path. It verifies the corresponding loaded resource belongs to the
selected pack and checks that the server has compiled the function. The dispatcher receives only the
fixed function command and validated identifier. Execution uses the owner's level, position,
identity and permissions. Capture the command's feedback and return callback through a bounded
output sink. A file saved since the last reload takes effect after reloading data packs.

## Alternatives

Reading the editor index for saved validation produces diagnostics for text the server cannot see.
Using a console command source for execution bypasses player permissions. Reconstructing a function
from editor text could execute a different version from the one supplied by the active pack.

## Consequences

Saving and reloading remain explicit operations. Validation performs another workspace scan and can
report partial coverage. Repeated validation and reload requests are rejected while one is pending.
The game can log individual resource failures without failing the reload future. Server logs outside
the command feedback and exception channels are unavailable to this adapter. Closing the UI cannot
undo a reload or function already accepted by the server.

## Verification plan

Run `RuntimeWorkflowTest` for saved validation, Codec mapping, unreadable files, stale workspaces,
overlapping actions, rejected paths and failed reloads. Run `CompletionEngineTest` for command
visibility, dynamic registry data, schema context and cancellation. Build both loader cells. In a
disposable world verify owner permission changes, disabled and overlapping packs, selected function
feedback, reload failures, registry updates, and shutdown during an operation.

## Reassessment

Revisit registry capture if measured server tick time or snapshot memory exceeds the project budget.
Remote workspaces require a separately authenticated server adapter and capability negotiation.
