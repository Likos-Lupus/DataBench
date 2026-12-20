# ADR 0023 — Workbench plugins

## Status

Accepted for the experimental client API. This revises the original P5 Output panel requirement. Run
retains runtime results and Notifications keeps operation history.

## Context

An installation may need different inspections, code templates or commands. The workbench has to
retain key bindings when a contribution is disabled and release listeners when a world closes.

## Alternatives

Hard-coded feature flags require changes to the workbench for every provider. A directory of
runtime-loaded JARs introduces separate dependency resolution and executable code discovery. The
client already has a mod loader and class path.

## Decision

Use a per-workspace registry and typed contributions, following the
[IntelliJ Platform extension point model](https://plugins.jetbrains.com/docs/intellij/plugin-extension-points.html).
Register bundled providers explicitly and discover installed providers with Java ServiceLoader. A
provider runs in the client process. Enabling a plugin controls its contributions and lifecycle.
Registration and class loading still run for disabled providers. Discover no executable code from
data packs or remote workspaces.

Resolve dependencies before activation. Publish a snapshot of active actions, templates and
inspections. Cancel work on configuration changes and check index and document revisions before
displaying results. Reject action collisions. Keep the console on the player's ordinary connection.
Record its history in memory only.

## Consequences

Providers must be trusted and compatible with the running client. Installing a new provider requires
making it visible on the mod class path. Toggling installed providers takes effect on Apply.
Different mod loader class paths may affect discovery. The API and ID scheme can change while
experimental.

## Verification

Run PluginManagerTest, PluginPreferencesTest, ConsoleSessionTest and the workbench integration
tests. In a disposable client instance include the service descriptor and
[example provider](../PLUGINS.md). Check discovery, dependency changes and action visibility in
Settings. Open Console and run a read-only command such as `/list`.
