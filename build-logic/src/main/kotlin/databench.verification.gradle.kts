import top.likoslupus.databench.build.ArchitectureCheckTask

val moduleProjects = listOf(
    ":modules:core",
    ":modules:protocol",
    ":modules:language",
    ":modules:application",
    ":modules:presentation",
    ":modules:common",
    ":modules:tooling",
)

val platformNeutralImports = listOf(
    "net.minecraft",
    "com.mojang",
    "net.fabricmc",
    "net.neoforged",
    "dev.architectury",
)

val uiFreeImports = platformNeutralImports + listOf(
    "top.likoslupus.databench.client",
    "top.likoslupus.databench.workspace",
    "top.likoslupus.databench.bootstrap",
    "top.likoslupus.databench.minecraft",
    "top.likoslupus.databench.settings",
    "java.nio.file",
)

val languageImports = uiFreeImports + listOf(
    "top.likoslupus.databench.application",
    "top.likoslupus.databench.presentation",
    "top.likoslupus.databench.common",
)

val applicationImports = uiFreeImports + listOf(
    "top.likoslupus.databench.presentation",
    "top.likoslupus.databench.common",
)

val presentationImports = uiFreeImports + listOf(
    "top.likoslupus.databench.common",
)

val infrastructureImports = listOf(
    "top.likoslupus.databench.workspace",
    "top.likoslupus.databench.bootstrap",
)

tasks.register<ArchitectureCheckTask>("checkArchitecture") {
    group = "verification"
    description = "Checks module dependency direction and forbidden platform imports."
    projectDirectory.set(rootProject.layout.projectDirectory)
    importRules.set(
        mapOf(
            "modules/core/src" to platformNeutralImports,
            "modules/protocol/src" to languageImports + "top.likoslupus.databench.language",
            "modules/language/src" to languageImports + "top.likoslupus.databench.protocol",
            "modules/application/src" to applicationImports,
            "modules/presentation/src" to presentationImports,
            "modules/tooling/src" to platformNeutralImports + listOf(
                "top.likoslupus.databench.presentation",
                "top.likoslupus.databench.client",
            ),
            "modules/common/src" to listOf("net.fabricmc", "net.neoforged"),
            "modules/common/src/main/kotlin/top/likoslupus/databench/client/screen" to infrastructureImports,
            "modules/common/src/main/kotlin/top/likoslupus/databench/client/widget" to infrastructureImports,
            "modules/common/src/main/kotlin/top/likoslupus/databench/workspace" to listOf("top.likoslupus.databench.client"),
            "platform/fabric/src" to listOf("net.neoforged"),
            "platform/neoforge/src" to listOf("net.fabricmc"),
        ),
    )
    dependencyRules.set(
        mapOf(
            "modules/core/build.gradle.kts" to listOf(
                ":modules",
                ":platform",
            ),
            "modules/protocol/build.gradle.kts" to listOf(
                ":modules:language",
                ":modules:application",
                ":modules:presentation",
                ":modules:common",
                ":platform",
            ),
            "modules/language/build.gradle.kts" to listOf(
                ":modules:protocol",
                ":modules:application",
                ":modules:presentation",
                ":modules:common",
                ":platform",
            ),
            "modules/application/build.gradle.kts" to listOf(
                ":modules:common",
                ":modules:presentation",
                ":platform",
            ),
            "modules/presentation/build.gradle.kts" to listOf(
                ":modules:common",
                ":platform",
            ),
            "modules/tooling/build.gradle.kts" to listOf(
                ":modules:common",
                ":modules:presentation",
                ":platform",
            ),
            "modules/common/build.gradle.kts" to listOf(":platform"),
            "build.fabric.gradle.kts" to listOf(":platform:neoforge"),
            "build.neoforge.gradle.kts" to listOf(":platform:fabric"),
        ),
    )
}

tasks.register("test") {
    group = "verification"
    description = "Runs the pure-JVM test suite."
    dependsOn(moduleProjects.map { "$it:test" })
    dependsOn(":modules:language:test262")
}
