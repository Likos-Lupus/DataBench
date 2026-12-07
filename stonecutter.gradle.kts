plugins {
    id("dev.kikugie.stonecutter")
}

stonecutter active "26.1.2-fabric" /* [SC] DO NOT EDIT */

tasks.register("chiseledBuild") {
    group = "build"
    description = "Builds every registered Minecraft/Loader cell."
    dependsOn(stonecutter.tasks.names("build"))
}

tasks.register("chiseledClean") {
    group = "build"
    description = "Cleans every registered Minecraft/Loader cell."
    dependsOn(stonecutter.tasks.names("clean"))
}

tasks.register("build") {
    group = "build"
    description = "Builds every Loader cell and runs the verification tasks."
    dependsOn("chiseledBuild", "test", "checkArchitecture")
}

tasks.register("clean") {
    group = "build"
    description = "Cleans every Loader cell and the root build directory."
    dependsOn("chiseledClean")
    doLast {
        delete(rootProject.layout.buildDirectory)
    }
}

tasks.register("test") {
    group = "verification"
    description = "Runs the pure-JVM test suite."
    dependsOn(":modules:core:test", ":modules:common:test")
}

tasks.register("checkArchitecture") {
    group = "verification"
    description = "Checks module dependency direction and forbidden platform imports."

    doLast {
        val violations = mutableListOf<String>()

        fun checkImports(directory: String, forbidden: List<String>) {
            val root = rootProject.file(directory)
            if (!root.exists()) return
            root.walkTopDown()
                    .filter { it.isFile && it.extension == "kt" }
                    .forEach { file ->
                        file.useLines { lines ->
                            lines.forEachIndexed { index, line ->
                                val trimmed = line.trim()
                                if (!trimmed.startsWith("import ")) return@forEachIndexed
                                val imported = forbidden.firstOrNull {
                                    trimmed.startsWith("import $it.")
                                } ?: return@forEachIndexed
                                violations += "${file.relativeTo(rootProject.projectDir)}:${index + 1}: forbidden import $imported"
                            }
                        }
                    }
        }

        checkImports(
            "modules/core/src",
            listOf(
                "net.minecraft",
                "com.mojang",
                "net.fabricmc",
                "net.neoforged",
                "dev.architectury"
            ),
        )
        checkImports("modules/common/src", listOf("net.fabricmc", "net.neoforged"))
        checkImports("platform/fabric/src", listOf("net.neoforged"))
        checkImports("platform/neoforge/src", listOf("net.fabricmc"))

        fun checkDependencies(script: String, forbidden: List<String>) {
            val file = rootProject.file(script)
            if (!file.isFile) return
            file.useLines { lines ->
                lines.forEachIndexed { index, line ->
                    val match = Regex("""project\("(:[^"]+)"\)""").find(line)
                        ?: return@forEachIndexed
                    val path = match.groupValues[1]
                    val bad = forbidden.firstOrNull { path == it || path.startsWith("$it:") }
                        ?: return@forEachIndexed
                    violations += "${file.relativeTo(rootProject.projectDir)}:${index + 1}: forbidden project dependency $bad"
                }
            }
        }

        checkDependencies("modules/core/build.gradle.kts", listOf(":modules", ":platform"))
        checkDependencies("modules/common/build.gradle.kts", listOf(":platform"))
        checkDependencies("build.fabric.gradle.kts", listOf(":platform:neoforge"))
        checkDependencies("build.neoforge.gradle.kts", listOf(":platform:fabric"))

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Architecture check failed:\n" + violations.joinToString("\n") { "  $it" }
            )
        }
    }
}
