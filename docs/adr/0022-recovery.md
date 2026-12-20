# ADR 0022 — Local drafts, backups and interrupted writes

## Status

Accepted for local workspaces. Extends [ADR 0007](0007-workspace-and-file-safety.md).

## Context

The game may leave a world while a document is dirty. A delayed save may conflict with an external
edit. An interrupted copy can leave a partial backup, or truncate a target during restoration. A
backup of the last saved version cannot recover unsaved editor text.

## Decision

Store editor drafts separately from packs under
`databench/recovery/<workspace-hash>/<path-hash>.draft`. Use the normalized absolute workspace root
and logical path as keys. Include the logical path, original file stamp and a SHA-256 digest of the
UTF-8 text. The digest detects incomplete writes. Drafts and backups contain plain text or original
file bytes. They inherit the privacy of the game directory.

Serialize local draft I/O through one worker shared across workspace reopenings. Coalesce pending
changes for a path, limit the queue to 64 jobs and the queued text to 16 Mi UTF-16 code units per
store. A draft body may occupy up to 8 MiB. The worker exits when idle. Reject symlinks in the
recovery path. Report failed updates and avoid waiting on the render thread. An invalidated view
cannot apply a late result.

On reopening a writable file, compare the draft with the saved text. Show a preview and flag a
changed base stamp. Check the active document, stamp and editor version again before applying a
single undoable edit. Clear obsolete drafts after a successful save, revert or confirmed discard.
Never use a draft as authority for a server write.

For directory packs, preserve the last five backups per path. Copy to a temporary sibling, verify
the length, then move the completed file into place. Use the same staging for restoring a backup.
Keep existing conflict checks. Multi-file edits verify the original document versions and stamps
before writing and report any rollback failure.

## Alternatives and consequences

Saving automatically on close risks replacing a version the author has never reviewed. Writing a
draft inside a pack could expose it to the game or another player. Keeping every backup forever
would consume unbounded space for a frequently edited file.

A process kill can lose the newest queued change. Moving a world changes its recovery key. Retention
applies per file, so an administrator still needs to monitor total disk usage. A failed transaction
can require manual recovery from backups.

## Verification

Run `:modules:common:test` and `:modules:presentation:test`. Exercise corrupt drafts, external
changes, reopening the same workspace, confirmed restore and undo, failed saves, cancelled review,
interrupted backup and restore, and world invalidation. See
the [acceptance record](../audit/ACCEPTANCE.md) for live test coverage.
