# ADR-0003: Build Toolchain and Kotlin Runtime

- Status: Accepted / P0 Gate passed
- Date: 2026-12-07
- Related roadmap: P0, P1, P6
- Related ADRs: 0002, 0004, 0010

## Context

The old roadmap used Minecraft 26.1.2, Java 25, Gradle 9.9.3, Kotlin 2.4.21, Fabric Language Kotlin
1.14.2, and Kotlin for Forge 6.5.0.

After rechecking the actual release files, both FLK 1.14.2+kotlin.2.4.21 and KFF 6.5.0 were
confirmed to explicitly list Minecraft 26.1.2 support, and both sides provide Kotlin 2.4.21. The old
roadmap was correct about the version compatibility of these two Loader dependencies.

The component that needs adjustment is Gradle: the full Gradle tested range for KGP 2.4.21 is
7.6.3–9.7.0. Gradle 9.9.3 exists, but it is outside KGP 2.4.21's full tested range. Gradle 9.1 and
later support Java 25, so Gradle 9.7.0 is within the known compatibility range for both Java 25 and
KGP 2.4.21.

## Decision

Adopt the following candidate baseline and validate the complete build and dual-Loader runtime in
P0:

| Component              | Version                           |
|:-----------------------|:----------------------------------|
| Minecraft              | 26.1.2                            |
| Java                   | 25                                |
| Gradle Wrapper         | 9.7.0                             |
| Kotlin Gradle Plugin   | 2.4.21                            |
| Architectury Loom      | 1.17.495                          |
| Loom plugin ID         | `dev.architectury.loom-no-remap`  |
| architectury-plugin    | 3.5.170                           |
| Stonecutter            | 0.10.1                            |
| loom-back-compat       | 0.4.3                             |
| Fabric Loader          | 0.19.5                            |
| Fabric API             | 0.155.2+26.1.2                    |
| Fabric Language Kotlin | 1.14.2+kotlin.2.4.21              |
| NeoForge               | 26.1.2.130                        |
| Kotlin for Forge       | 6.5.0                             |
| Architectury API       | 20.1.17 (only if actually needed) |
| JUnit                  | 6.1.3                             |

Stonecutter 0.10.1 is adopted from the beginning. The build has two cells,
`26.1.2-fabric` and `26.1.2-neoforge`, both targeting Minecraft 26.1.2. This gives the two loader
entrypoints one shared source tree and one set of architecture modules without maintaining two
independent Gradle builds. Stonecutter is a build-layout tool here, not a second Minecraft target.
`loom-back-compat` 0.4.3 provides the `modImplementation` aliases and selects Architectury Loom
through the `loomx.*` properties in `gradle.properties`.

Kotlin for Forge is resolved from `https://thedarkcolour.github.io/KotlinForForge/` as
`thedarkcolour:kotlinforforge-neoforge:6.5.0`. It is not published on the NeoForged Maven
repository under that coordinate.

Do not include the Architectury API runtime dependency by default. `architectury-plugin` and Loom
are build tools; API is a runtime library. Do not conflate them.

The MVP does not depend on kotlinx.serialization. It also does not depend on kotlinx.coroutines by
default: although the two Kotlin Runtime versions match, the actual coroutine versions included and
their class-loading behavior must be confirmed before adding the dependency.

## P0 Gate: Dual-Loader Kotlin Runtime Compatibility

Fabric side:

- Depend on FLK `1.14.2+kotlin.2.4.21`.
- Compile with KGP 2.4.21.
- Run shared Kotlin code in an actual Fabric 26.1.2 client.

NeoForge side:

- Depend on KFF 6.5.0.
- KFF 6.5.0 provides Kotlin 2.4.21 Runtime.
- Compile the same shared Kotlin code with KGP 2.4.21.
- Run the same tests in an actual NeoForge 26.1.2 client.

Tests must include at least ordinary classes/data classes, standard-library collections and strings,
generics, reflection, exceptions, non-BMP Unicode, actual common-class loading, and invoking the
code again after closing the Screen/switching worlds.

### Pass Criteria

- No linkage, metadata, or classloader errors on either side.
- No duplicate Kotlin class definitions.
- Standard-library APIs used by the tests exist in both runtimes.
- The same common JAR can be loaded in both Loader environments.
- Fabric/NeoForge mod metadata correctly declares the Kotlin runtime dependency.

### P0 Result

Both clients loaded the same `KotlinRuntimeProbe` from `modules/probe` and passed the data-class,
collection, reflection, exception, non-BMP Unicode, classloader, and `KotlinVersion` assertions.

```text
DATABENCH_KOTLIN_PROBE side=fabric result=ok
DATABENCH_KOTLIN_PROBE side=fabric kotlin=2.4.21
DATABENCH_KOTLIN_PROBE side=fabric classLoader=KnotClassLoader

DATABENCH_KOTLIN_PROBE side=neoforge result=ok
DATABENCH_KOTLIN_PROBE side=neoforge kotlin=2.4.21
DATABENCH_KOTLIN_PROBE side=neoforge classLoader=AppClassLoader
```

No linkage, metadata, duplicate-class, or classloader error was observed. The different classloader
class names are expected: Fabric uses Knot, NeoForge uses the application classloader in the
development launch.

### Failure Fallback

If problems occur, first inspect the actually resolved FLK/KFF JARs, dependency conflicts, and
Loader metadata. Do not infer runtime contents from version strings alone. If the same Kotlin 2.4.21
common code truly cannot run on both sides, switch to Java 25 before production code begins. Do not
hide conflicts by shading another Kotlin Runtime into the mod.

## Other Dependency Rules

- Brigadier is provided by the Minecraft classpath; candidate version is 1.3.10.
- Gson is provided by the Minecraft classpath; candidate version is 2.13.2.
- Pure JVM `core` does not depend on the game libraries above.
- JUnit 6.1.3 is test-only.
- Centralize dependency versions in the version catalog.
- Record version changes in this ADR and `docs/REFERENCES.md`.
- Do not add Gradle dependency verification metadata.

## Consequences

Positive: Fabric and NeoForge Kotlin Runtimes are aligned; Gradle is within KGP's full tested range;
the Stonecutter cells share one source tree and one version catalog; both Loader clients passed the
same Kotlin runtime probe.

Negative: Gradle 9.7.0 is not the newest Gradle; Stonecutter and loom-back-compat add build-tool
complexity; future Minecraft targets need a new cell and a fresh compatibility check.

## Reassessment Conditions

Reassess this ADR if the Minecraft target version changes, FLK/KFF releases new versions, Kotlin
Runtime changes, the official Gradle/KGP compatibility range changes, or Stonecutter/
loom-back-compat changes its plugin contract.
