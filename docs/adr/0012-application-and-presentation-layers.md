# ADR-0012: Application and Presentation Layers

- Status: Accepted / P4; amended in P6 (editor ViewModel)
- Date: 2026-12-08
- Related roadmap: P3, P4, P5, P6
- Related ADRs: 0002, 0004, 0006, 0007, 0009

## Context

P3 delivered a working workspace, but `WorkspaceSession` owned tab state, file operations,
templates, asynchronous orchestration, and UI messages at the same time. `DataBenchScreen` also
decided which operations were enabled and when a screen should be recreated. This made the workflows
difficult to test without Minecraft and encouraged the widgets to mutate workspace state directly.

P4 needs a boundary that keeps the working document, path-safety, backup, and atomic-write code
while making the workspace workflows testable as plain JVM code.

## Decision

Introduce two pure-JVM modules and keep `common` as the Minecraft adapter layer.

- `modules/application` owns `WorkspacePort` and the workspace use cases: opening and refreshing the
  workspace, listing directories, opening/saving/reverting documents, Save All, and file create,
  rename, and delete.
- `modules/presentation` owns immutable workbench state, intents, one-shot effects, the editor
  session, action IDs, and `WorkbenchViewModel`.
- `modules/common` implements `WorkspacePort` with `LocalWorkspaceBackend`, renders the workbench,
  dispatches intents, and handles effects. It does not own file-operation rules.
- `modules/core` keeps workspace value objects, path policy, the project tree model, document and
  editor primitives, and the version profile.
- Both Loader cells compile the `common` sources and bundle `core`, `application`, and
  `presentation` as pure-JVM outputs.

The dependency direction is `core <- application <- presentation <- common <- loader cells`.

`WorkspacePort` returns `CompletionStage` values. Use cases do not create executors; presentation
receives the client executor and marshals state updates back to the Minecraft client thread. A
workspace generation and a document version guard reject stale asynchronous results.

## Consequences

- File and workspace workflows can be tested with fake ports.
- Widgets read immutable state and emit intents instead of mutating `WorkspaceSession`.
- The Minecraft `Screen` no longer performs file I/O or decides workspace rules.
- `WorkspaceBackend` is replaced by the application `WorkspacePort`; the local filesystem adapter
  keeps the existing path, backup, conflict, and atomic-write implementation.
- Language and runtime ports are added when their engines exist in P7 and P11; P4 does not invent
  empty contracts for them.

## Alternatives

### Keep the session as the application layer

Rejected. It preserves the testability and ownership problems P4 is intended to remove, and it would
force P5 widgets to keep depending on mutable session state.

### Use Kotlin coroutines and Flow

Rejected for P4. The Loader Kotlin runtimes have not been verified against a shared coroutine
version, and the existing `CompletionStage` model is sufficient for the workspace operations.

## P6 Amendment — editor ViewModel

P6 adds `EditorDocumentSession` and `EditorViewModel` to `modules/presentation/editor`.
`EditorDocumentSession` owns the document, saved baseline, read-only capability, shared undo manager
and registered views. `EditorViewModel` owns per-view controller selection state, scroll, search,
folding, settings and immutable `EditorViewState`; it never performs rendering or file I/O.

`CodeEditorWidget` becomes a Minecraft input/focus adapter. It consumes immutable state and
delegates drawing, font-aware line layout and hit testing to `common` editor classes. Workspace
save/dirty rules remain in `WorkbenchViewModel` and the application use cases. ADR-0014 records the
full ownership and rendering decision.

## Verification

- `modules/application` and `modules/presentation` have no Minecraft or Loader imports.
- Application use cases are tested with a fake `WorkspacePort`.
- ViewModel tests cover saving, conflicts, dirty close/revert confirmations, read-only documents,
  invalidation, and stale revert results.
- `checkArchitecture` enforces the module and package rules.
- Fabric and NeoForge builds compile the shared sources and bundle the pure-JVM modules.
