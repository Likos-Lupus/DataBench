package top.likoslupus.databench.build

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.io.File

abstract class ArchitectureCheckTask : DefaultTask() {

    @get:Internal
    abstract val projectDirectory: DirectoryProperty

    @get:Input
    abstract val importRules: MapProperty<String, List<String>>

    @get:Input
    abstract val dependencyRules: MapProperty<String, List<String>>

    @TaskAction
    fun check() {
        val root = projectDirectory.get().asFile
        val violations = ArrayList<String>()

        importRules.get()
                .toSortedMap()
                .forEach { (directory, prefixes) ->
                    val sourceRoot = File(root, directory)
                    if (!sourceRoot.exists())
                        return@forEach

                    sourceRoot
                            .walkTopDown()
                            .filter { it.isFile && it.extension == "kt" }
                            .sortedBy { it.path }
                            .forEach { file ->
                                file.useLines { lines ->
                                    lines.forEachIndexed { index, line ->
                                        val trimmed = line.trim()
                                        if (!trimmed.startsWith("import "))
                                            return@forEachIndexed

                                        val imported = prefixes.firstOrNull {
                                            trimmed.startsWith("import $it.")
                                        } ?: return@forEachIndexed

                                        violations +=
                                            "${file.relativeTo(root)}:${index + 1}: forbidden import $imported"
                                    }
                                }
                            }
                }

        dependencyRules.get()
                .toSortedMap()
                .forEach { (script, forbidden) ->
                    val file = File(root, script)
                    if (!file.isFile)
                        return@forEach

                    file.useLines { lines ->
                        lines.forEachIndexed { index, line ->
                            val match = PROJECT_DEPENDENCY.find(line)
                                ?: return@forEachIndexed

                            val path = match.groupValues[1]
                            val bad = forbidden.firstOrNull { path == it || path.startsWith("$it:") }
                                ?: return@forEachIndexed

                            violations +=
                                "${file.relativeTo(root)}:${index + 1}: forbidden project dependency $bad"
                        }
                    }
                }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Architecture check failed:\n${violations.joinToString("\n") { "  $it" }}"
            )
        }
    }

    private companion object {

        val PROJECT_DEPENDENCY = Regex("""project\("(:[^"]+)"\)""")

    }

}
