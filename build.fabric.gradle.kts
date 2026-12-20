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
val fabricApi = if (is262) libs.versions.fabric262.get() else libs.versions.fabric.api.get()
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
base.archivesName.set("$modId-fabric")

sourceSets["main"].apply {
    kotlin.setSrcDirs(
        listOf(
            rootProject.file("modules/common/src/main/kotlin"),
            rootProject.file("modules/common/src/$minecraftVersion/kotlin"),
            rootProject.file("platform/fabric/src/main/kotlin"),
        )
    )
    resources.setSrcDirs(listOf(rootProject.file("platform/fabric/src/main/resources")))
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

    implementation(libs.fabric.loader)
    implementation("net.fabricmc.fabric-api:fabric-api:$fabricApi")
    implementation(libs.fabric.language.kotlin)

    bundledModules.forEach { path ->
        val dependency = add("implementation", project(path))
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
        "loader_version" to libs.versions.fabric.loader.get(),
        "fabric_version" to fabricApi,
        "fabric_language_kotlin_version" to libs.versions.fabric.language.kotlin.get(),
    )

    inputs.properties(props)
    from(rootProject.file("platform/databench-minecraft.txt"))
    filesMatching("databench-minecraft.txt") {
        expand(props)
    }
    filesMatching("fabric.mod.json") {
        expand(props)
    }
}

tasks.named<Jar>("jar") {
    archiveFileName.set("$modId-$version-fabric.jar")
    from(rootProject.file("LICENSE")) {
        rename { "${it}_$modId" }
    }
    bundledModules.forEach { path ->
        from(project(path).the<SourceSetContainer>()["main"].output)
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
