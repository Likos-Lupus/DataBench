# ADR 0016 — Live editor analysis and New UI

## Status

Accepted for local development. See [client verification](../audit/ACCEPTANCE.md).

## Context

P7 publishes immutable index snapshots. Direct edits in the Minecraft widget can bypass the
presentation intent dispatcher. Querying the live client document map from a worker is unsafe. The
New UI request retains the native renderer and the six existing dock locations.

## Decision

Publish document versions on the client, including for mutations made through a widget. The worker
reads a concurrent version table and immutable text. The workbench consumes the latest index
revision and runtime snapshot. A completion also carries the originating view, caret, selection
anchor and request identity. Discard a response on focus change, cancellation, document mutation or
workspace shutdown. Use the same ranges for editor highlights, navigation and Problems.

Use a single 16 by 16 pixel grid for action and tool-window icons. Each outline is one pixel wide.
The default stripes omit labels. Persist explicit label and zoom preferences. Scale both axes for
the full code viewport when changing editor font size. Dialogs retain native GUI dimensions.

## Alternatives

Polling only dirty state misses edits after the first. Retaining live controllers in the language
worker violates the client-thread contract. A Swing overlay would require a second input stack.

## Consequences

The workbench may briefly show an indexing state. A query cannot apply an edit after its input has
changed. Stored layouts can differ from new installations.

## Verification plan

Exercise late responses, split views, repeated dirty edits, lookup navigation, IME focus, narrow
windows, zoom and layout persistence. Build both loaders.

## Reassessment

Revisit scheduling when profiling shows queue pressure or an external workspace adds latency.
