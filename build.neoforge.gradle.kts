import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("dev.kikugie.loom-back-compat")
    id("org.jetbrains.kotlin.jvm")
}

val modId = providers.gradleProperty("mod_id").get()
val modVersion = providers.gradleProperty("mod_version").get()
val minecraftVersion = project.name.substringBeforeLast('-')
val is262 = minecraftVersion == libs.versions.minecraft262.get()
require(is262 || minecraftVersion == libs.versions.minecraft.get()) {
    "Unsupported Minecraft target: $minecraftVersion"
}
val javaVersion = libs.versions.java.get().toInt()
val bundledModules = listOf(
    ":modules:core",
    ":modules:protocol",
    ":modules:language",
    ":modules:application",
    ":modules:presentation",
)

group = providers.gradleProperty("maven_group").get()
version = "$modVersion+$minecraftVersion"
base.archivesName.set("$modId-neoforge")

// Architectury Loom registers `developmentNeoForge` for the dev launch. Internal common modules
// must be routed through the same configuration, otherwise NeoForge loads them from the parent
// classloader and Architectury transformations do not see them.
val internalCommon = configurations.maybeCreate("common")
configurations {
    compileClasspath.get().extendsFrom(internalCommon)
    runtimeClasspath.get().extendsFrom(internalCommon)
}
configurations.matching { it.name == "developmentNeoForge" }.configureEach {
    extendsFrom(internalCommon)
}

// Architectury Loom creates `neoForge` lazily. Attach the loader dependency as soon as it appears.
val dependencyHandler = dependencies
val neoForgeVersion = if (is262) libs.versions.neoforge262.get() else libs.versions.neoforge.get()
configurations.matching { it.name == "neoForge" }.configureEach {
    dependencyHandler.add(
        name,
        "net.neoforged:neoforge:$neoForgeVersion"
    )
}

sourceSets["main"].apply {
    kotlin.setSrcDirs(
        listOf(
            rootProject.file("modules/common/src/main/kotlin"),
            rootProject.file("modules/common/src/$minecraftVersion/kotlin"),
            rootProject.file("platform/neoforge/src/main/kotlin"),
        )
    )
    resources.setSrcDirs(listOf(rootProject.file("platform/neoforge/src/main/resources")))
    resources.srcDir(rootProject.file("modules/common/src/main/resources"))
}

bundledModules.forEach { evaluationDependsOn(it) }

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { name = "Fabric" }
    maven("https://maven.architectury.dev/") { name = "Architectury" }
    maven("https://maven.neoforged.net/releases/") { name = "NeoForged" }
    maven("https://thedarkcolour.github.io/KotlinForForge/") { name = "KotlinForForge" }
}

dependencies {
    minecraft("com.mojang:minecraft:$minecraftVersion")
    loomx.applyMojangMappings()

    implementation(libs.kotlinforforge)

    bundledModules.forEach { path ->
        val dependency = add("common", project(path))
        (dependency as ModuleDependency).isTransitive = false
    }
}

loom {
    mods.register(modId) {
        sourceSet(sourceSets["main"])
    }
}

java {
    withSourcesJar()
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(javaVersion))
    }
}

kotlin {
    jvmToolchain(javaVersion)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVersion)
}

tasks.named<ProcessResources>("processResources") {
    val props = mapOf(
        "version" to project.version.toString(),
        "minecraft_version" to minecraftVersion,
        "neoforge_version" to neoForgeVersion,
        "kotlinforforge_version" to libs.versions.kotlinforforge.get(),
    )

    inputs.properties(props)
    from(rootProject.file("platform/databench-minecraft.txt"))
    filesMatching("databench-minecraft.txt") {
        expand(props)
    }
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(props)
    }
}

tasks.named<Jar>("jar") {
    archiveFileName.set("$modId-$version-neoforge.jar")
    from(rootProject.file("LICENSE")) {
        rename { "${it}_$modId" }
    }
    bundledModules.forEach { path ->
        from(project(path).the<SourceSetContainer>()["main"].output)
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
