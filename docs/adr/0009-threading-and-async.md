# ADR-0009: Threading and Async Model

- Status: Proposed; amended in P6 (no language executor yet)
- Date: 2026-12-07
- Related roadmap: P2, P3, P4, P5
- Related ADRs: 0005, 0006, 0007, 0008

## Context

DataBench involves the Minecraft Client Thread, Integrated Server Thread, file I/O, and pure text
analysis. Without clear thread boundaries, the most likely failures are UI stalls, concurrent access
to server state, stale parse results overwriting newer results, and access to invalid objects after
a world switch.

The old plan recommended adding kotlinx.coroutines directly, but it has not been established that
the Fabric and NeoForge Kotlin Runtimes provide the same coroutine version. The MVP does not need
this dependency just to introduce an asynchronous abstraction.

## Decision

Use an explicit threading model in the MVP:

| Work                                                   | Execution thread           |
|:-------------------------------------------------------|:---------------------------|
| Screen, Widget, input, focus, and UI state             | Client Thread              |
| Integrated Server Dispatcher, Registry, and Reload     | Server Thread              |
| JSON parsing, mcfunction lexer, indexing, and file I/O | Controlled worker executor |
| Applying worker results to the UI                      | Return to Client Thread    |

### Request Lifecycle

Every asynchronous request carries at least:

- `requestId` or generation token.
- `DocumentId`.
- `DocumentSnapshot.version`.
- Workspace/world generation, when applicable.
- Cancellation state.

When a result returns, check both the document version and world generation. Discard it if either is
stale.

### Thread Switching

- Workers must not read Minecraft Registry or Server objects directly.
- Server Thread must not modify Screen/Widget directly.
- Submit access to Integrated Server state through the platform task queue.
- Do not call `.join()` or synchronously wait for workers in UI events.
- Every executor must have an explicit lifecycle and shutdown policy.
- Cancel cancellable tasks when switching worlds, closing the Screen, or exiting the game.

### Dependencies

Do not introduce kotlinx.coroutines in the MVP. Before introducing it in the future, confirm the
version, class-loading method, and conflict behavior of kotlinx.coroutines in both Loader Runtimes.
Prefer an explicit dependency or unified runtime strategy, and create a new ADR.

## Consequences

- Asynchronous APIs must explicitly pass request tokens.
- A small amount of boilerplate is added, but threading behavior remains visible.
- The implementation does not depend on a coroutine version supplied transitively by a Loader.
- Asynchronous APIs can be wrapped in a unified abstraction later, once stable.

## P6 Amendment — synchronous visible-line lexing

P6 adds no language executor. Lexing for rendering is line-bounded, synchronous and cached for the
visible lines. Whole-document lexical structure is derived only for folding and bracket matching,
cached by document version, and automatic refresh is suppressed above 20,000 logical lines (hard
limit 50,000). This keeps editing responsive without adding Kotlin coroutines or a second executor.

No asynchronous language result exists in P6, so there is no stale result path. When P7 introduces
whole-document analysis, every request must carry a request token, document id/version and workspace
generation, and stale results must be discarded. Executor ownership follows this ADR and ADR-0012:
worker lifecycle stays in the Minecraft/workspace adapter, not in pure use-case or presentation
code.

## Verification

- Stale Completion results are not displayed after rapid typing.
- Old Workspace tasks do not write files after a world switch.
- Worker results do not access destroyed Widgets after the Screen closes.
- Reload does not block the Client Thread.

## P7 Amendment — language executor and generation guards

P7 implements the whole-document analysis path without introducing coroutines:

- `WorkspaceHandle` owns a separate bounded `ThreadPoolExecutor` for language analysis. It is not
  the workspace I/O executor. Its array queue is bounded and its rejection policy never runs parser
  work on the caller thread.
- `LanguageAnalysisCoordinator` checks an `AnalysisStamp` before work and before publication. The
  stamp includes document identity/version, workspace generation, optional runtime generation,
  Minecraft profile and content hash. Superseded requests for the same document are cancelled.
- Parser, schema and semantic work runs on the analysis executor. Brigadier command batches run on
  the integrated server thread through `MinecraftServer.submit`, are limited to 128 lines per batch
  and 5,000 lines per document, and are asynchronous to the client.
- Runtime registry/tag/pack/command data is captured on the server thread and published as immutable
  DTOs. No live `MinecraftServer`, `RegistryAccess`, dispatcher or Codec crosses into the language
  engine.
- Closing a document, switching worlds, invalidating the workspace and shutting down all cancel
  outstanding work and close the language session; the workspace executor shutdown closes the worker
  threads.
- No `.get()`, `.join()` or `runBlocking` is used on the client or server thread.
