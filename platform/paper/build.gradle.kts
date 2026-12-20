import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = providers.gradleProperty("maven_group").get()
version = providers.gradleProperty("mod_version").get()

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        name = "PaperMC"
    }
}

dependencies {
    implementation(project(":modules:application"))
    implementation(project(":modules:protocol"))

    val paper = "io.papermc.paper:paper-api:26.1.2.build.74-stable"
    compileOnly(paper)
    testImplementation(paper)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

kotlin {
    jvmToolchain(libs.versions.java.get().toInt())
    compilerOptions.jvmTarget.set(JvmTarget.JVM_25)
    sourceSets.main {
        kotlin.srcDir(rootProject.file("modules/common/src/main/kotlin"))
        kotlin.include("top/likoslupus/databench/paper/**")
        listOf(
            "AtomicFileWriter",
            "BackupManager",
            "FileOperations",
            "LocalWorkspaceBackend",
            "PackCatalog",
            "ZipPackReader",
        )
                .forEach { kotlin.include("top/likoslupus/databench/workspace/$it.kt") }
    }
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

tasks.jar {
    archiveBaseName.set("databench-paper-26.1.2")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(configurations.runtimeClasspath.map { classpath ->
        classpath.map { if (it.isDirectory) it else zipTree(it) }
    })
    exclude("META-INF/*.SF", "META-INF/*.RSA", "META-INF/*.DSA", "**/module-info.class")
}

tasks.test {
    useJUnitPlatform()
}
