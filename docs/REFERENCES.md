# DataBench Technical References and Version-Check Record

> Check date: 2026-12-07  
> Purpose: Record the external technical facts used by the roadmap. Version information changes;
> recheck it before entering the corresponding phase.

## 1. Minecraft 26.1.2

- [Minecraft Java Edition 26.1 official technical changes](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-1)
    - Data Pack version is 101.1.
    - The game requires Java 25.
    - 26.1 changes the world data-storage structure.
    - IME candidate-display behavior has changed.
- [Minecraft Java Edition 26.1.2 release announcement](https://www.minecraft.net/en-us/article/minecraft-java-edition-26-1-2)
- [Minecraft 26.1.2 Fabric reference:
  `CustomWidget.java`](https://github.com/FabricMC/fabric-docs/blob/main/reference/26.1.2/src/client/java/com/example/docs/rendering/screens/CustomWidget.java)
    - The example uses `GuiGraphicsExtractor`.
    - The Widget uses `extractWidgetRenderState(...)`.
- [Readable copy of the 26.1.2 version manifest](https://github.com/Darokahn/minecraftAppTools/blob/master/26.1.2.json)
    - Candidate Brigadier version is 1.3.10.
    - This link is not a Mojang official repository; the actual dependency must be taken from the
      version manifest resolved by Loom.

## 2. Architectury 26.1.x

- [Architectury API 26.1.x Setup](https://docs.architectury.dev/api/26.1.x/getting-started/setup/)
    - Java 25+.
    - Minecraft 26.1.2.
    - Fabric Loader 0.18.5+.
    - Fabric API 0.154.0+.
    - NeoForge 26.1.2.99+.
    - Architectury Loom 1.17+.
    - Use `loom-no-remap` starting with 26.1.
    - The official template version table lists API 20.1.17, Fabric Loader 0.19.5, Fabric API
      0.155.2+26.1.2, and NeoForge 26.1.2.99.
- [Architectury Loom Introduction](https://docs.architectury.dev/loom/introduction/)
    - Documentation lists Gradle 8.1+.
    - Loom is experimental and must be pinned and verified.
- [Architectury Loom 1.17.495 Maven artifact](https://maven.architectury.dev/dev/architectury/architectury-loom/1.17.495/)
- [architectury-plugin Maven index](https://maven.architectury.dev/architectury-plugin/architectury-plugin.gradle.plugin/)

## 3. Fabric

- [Fabric Language Kotlin releases](https://github.com/FabricMC/fabric-language-kotlin/releases)
- [FLK 1.14.2+kotlin.2.4.21 on Modrinth](https://modrinth.com/version/SKW1BTL3)
    - The release file's compatibility list explicitly includes Minecraft 26.1.x, 26.2, and 26.3.
- [FLK 1.14.2+kotlin.2.4.21 on CurseForge](https://www.curseforge.com/minecraft/mc-mods/fabric-language-kotlin/files/9106173)
    - The release file explicitly lists Minecraft 26.1.2.
- [Fabric Loader 0.19.5 Maven artifact](https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.19.5/)
- [Fabric API 0.155.2+26.1.2 Maven artifact](https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.155.2%2B26.1.2/)

## 4. NeoForge and Kotlin for Forge

- [NeoForge Maven releases](https://maven.neoforged.net/releases/net/neoforged/neoforge/)
    - Check whether coordinate 26.1.2.130 exists.
- [Kotlin for Forge 6.5.0 release file](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/9522310)
    - The release file explicitly lists NeoForge 26.1.2, 26.1.1, 26.1, 26.2, and 26.3.
- Kotlin for Forge Maven repository: `https://thedarkcolour.github.io/KotlinForForge/`
    - NeoForge coordinate: `thedarkcolour:kotlinforforge-neoforge:6.5.0`.
    - This coordinate is not present on `maven.neoforged.net`; do not use the NeoForged repository
      for it.
- [Kotlin for Forge files](https://www.curseforge.com/minecraft/mc-mods/kotlin-for-forge/files/all)
    - 6.2.0 also supports Minecraft 26.1.2; 6.5.0 is a newer file that can be used with 26.1.2.
- [Kotlin for Forge 6.x changelog](https://github.com/thedarkcolour/KotlinForForge/blob/6.x/changelog.md)
    - 6.2.0 updates to Kotlin 2.3.10.
    - 6.5.0 updates to Kotlin 2.4.21.

## 5. Kotlin and Gradle

- [Kotlin Gradle Plugin compatibility](https://kotlinlang.org/docs/gradle-configure-project.html)
    - The full Gradle tested range for KGP 2.4.20–2.4.21 is 7.6.3–9.7.0.
- [Gradle 9.1 release notes](https://docs.gradle.org/9.1.0/release-notes.html)
    - Java 25 is supported starting with Gradle 9.1.
- [Gradle 9.7.0 release notes](https://docs.gradle.org/9.7.0/release-notes.html)
- [Current Gradle releases](https://gradle.org/releases/)
    - Gradle 9.9.x had been released as of the planning date, but that does not automatically make
      it a supported combination with KGP 2.4.21.

## 6. Stonecutter and Build Layout

- [Stonecutter releases](https://github.com/kikugie/stonecutter/releases)
    - Stonecutter 0.10.1 is adopted for the Fabric/NeoForge cell layout.
    - Repository: `https://maven.kikugie.dev/releases` (snapshots:
      `https://maven.kikugie.dev/snapshots`).
- `loom-back-compat` 0.4.3
    - Provides the `modImplementation` aliases and selects Architectury Loom from the `loomx.*`
      properties.
    - Without `loomx.loom_version`, `loomx.loom_unobf_plugin`, and `loomx.loom_remap_plugin` it
      falls back to Fabric Loom and fails in this no-remap layout.
- [JUnit 6.1.3 release notes](https://docs.junit.org/6.1.3/release-notes)
- [Paper API 26.1.2 Javadocs](https://jd.papermc.io/paper/26.1.2/)
- [Paper API 26.1.2.build.74-stable](https://mvnrepository.com/artifact/io.papermc.paper/paper-api/26.1.2.build.74-stable)
    - Candidate for P7+ only; recheck the official Maven coordinates and API when entering the Paper
      phase.

## 7. IntelliJ IDEA 2026.3 Interaction References

- [Predefined Windows keymap](https://www.jetbrains.com/help/idea/reference-keymap-win-default.html)
    - Confirms Find Next `F3`, Delete Line `Ctrl+Y`, Duplicate Line or Selection `Ctrl+D`, and Next
      Occurrence shortcuts used by P6.
- Installed IntelliJ IDEA 2026.3 platform resources:
  `lib/intellij.platform.resources.jar!/keymaps/$default.xml`
    - Inspected for `Find` (`control F`), `Replace` (`control R`), `FindNext` (`F3`),
      `FindPrevious` (`shift F3`), `EditorDeleteLine` (`control Y`), `EditorDuplicate`
      (`control D`), `EditorJoinLines` (`control shift J`), `SelectNextOccurrence` (`alt J`),
      `UnselectPreviousOccurrence` (`alt shift J`), `ExpandRegion`/`CollapseRegion`
      (`control EQUALS`/`control MINUS`), their `control shift` variants, and caret cloning.
- [Multiple cursors and selection ranges](https://www.jetbrains.com/help/idea/multicursor.html)
    - Confirms the double-`Ctrl`+`Up`/`Down` caret cloning gesture.
- [Find and replace text in file](https://www.jetbrains.com/help/idea/finding-and-replacing-text-in-file.html)
    - Confirms the in-editor Find/Replace interaction model used by P6.

### New UI icon references

- [JetBrains IntelliJ Platform UI Guidelines for icons](https://plugins.jetbrains.com/docs/intellij/icons.html#new-ui-tool-window-icons)
- Installed IntelliJ IDEA 2026.3 `lib/intellij.platform.icons.jar`, including the `expui`
  general, file type, node and tool window symbols. IntelliJ Community icon designs are credited to
  JetBrains s.r.o. and contributors under Apache-2.0.
- [DataBench redraws](audit/new-ui-icons.png) use hand-positioned one-pixel paths on a 16×16 grid,
  including monochrome tool window variants for tinting. The textures contain no intermediate
  opacity levels. Rebuild them from the repository root with
  `java -Djava.awt.headless=true tools/GenerateIcons.java`.

## 8. Version-Checking Principles

1. Official documentation and compatibility lists in actual release files take precedence over
   inferences based on version numbers.
2. The existence of a version does not mean it supports the target Minecraft version; check that
   file's game-version metadata.
3. Successful compilation does not prove Loader Runtime compatibility; run a real client.
4. The KGP “full tested range” and “Gradle can start” are two different things.
5. For Kotlin/coroutines/serialization runtimes provided by Loaders, inspect the actual JARs and
   dependency tree.
6. Do not redeclare Minecraft-provided libraries in `core`; use the versions actually resolved by
   Loom.
7. Keep dependency versions in `gradle/libs.versions.toml`. The only exceptions are build-tool
   versions that `settings.gradle.kts` must read before the catalog is available; those live in
   `gradle.properties`.
8. Recheck Paper, protocol, and new Minecraft versions when entering P7.
