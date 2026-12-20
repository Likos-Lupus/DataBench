import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    application
    id("org.jetbrains.kotlin.jvm")
}

val javaVersion = libs.versions.java.get().toInt()

group = providers.gradleProperty("maven_group").get()
version = providers.gradleProperty("mod_version").get()

dependencies {
    implementation(project(":modules:core"))
    implementation(project(":modules:application"))
    implementation(project(":modules:language"))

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

application {
    mainClass.set("top.likoslupus.databench.tooling.MainKt")
}
