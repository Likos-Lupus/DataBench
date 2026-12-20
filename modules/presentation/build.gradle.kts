import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
}

val javaVersion = libs.versions.java.get().toInt()

group = providers.gradleProperty("maven_group").get()
version = providers.gradleProperty("mod_version").get()

dependencies {
    api(project(":modules:core"))
    api(project(":modules:language"))
    api(project(":modules:application"))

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

val benchmark by sourceSets.creating {
    compileClasspath += sourceSets["main"].output + sourceSets["main"].compileClasspath
    runtimeClasspath += sourceSets["main"].runtimeClasspath
}

tasks.register<JavaExec>("benchmarkEditor") {
    group = "verification"
    description = "Measures typing, incremental search and visible highlights on a standalone JVM."
    classpath = benchmark.runtimeClasspath
    mainClass.set("top.likoslupus.databench.presentation.EditorBenchmarkKt")
    minHeapSize = "128m"
    maxHeapSize = "512m"
    jvmArgs("-Djava.awt.headless=true")
}
