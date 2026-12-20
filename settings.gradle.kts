pluginManagement {
    includeBuild("build-logic")
    repositories {
        mavenCentral()
        gradlePluginPortal()
        maven("https://maven.fabricmc.net/") {
            name = "Fabric"
        }
        maven("https://maven.architectury.dev/") {
            name = "Architectury"
        }
        maven("https://maven.neoforged.net/releases/") {
            name = "NeoForged"
        }
        maven("https://maven.kikugie.dev/releases") {
            name = "KikuGie Releases"
        }
        maven("https://maven.kikugie.dev/snapshots") {
            name = "KikuGie Snapshots"
        }
        maven("https://thedarkcolour.github.io/KotlinForForge/") {
            name = "KotlinForForge"
        }
    }
}

plugins {
    id("dev.kikugie.stonecutter") version
            providers.gradleProperty("stonecutter_version").get()
    id("dev.kikugie.loom-back-compat") version
            providers.gradleProperty("loom_back_compat_version").get() apply
            false
    id("dev.architectury.loom-no-remap") version
            providers.gradleProperty("architectury_loom_version").get() apply
            false
    id("dev.architectury.loom-remap") version
            providers.gradleProperty("architectury_loom_version").get() apply
            false
    id("architectury-plugin") version
            providers.gradleProperty("architectury_plugin_version").get() apply
            false
    id("org.jetbrains.kotlin.jvm") version
            providers.gradleProperty("kotlin_version").get() apply
            false
    id("org.gradle.toolchains.foojay-resolver-convention") version
            "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        maven("https://maven.fabricmc.net/") {
            name = "Fabric"
        }
        maven("https://maven.architectury.dev/") {
            name = "Architectury"
        }
        maven("https://maven.neoforged.net/releases/") {
            name = "NeoForged"
        }
        maven("https://maven.kikugie.dev/releases") {
            name = "KikuGie Releases"
        }
        maven("https://maven.kikugie.dev/snapshots") {
            name = "KikuGie Snapshots"
        }
        maven("https://thedarkcolour.github.io/KotlinForForge/") {
            name = "KotlinForForge"
        }
    }
}

include(
    ":modules:core",
    ":modules:protocol",
    ":modules:language",
    ":modules:application",
    ":modules:presentation",
    ":modules:common",
    ":modules:tooling",
)

if (providers.gradleProperty("paper").isPresent) {
    include(":platform:paper")
}

stonecutter {
    create(rootProject) {
        version("26.1.2-fabric", "26.1.2").buildscript("build.fabric.gradle.kts")
        version("26.1.2-neoforge", "26.1.2").buildscript("build.neoforge.gradle.kts")
        version("26.2-fabric", "26.2").buildscript("build.fabric.gradle.kts")
        version("26.2-neoforge", "26.2").buildscript("build.neoforge.gradle.kts")
        vcsVersion = "26.1.2-fabric"
    }
}

// Architectury Loom reads `loom.platform` before the plugin is applied. Derive it from the
// Stonecutter cell name; the architecture modules stay platform-neutral common projects.
gradle.beforeProject {
    val loader = path.substringAfterLast('-')
    if (loader == "fabric" || loader == "neoforge") {
        extensions.extraProperties.set("loom.platform", loader)
    }
}

rootProject.name = "DataBench"
