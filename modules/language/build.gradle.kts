import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

val javaVersion = libs.versions.java.get().toInt()

group = providers.gradleProperty("maven_group").get()
version = providers.gradleProperty("mod_version").get()

dependencies {
    api(project(":modules:core"))

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

java {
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

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}

tasks.register<Test>("test262") {
    group = "verification"
    description = "Runs the complete language suite with the Minecraft 26.2 profile."
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = files("src/26.2/resources") + sourceSets["test"].runtimeClasspath
    systemProperty("databench.expectedVersion", libs.versions.minecraft262.get())
}

tasks.named<Test>("test") {
    systemProperty("databench.expectedVersion", libs.versions.minecraft.get())
}

val benchmark by sourceSets.creating {
    compileClasspath += sourceSets["main"].output + sourceSets["main"].compileClasspath
    runtimeClasspath += sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("benchmarkLanguage") {
    group = "verification"
    description = "Profiles large document analysis and project indexing on a standalone JVM."
    val version =
        providers.gradleProperty("benchmarkMinecraftVersion").orElse(libs.versions.minecraft).get()
    require(version in listOf(libs.versions.minecraft.get(), libs.versions.minecraft262.get()))
    classpath = files("src/$version/resources") + benchmark.runtimeClasspath
    mainClass.set("top.likoslupus.databench.language.LanguageBenchmarkKt")
    minHeapSize = "128m"
    maxHeapSize = "512m"
    val recording = layout.buildDirectory.file("language-$version.jfr").get().asFile
    jvmArgs(
        "-Djava.awt.headless=true",
        "-XX:StartFlightRecording=settings=profile,filename=$recording"
    )
}
