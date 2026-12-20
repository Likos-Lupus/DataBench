package top.likoslupus.databench.application.language

import top.likoslupus.databench.application.port.BatchWorkspaceReader
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicLong

data class ProjectFile(
    val path: WorkspacePath,
    val readOnly: Boolean,
    val size: Long = 0,
)

data class ProjectScanResult(
    val files: List<ProjectFile>,
    val issues: List<String>,
    val truncated: Boolean,
)

internal fun WorkspacePort.fileBatches(files: List<ProjectFile>) = sequence {
    val reader = this@fileBatches as? BatchWorkspaceReader
    val count = if (reader == null) 4 else minOf(32, reader.maxBatchFiles * 2)
    val limit = reader?.maxBatchBytes ?: 512 * 1024
    require(count > 0 && limit > 0)
    var start = 0
    while (start < files.size) {
        var end = start
        var bytes = 0L
        while (end < files.size && end - start < count) {
            val size = files[end].size.coerceIn(0, limit.toLong())
            if (end > start && bytes + size > limit) break
            bytes += size
            end++
        }
        yield(files.subList(start, end))
        start = end
    }
}

internal fun WorkspacePort.readFiles(
    targets: Map<WorkspacePath, FileStamp.Present?>,
): List<CompletionStage<FileContent?>> {
    if (this !is BatchWorkspaceReader) {
        return targets.keys.map { path -> read(path).thenApply<FileContent?> { it } }
    }
    return targets.entries.chunked(maxBatchFiles).flatMap { chunk ->
        val batch = readBatch(chunk.associate { it.key to it.value })
        chunk.map { (path, _) -> batch.thenApply { it.getValue(path).getOrThrow() } }
    }
}

