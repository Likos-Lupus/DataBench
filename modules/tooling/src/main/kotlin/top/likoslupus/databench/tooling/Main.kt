package top.likoslupus.databench.tooling

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import java.io.InputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.system.exitProcess

private const val USAGE = """DataBench tooling [--minecraft <version>]
  new <new-folder> <namespace>
  validate <folder-or-zip> [catalog.json]
  validate-changed <folder> [catalog.json]    reads git diff --relative --name-only -z from stdin
  import <pack.zip> <new-folder>
  export <folder> <new-zip>
  lsp [folder] [catalog.json]
  catalog <minecraft> <source> <revision> <license> <registries.json> [definitions.mcdoc...]
  diff <old-catalog.json> <new-catalog.json>"""

fun main(args: Array<String>) {
    val status = try {
        runTool(args.toList(), System.`in`, System.out)
    } catch (failure: Exception) {
        System.err.println(failure.message ?: failure.javaClass.simpleName)
        2
    }
    exitProcess(status)
}

internal fun runTool(arguments: List<String>, input: InputStream, output: PrintStream): Int {
    val explicit = arguments.firstOrNull() == "--minecraft"
    val profile = if (explicit) {
        require(arguments.size >= 3) { USAGE }
        requireNotNull(MinecraftVersionProfile.forVersion(arguments[1])) {
            "Unsupported Minecraft version"
        }
    } else MinecraftVersionProfile.current
    val args = if (explicit) arguments.drop(2) else arguments
    fun path(index: Int) =
        Path.of(args[index])

    fun runtime() =
        args.getOrNull(2)?.let { Catalog.runtime(Catalog.load(Path.of(it)), profile) }
    when (args.firstOrNull()) {
        "new" -> {
            require(args.size == 3) { USAGE }
            ExternalPack.example(args[2], profile).extract(path(1))
        }

        "validate", "validate-changed" -> {
            require(args.size in 2..3) { USAGE }
            val project = PackProject(ExternalPack.open(path(1)), runtime(), profile)
            val changed = if (args[0] == "validate-changed") {
                val paths = input.bounded(MAX_FILE).decodeToString(throwOnInvalidSequence = true)
                require(paths.isEmpty() || paths.endsWith('\u0000')) {
                    "Expected NUL-separated paths from git diff -z"
                }
                paths.splitToSequence('\u0000').filter(String::isNotBlank).map {
                    requireNotNull(WorkspacePath.parse(project.root.packId, it)) {
                        "Invalid pack-relative Git path"
                    }
                }.toSet()
            } else null
            val issues = project.diagnostics.filter { changed == null || it.path in changed }
            val report = issues.map {
                project.diagnostic(it) + ("path" to it.path.relativeString())
            }
            output.println(
                Json.encode(
                    mapOf("files" to project.index.files.size, "diagnostics" to report)
                )
            )
            if (issues.any { it.severity == DiagnosticSeverity.ERROR }) return 1
        }

        "import" -> {
            require(args.size == 3) { USAGE }
            ExternalPack.zip(path(1)).extract(path(2))
        }

        "export" -> {
            require(args.size == 3) { USAGE }
            ExternalPack.folder(path(1)).export(path(2))
        }

        "lsp" -> {
            require(args.size in 1..3) { USAGE }
            return LanguageServer(args.getOrNull(1)?.let { Path.of(it) }, runtime(), profile).serve(
                input,
                output
            )
        }

        "catalog" -> {
            require(args.size >= 6) { USAGE }
            val catalog =
                Catalog.generate(args[1], args[2], args[3], args[4], path(5), args.drop(6).map {
                    Path.of(it)
                })
            val text = Json.encode(catalog)
            require(text.encodeToByteArray().size < 16 * 1024 * 1024) { "Catalog too large" }
            output.println(text)
        }

        "diff" -> {
            require(args.size == 3) { USAGE }
            output.println(Json.encode(Catalog.diff(Catalog.load(path(1)), Catalog.load(path(2)))))
        }

        "--help", "help", "-h" -> output.println(USAGE)
        else -> throw IllegalArgumentException(USAGE)
    }
    return 0
}
