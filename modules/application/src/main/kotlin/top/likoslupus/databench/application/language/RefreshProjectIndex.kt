package top.likoslupus.databench.application.language

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.index.ProjectIndex
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

data class ProjectFile(
    val path: WorkspacePath,
    val readOnly: Boolean,
)

data class ProjectScanResult(
    val files: List<ProjectFile>,
    val issues: List<String>,
    val truncated: Boolean,
)

class ScanProjectFiles(
    private val port: WorkspacePort,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
    private val maxDepth: Int = DEFAULT_MAX_DEPTH,
) {

    fun invoke(cancellation: CancellationToken = CancellationToken.NONE): CompletionStage<ProjectScanResult> {
        val state = ScanState(cancellation)
        return port.listRoot().thenCompose { roots ->
            val packs = roots.filter { it.isDirectory }
            packs.fold(
                CompletableFuture.completedFuture<List<ProjectFile>>(emptyList())
            ) { stage, pack ->
                stage.thenCompose { accumulated ->
                    if (cancellation.isCancellationRequested()) {
                        state.cancelled = true
                        return@thenCompose CompletableFuture.completedFuture(accumulated)
                    }
                    walk(
                        directory = pack.path,
                        depth = 0,
                        packReadOnly = pack.readOnly,
                        state = state,
                    ).thenApply { found -> accumulated + found }
                }
            }
        }.handle { files, error ->
            if (error != null) {
                ProjectScanResult(
                    files = files.orEmpty(),
                    issues = state.issues + (error.message ?: "workspace scan failed"),
                    truncated = state.truncated,
                )
            } else {
                ProjectScanResult(
                    files = files.orEmpty().sortedBy { it.path.toString() },
                    issues = state.issues.toList(),
                    truncated = state.truncated,
                )
            }
        }
    }

    private fun walk(
        directory: WorkspacePath,
        depth: Int,
        packReadOnly: Boolean,
        state: ScanState,
    ): CompletionStage<List<ProjectFile>> {
        if (state.cancellation.isCancellationRequested()) {
            state.cancelled = true
            return CompletableFuture.completedFuture(emptyList())
        }
        if (depth > maxDepth) {
            state.issues += "directory depth limit reached at $directory"
            return CompletableFuture.completedFuture(emptyList())
        }
        return port.list(directory).thenCompose { entries ->
            val files = ArrayList<ProjectFile>()
            entries.forEach { entry ->
                if (!entry.isDirectory && WorkspacePathRules.isTextFile(entry.path)) {
                    if (state.fileCount >= maxFiles) {
                        state.truncated = true
                    } else {
                        state.fileCount++
                        files += ProjectFile(
                            path = entry.path,
                            readOnly = entry.readOnly || packReadOnly,
                        )
                    }
                }
            }
            val directories = entries.filter { it.isDirectory }
            directories.fold(
                CompletableFuture.completedFuture(files)
            ) { stage, child ->
                stage.thenCompose { accumulated ->
                    walk(
                        directory = child.path,
                        depth = depth + 1,
                        packReadOnly = packReadOnly,
                        state = state,
                    ).thenApply { found -> accumulated + found }
                }
            }
        }
    }

    private class ScanState(
        val cancellation: CancellationToken,
    ) {

        var fileCount: Int = 0
        var truncated: Boolean = false
        var cancelled: Boolean = false
        val issues = ArrayList<String>()

    }

    private companion object {

        const val DEFAULT_MAX_FILES = 20_000
        const val DEFAULT_MAX_DEPTH = 64

    }

}

data class ProjectFileFailure(
    val path: WorkspacePath,
    val message: String,
)

sealed interface ProjectIndexRefreshResult {

    data class Completed(
        val snapshot: IndexSnapshot,
        val indexedFiles: Int,
        val failures: List<ProjectFileFailure>,
        val scanIssues: List<String>,
        val truncated: Boolean,
    ) : ProjectIndexRefreshResult

    data class Rejected(
        val reason: String,
    ) : ProjectIndexRefreshResult

}