class ScanProjectFiles(
    private val port: WorkspacePort,
    private val maxFiles: Int = DEFAULT_MAX_FILES,
    private val maxDepth: Int = DEFAULT_MAX_DEPTH,
) {

    fun invoke(cancellation: CancellationToken = CancellationToken.NONE): CompletionStage<ProjectScanResult> =
        scan(port.listRoot(), cancellation)

    internal fun scan(
        listing: CompletionStage<List<FileEntry>>,
        cancellation: CancellationToken,
    ): CompletionStage<ProjectScanResult> {
        val state = ScanState(cancellation)
        return listing.thenCompose { roots ->
            val packs = roots.filter { it.isDirectory }
            packs.fold(CompletableFuture.completedFuture(Unit)) { stage, pack ->
                stage.thenCompose {
                    if (cancellation.isCancellationRequested()) {
                        return@thenCompose CompletableFuture.completedFuture(Unit)
                    }
                    walk(
                        directory = pack.path,
                        depth = 0,
                        packReadOnly = pack.readOnly,
                        state = state,
                    )
                }
            }
        }.handle { _, error ->
            if (error != null) {
                ProjectScanResult(
                    files = state.files.sortedBy { it.path.toString() },
                    issues = state.issues + (error.message ?: "workspace scan failed"),
                    truncated = state.truncated,
                )
            } else {
                ProjectScanResult(
                    files = state.files.sortedBy { it.path.toString() },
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
    ): CompletionStage<Unit> {
        if (state.cancellation.isCancellationRequested()) {
            return CompletableFuture.completedFuture(Unit)
        }
        if (depth > maxDepth) {
            state.issues += "directory depth limit reached at $directory"
            return CompletableFuture.completedFuture(Unit)
        }
        return port.list(directory).thenCompose { entries ->
            entries.forEach { entry ->
                if (!entry.isDirectory && WorkspacePathRules.isTextFile(entry.path)) {
                    if (state.files.size >= maxFiles) {
                        state.truncated = true
                    } else {
                        state.files += ProjectFile(
                            path = entry.path,
                            readOnly = entry.readOnly || packReadOnly,
                            size = entry.size,
                        )
                    }
                }
            }
            val directories = entries.filter { it.isDirectory }
            directories.fold(CompletableFuture.completedFuture(Unit)) { stage, child ->
                stage.thenCompose {
                    walk(
                        directory = child.path,
                        depth = depth + 1,
                        packReadOnly = packReadOnly,
                        state = state,
                    )
                }
            }
        }
    }

    private class ScanState(
        val cancellation: CancellationToken,
    ) {

        val files = ArrayList<ProjectFile>()
        var truncated: Boolean = false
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
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
    private val runtimeGeneration: () -> Long? = { null },
    private val cancellation: CancellationToken = CancellationToken.NONE,
) {

    private data class Saved(val stamp: FileStamp.Present, val entry: FileIndexEntry)

    private val refreshId = AtomicLong()

    @Volatile
    private var saved = emptyMap<WorkspacePath, Saved>()

    fun invoke(): CompletionStage<ProjectIndexRefreshResult> {
        val id = synchronized(this) {
            index.setStatus(IndexStatus.INDEXING)
            refreshId.incrementAndGet()
        }
        val generation = index.snapshot().workspaceGeneration
        val runtime = runtimeGeneration()
        val previous = saved
        val token = CancellationToken {
            cancellation.isCancellationRequested() || id != refreshId.get() ||
                    index.snapshot().workspaceGeneration != generation
        }
        return scanner.invoke(token).thenCompose { scan ->
            val accumulated = Accumulator()
            var stage: CompletionStage<Unit> = CompletableFuture.completedFuture(Unit)
            for (batch in port.fileBatches(scan.files)) {
                stage = stage.thenCompose {
                    if (token.isCancellationRequested()) CompletableFuture.completedFuture(Unit)
                    else process(batch, previous, generation, runtime, token, accumulated)
                }
            }
            stage.thenApplyAsync({
                synchronized(this) {
                    if (token.isCancellationRequested() || runtimeGeneration() != runtime) {
                        markAborted(id, generation, IndexStatus.PARTIAL)
                        ProjectIndexRefreshResult.Rejected("project index refresh cancelled or superseded")
                    } else {
                        publish(scan, accumulated, generation)
                    }
                }
            }, coordinator.executor)
        }.exceptionally { error ->
            markAborted(id, generation, IndexStatus.FAILED)
            ProjectIndexRefreshResult.Rejected(error.message ?: "project index refresh failed")
        }
    }

    @Synchronized
    private fun markAborted(id: Long, generation: Long, status: IndexStatus) {
        if (id == refreshId.get() && index.snapshot().workspaceGeneration == generation) {
            index.setStatus(status)
        }
    }

    private fun publish(
        scan: ProjectScanResult,
        accumulated: Accumulator,
        generation: Long,
    ): ProjectIndexRefreshResult {
        val failed = accumulated.failures.isNotEmpty()
        val status = when {
            accumulated.saved.isEmpty() && failed -> IndexStatus.FAILED
            failed || scan.truncated || scan.issues.isNotEmpty() -> IndexStatus.PARTIAL
            else -> IndexStatus.READY
        }
        val entries = accumulated.saved.values.map { it.entry }
        val snapshot = index.publishDisk(entries, generation, status)
            ?: return ProjectIndexRefreshResult.Rejected("workspace changed")
        saved = accumulated.saved
        return ProjectIndexRefreshResult.Completed(
            snapshot,
            snapshot.files.size,
            accumulated.failures.toList(),
            scan.issues,
            scan.truncated,
        )
    }

    private fun process(
        files: List<ProjectFile>,
        previous: Map<WorkspacePath, Saved>,
        generation: Long,
        runtime: Long?,
        token: CancellationToken,
        accumulated: Accumulator,
    ): CompletionStage<Unit> {
        val targets = files.associate { file ->
            val known = previous[file.path]?.takeIf {
                val entry = it.entry
                entry.stamp.workspaceGeneration == generation && entry.stamp.runtimeGeneration == runtime &&
                        entry.status != FileAnalysisStatus.FAILED && entry.status != FileAnalysisStatus.CANCELLED &&
                        (!coordinator.usesCommandAdapter || runtime != null && entry.referencesComplete)
            }
            file.path to known?.stamp
        }
        val tasks = port.readFiles(targets).mapIndexed { i, read ->
            val path = files[i].path
            read.thenCompose { content ->
                token.throwIfCancelled()
                val cached = previous[path]
                if (content == null) {
                    check(targets[path] != null)
                    return@thenCompose CompletableFuture.completedFuture(requireNotNull(cached))
                }
                require(content.path == path)
                val stamp = content.stamp as? FileStamp.Present ?: error("missing file stamp")
                if (cached != null && targets[path] == stamp && cached.entry.contentHash ==
                    AnalysisStamp.contentHash(content.text)
                ) return@thenCompose CompletableFuture.completedFuture(cached)
                analyze(content, generation, runtime, token).thenApply { Saved(stamp, it) }
            }.handle { result, error ->
                if (error == null) Result.success(result) else Result.failure(error)
            }.toCompletableFuture()
        }
        return CompletableFuture.allOf(*tasks.toTypedArray()).thenApply {
            tasks.forEachIndexed { i, task ->
                val path = files[i].path
                task.join().fold({ result ->
                    accumulated.saved[path] = result
                }, { error ->
                    accumulated.failures += ProjectFileFailure(
                        path,
                        error.message ?: "file could not be read"
                    )
                })
            }
        }
    }

    private fun analyze(
        content: FileContent,
        generation: Long,
        runtime: Long?,
        token: CancellationToken,
    ): CompletionStage<FileIndexEntry> {
        val stamp =
            AnalysisStamp.of(content.text, content.path, null, 0, generation, runtime, profile)
        val request = ParseRequest(stamp, classifier.classify(content.path), content.text, token)
        return coordinator.analyze(request).thenApply { outcome ->
            when (outcome) {
                is LanguageAnalysisOutcome.Analyzed ->
                    outcome.analysis.fileEntry ?: error("analysis produced no index contribution")

                is LanguageAnalysisOutcome.Failed -> error(outcome.message)
                is LanguageAnalysisOutcome.Rejected -> error(outcome.reason)
                is LanguageAnalysisOutcome.Cancelled -> error("analysis cancelled")
            }
        }
    }

    private class Accumulator {

        val saved = LinkedHashMap<WorkspacePath, Saved>()
        val failures = ArrayList<ProjectFileFailure>()
    }

}
