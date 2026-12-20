# ADR-0021 — Minecraft version profiles and loader cells

## Status

Accepted for a second build target, Minecraft Java 26.2. Client and server gameplay acceptance
remains separate from compilation.

## Context

26.1.2 remains the existing release target. The local 26.2 game distribution uses Java 25 and
contains data pack format 107.1 and resource pack format 88.0 in version.json. Both releases use
singular resource paths. The second target exercises version selection for templates, compatibility
checks, schema provenance, runtime adapters and packaging without a JVM, Kotlin or Loom upgrade.

## Decision

Build Fabric and NeoForge cells for each version. Pin coordinates independently in the version
catalog. Process an exact version marker and loader constraints into each artifact. The JVM core
reads the packaged marker once and resolves an immutable profile. Tests and external clients can
select a profile explicitly. A missing marker defaults to 26.1.2 in a standalone JVM.

Only the verified shared resource subset is registered on both targets. Select a layout and schema
registry by profile. Keep command authority in each target's Brigadier adapter. Gate
version-specific game API calls at the adapter boundary.

## Alternatives

A shared unrestricted loader range could admit a game with incompatible runtime methods. Global
changes to the existing version catalog would remove the working 26.1.2 baseline. Forking all
modules would duplicate the language engine and workspace rules.

## Consequences

Releases require four loader artifacts and a manual matrix per target. The second profile cannot
claim full coverage of changed serializers. Unsupported nested schemas remain open and carry the
same validation limits as the first profile.

## Verification plan

Compare metadata to the cached game jars, run version-specific language fixtures, verify generated
mod descriptors and build all four cells. Test both loaders in game, including runtime registry and
reload behavior, before promotion.

## Reassessment conditions

Revisit when a new target changes Java, Kotlin runtime, API mappings, command argument types or the
pack layout. Remove an obsolete cell only through an explicit compatibility decision.