class RefreshProjectIndex(
    private val port: WorkspacePort,
    private val scanner: ScanProjectFiles,
    private val coordinator: LanguageAnalysisCoordinator,
    private val index: ProjectIndex,
    private val classifier: DataPackFileClassifier = DataPackFileClassifier(),
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
    private val runtimeGeneration: () -> Long? = { null },
    private val cancellation: CancellationToken = CancellationToken.NONE,
) {

    fun invoke(): CompletionStage<ProjectIndexRefreshResult> {
        val generation = index.snapshot().workspaceGeneration
        val runtime = runtimeGeneration()
        index.setStatus(IndexStatus.INDEXING)

        return scanner.invoke(cancellation).thenCompose { scan ->
            val accumulator = Accumulator()
            scan.files.fold(
                CompletableFuture.completedFuture(Unit)
            ) { stage, file ->
                stage.thenCompose {
                    if (cancellation.isCancellationRequested()) {
                        accumulator.cancelled = true
                        CompletableFuture.completedFuture(Unit)
                    } else if (index.snapshot().workspaceGeneration != generation) {
                        accumulator.stale = true
                        CompletableFuture.completedFuture(Unit)
                    } else {
                        analyzeFile(file, generation, runtime, accumulator)
                    }
                }
            }.thenApply {
                if (accumulator.cancelled || cancellation.isCancellationRequested()) {
                    index.setStatus(IndexStatus.PARTIAL)
                    ProjectIndexRefreshResult.Rejected("project index refresh was cancelled")
                } else if (accumulator.stale || index.snapshot().workspaceGeneration != generation) {
                    index.invalidateWorkspace(index.snapshot().workspaceGeneration)
                    ProjectIndexRefreshResult.Rejected(
                        "workspace generation changed while indexing"
                    )
                } else {
                    val status = when {
                        accumulator.entries.isEmpty() && accumulator.failures.isNotEmpty() ->
                            IndexStatus.FAILED

                        accumulator.failures.isNotEmpty() || scan.truncated ||
                                scan.issues.isNotEmpty() -> IndexStatus.PARTIAL

                        else -> IndexStatus.READY
                    }
                    val currentEditorEntries = index.snapshot().files.values
                            .filter { it.isEditorBacked }
                    val merged = LinkedHashMap<WorkspacePath, FileIndexEntry>()
                    accumulator.entries.forEach { merged[it.path] = it }
                    currentEditorEntries.forEach { editor ->
                        val scanned = merged[editor.path]
                        if (scanned == null || editor.documentVersion >= scanned.documentVersion) {
                            merged[editor.path] = editor
                        }
                    }
                    index.rebuild(merged.values, generation, status)
                    ProjectIndexRefreshResult.Completed(
                        snapshot = index.snapshot(),
                        indexedFiles = merged.size,
                        failures = accumulator.failures.toList(),
                        scanIssues = scan.issues,
                        truncated = scan.truncated,
                    )
                }
            }
        }.exceptionally { error ->
            index.setStatus(IndexStatus.FAILED)
            ProjectIndexRefreshResult.Rejected(
                error.message ?: "project index refresh failed"
            )
        }
    }

    private fun analyzeFile(
        file: ProjectFile,
        generation: Long,
        runtime: Long?,
        accumulator: Accumulator,
    ): CompletionStage<Unit> =
        port.read(file.path)
                .handle { content, error ->
                    content to error
                }
                .thenCompose { (content, error) ->
                    if (error != null || content == null) {
                        accumulator.failures += ProjectFileFailure(
                            path = file.path,
                            message = error?.message ?: "file could not be read",
                        )
                        CompletableFuture.completedFuture(Unit)
                    } else {
                        val stamp = AnalysisStamp.of(
                            text = content.text,
                            path = file.path,
                            documentId = null,
                            documentVersion = 0,
                            workspaceGeneration = generation,
                            runtimeGeneration = runtime,
                            profile = profile,
                        )
                        val descriptor = classifier.classify(file.path)
                        val request = ParseRequest(
                            stamp = stamp,
                            descriptor = descriptor,
                            text = content.text,
                        )
                        coordinator.analyze(request).thenApply { outcome ->
                            when (outcome) {
                                is LanguageAnalysisOutcome.Analyzed -> {
                                    outcome.analysis.fileEntry?.let { entry ->
                                        accumulator.entries += entry
                                    } ?: run {
                                        accumulator.failures += ProjectFileFailure(
                                            file.path,
                                            "analysis produced no index contribution",
                                        )
                                    }
                                }

                                is LanguageAnalysisOutcome.Failed -> accumulator.failures +=
                                    ProjectFileFailure(file.path, outcome.message)

                                is LanguageAnalysisOutcome.Rejected -> accumulator.failures +=
                                    ProjectFileFailure(file.path, outcome.reason)

                                is LanguageAnalysisOutcome.Cancelled -> Unit
                            }
                        }
                    }
                }

    private class Accumulator {

        val entries = ArrayList<FileIndexEntry>()
        val failures = ArrayList<ProjectFileFailure>()
        var stale: Boolean = false
        var cancelled: Boolean = false

    }

}
