package top.likoslupus.databench.application.runtime

import top.likoslupus.databench.application.language.*
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.application.port.MinecraftCodecValidationPort
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalysis
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.FileAnalysisStatus
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.json.JsonPath
import top.likoslupus.databench.language.json.rangeOf
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor

class ValidateSavedPacks(
    private val workspace: WorkspacePort,
    private val generation: Long,
    private val analysis: LanguageAnalysisCoordinator,
    private val codec: MinecraftCodecValidationPort,
    private val executor: Executor,
    private val cancellation: CancellationToken,
    private val profile: MinecraftVersionProfile,
) {

    private val classifier = DataPackFileClassifier()

    fun validate(
        pack: PackId?,
        runtime: RuntimeLanguageSnapshot?,
    ): CompletionStage<ValidationResult> {
        val report = Report(pack)
        val listing = workspace.listRoot().thenApply { roots ->
            val selected = roots.filter { pack == null || it.path.packId == pack }
            check(selected.isNotEmpty()) { "No matching data packs were found." }
            for (entry in selected) {
                val path = entry.path.child("pack.mcmeta")
                val error = entry.metadataError
                if (error != null) report.error(path, "runtime.metadata", error)
                else if (!entry.compatible) report.diagnostics += Diagnostic(
                    path,
                    null,
                    DiagnosticSeverity.WARNING,
                    "runtime.incompatible",
                    "Incompatible with Minecraft ${profile.minecraftVersion}.",
                    "Pack metadata",
                )
            }
            roots
        }
        return ScanProjectFiles(workspace).scan(listing, cancellation).thenCompose { scan ->
            cancellation.throwIfCancelled()
            report.output += scan.issues
            if (scan.truncated) report.output += "Workspace scan stopped at the file limit."
            if (report.output.isNotEmpty()) report.partial = true
            workspace.fileBatches(scan.files)
                    .fold(CompletableFuture.completedFuture(Unit)) { stage, files ->
                        stage.thenCompose {
                            cancellation.throwIfCancelled()
                            val reads = workspace.readFiles(files.associate { it.path to null })
                            reads.foldIndexed(CompletableFuture.completedFuture(Unit)) { i, previous, read ->
                                previous.thenCompose {
                                    cancellation.throwIfCancelled()
                                    inspectFile(files[i].path, read, runtime, report)
                                }
                            }
                        }
                    }
        }.thenApplyAsync(
            {
                cancellation.throwIfCancelled()
                val status = if (report.partial) IndexStatus.PARTIAL else IndexStatus.READY
                val saved = IndexSnapshot.of(0, generation, report.entries, status)
                report.diagnostics += Inspections.inspect(
                    saved,
                    runtime,
                    cancellation = cancellation,
                )
                report.finish()
            },
            executor,
        )
    }

    private fun inspectFile(
        path: WorkspacePath,
        read: CompletionStage<FileContent?>,
        runtime: RuntimeLanguageSnapshot?,
        report: Report,
    ): CompletionStage<Unit> =
        read.thenComposeAsync(
            { file ->
                require(file != null && file.path == path)
                val stamp = AnalysisStamp.of(
                    file.text,
                    path,
                    null,
                    0,
                    generation,
                    runtime?.generation,
                    profile,
                )
                val request =
                    ParseRequest(stamp, classifier.classify(path), file.text, cancellation)
                analysis.analyze(request).thenCompose { outcome ->
                    val document = when (outcome) {
                        is LanguageAnalysisOutcome.Analyzed -> outcome.analysis
                        is LanguageAnalysisOutcome.Rejected -> error(outcome.reason)
                        is LanguageAnalysisOutcome.Failed -> error(outcome.message)
                        is LanguageAnalysisOutcome.Cancelled ->
                            error("Document analysis cancelled.")
                    }
                    val entry = checkNotNull(document.fileEntry) { "Could not analyze saved file." }
                    check(entry.status != FileAnalysisStatus.UNSUPPORTED) {
                        "File exceeds analysis limits."
                    }
                    report.entries[path] = entry
                    if (!report.selected(path) ||
                        document.jsonTree == null ||
                        document.descriptor.isTag
                    ) {
                        CompletableFuture.completedFuture(Unit)
                    } else {
                        codec.validate(
                            CodecValidationRequest(
                                stamp,
                                document.descriptor,
                                file.text,
                                cancellation,
                            )
                        )
                                .thenApplyAsync(
                                    { result -> report.codec(document, result) },
                                    executor
                                )
                    }
                }
            },
            executor,
        ).exceptionally { error ->
            report.partial = true
            report.error(path, "runtime.validation", reason(error))
        }

    private class Report(
        private val pack: PackId?,
    ) {

        val entries = linkedMapOf<WorkspacePath, FileIndexEntry>()
        val diagnostics = mutableListOf<Diagnostic>()
        val output = mutableListOf<String>()
        var partial = false
        private var codecChecks = 0

        fun selected(path: WorkspacePath) =
            pack == null || pack == path.packId

        fun error(path: WorkspacePath, code: String, message: String) {
            diagnostics += Diagnostic(
                path,
                null,
                DiagnosticSeverity.ERROR,
                code,
                message,
                "Runtime",
            )
            output += "$path · $message"
        }

        fun codec(document: DocumentAnalysis, result: CodecValidationResult) {
            val path = document.stamp.path
            when (result) {
                is CodecValidationResult.Unsupported -> return
                is CodecValidationResult.Unavailable ->
                    error(path, "runtime.codec-unavailable", result.reason)

                is CodecValidationResult.Valid -> codecChecks++
                is CodecValidationResult.Invalid -> {
                    codecChecks++
                    output += "$path · ${result.rawMessage}"
                    for (message in result.messages) {
                        val pointer =
                            POINTER.find(message)?.groupValues?.get(1)?.let(JsonPath::parse)
                        val range = result.range ?: pointer?.let {
                            document.jsonTree?.rangeOf(it)?.valueRange
                        }
                        diagnostics += Diagnostic(
                            path,
                            range,
                            DiagnosticSeverity.ERROR,
                            "runtime.codec",
                            message,
                            "Codec",
                            document.stamp,
                            details = mapOf(
                                "raw" to result.rawMessage,
                                "location" to if (range == null) "file only" else "field",
                            ),
                        )
                    }
                }
            }
        }

        fun finish(): ValidationResult {
            val problems = diagnostics.filter { selected(it.path) }
            val files = entries.keys.count(::selected)
            val errors = problems.count { it.severity == DiagnosticSeverity.ERROR }
            val warnings = problems.count { it.severity == DiagnosticSeverity.WARNING }
            fun count(value: Int, label: String) =
                "$value $label" + if (value == 1) "" else "s"

            val summary = listOf(
                count(files, "saved file"),
                count(codecChecks, "Codec check"),
                count(errors, "error"),
                count(warnings, "warning"),
            ).joinToString(" · ")
            if (partial)
                output += "Validation incomplete. The saved workspace could not be fully indexed."
            return ValidationResult(
                !partial && errors == 0,
                output + summary,
                problems,
                files,
                codecChecks,
            )
        }

        companion object {

            private val POINTER =
                Regex("""(?:path[:=]?|at)\s+(/[a-zA-Z0-9_~./-]+)""", RegexOption.IGNORE_CASE)

        }

    }

}
