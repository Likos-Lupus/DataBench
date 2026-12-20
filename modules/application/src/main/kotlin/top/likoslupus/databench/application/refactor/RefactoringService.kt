package top.likoslupus.databench.application.refactor

import top.likoslupus.databench.application.language.ScanProjectFiles
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.core.workspace.model.WriteResult
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage

class RefactoringService(
    private val port: WorkspacePort,
) {

    fun preview(
        index: IndexSnapshot,
        request: RefactorRequest,
        cancellation: CancellationToken = CancellationToken.NONE,
    ): CompletionStage<WorkspaceEdit> =
        verifyCatalog(index.files.keys, cancellation).thenCompose { readOnly ->
            require(index.status == IndexStatus.READY) { "Wait for a complete project index" }
            var total = 0L
            val originals = linkedMapOf<WorkspacePath, FileContent>()
            serial(index.files.values) { entry ->
                cancellation.throwIfCancelled()
                port.read(entry.path).thenApply { content ->
                    total += content.text.length
                    require(total <= MAX_CHARACTERS) {
                        "Refactoring would exceed the preview memory limit"
                    }
                    require(
                        entry.stamp.workspaceGeneration == index.workspaceGeneration &&
                                entry.contentHash == AnalysisStamp.contentHash(content.text)
                    ) { "Refresh the index before refactoring: ${entry.path}" }
                    originals[entry.path] = content.copy(
                        readOnly = content.readOnly || entry.path in readOnly
                    )
                }
            }.thenCompose { directory(request) }.thenCompose { directory ->
                cancellation.throwIfCancelled()
                val edit =
                    RefactoringPlanner(index, originals, directory, cancellation).plan(request)
                checkDestinations(edit).thenApply { edit }
            }
        }.exceptionally { error ->
            val cause = unwrap(error)
            if (cause is CancellationException) throw cause
            WorkspaceEdit(
                index,
                emptyMap(),
                null,
                emptyMap(),
                emptyMap(),
                emptyMap(),
                emptySet(),
                emptyList(),
                emptyList(),
                listOf(reason(cause)),
            )
        }

    fun apply(
        edit: WorkspaceEdit,
        cancellation: CancellationToken = CancellationToken.NONE,
    ): CompletionStage<RefactoringResult> {
        if (edit.conflicts.isNotEmpty() || !edit.started.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(
                RefactoringResult(
                    false,
                    edit.conflicts.firstOrNull() ?: "This preview has already been applied"
                )
            )
        }
        val transaction = Transaction(edit, cancellation)
        val execution = verifyCatalog(edit.originals.keys, cancellation).thenCompose { readOnly ->
            require(readOnly.none { it in edit.affected }) { "File became read-only" }
            serial(edit.originals.values) { original ->
                cancellation.throwIfCancelled()
                port.read(original.path).thenApply { current ->
                    require(
                        original.stamp == current.stamp && original.text == current.text &&
                                (!current.readOnly || current.path !in edit.affected)
                    ) { "File changed after preview: ${original.path}" }
                }
            }
        }.thenCompose { checkDestinations(edit) }.thenCompose { transaction.run() }
        return execution.handle { _, error ->
            if (error == null) {
                val result = RefactoringResult(true, "Applied ${edit.affected.size} paths")
                CompletableFuture.completedFuture(result)
            } else {
                transaction.rollback(reason(error))
            }
        }.thenCompose { it }
    }

    private fun verifyCatalog(
        paths: Set<WorkspacePath>,
        cancellation: CancellationToken,
    ): CompletionStage<Set<WorkspacePath>> =
        ScanProjectFiles(port).invoke(cancellation).thenApply { scan ->
            cancellation.throwIfCancelled()
            require(
                !scan.truncated &&
                        scan.issues.isEmpty() &&
                        scan.files.map { it.path }.toSet() == paths
            ) {
                "Project files changed or scanning failed. Refresh the workspace."
            }
            scan.files.filter { it.readOnly }.mapTo(mutableSetOf()) { it.path }
        }

    private fun directory(request: RefactorRequest): CompletionStage<DirectoryMove?> {
        if (request !is RefactorRequest.RenameNamespace)
            return CompletableFuture.completedFuture(null)
        val mover = requireNotNull(port as? NamespacePort) {
            "This workspace cannot move namespaces"
        }
        val parts = request.path.relative
        require(parts.size >= 2 && parts[0] == "data") {
            "Select a namespace or one of its resources"
        }
        require(request.namespace.matches(Regex("[a-z0-9_.-]+")) && request.namespace != parts[1]) {
            "Choose a different valid namespace"
        }
        val source = WorkspacePath(request.path.packId, parts.take(2))
        val target = WorkspacePath(request.path.packId, listOf("data", request.namespace))
        return mover.inspectNamespace(source, target).thenApply {
            DirectoryMove(source, target, it)
        }
    }

    private fun checkDestinations(edit: WorkspaceEdit): CompletionStage<Unit> {
        if (edit.directory != null || edit.conflicts.isNotEmpty())
            return CompletableFuture.completedFuture(Unit)
        return serial(edit.moves.values + edit.creations.keys) { target ->
            fun checkParent(path: WorkspacePath): CompletionStage<Unit> =
                port.list(path).thenCompose { entries ->
                    val child = entries.firstOrNull {
                        it.name.equals(target.relative[path.relative.size], true)
                    }
                    if (child == null) CompletableFuture.completedFuture(Unit)
                    else {
                        val relative = child.path.relative
                        require(
                            child.isDirectory &&
                                    relative.size < target.relative.size &&
                                    !child.readOnly &&
                                    target.relative.take(relative.size) == relative
                        ) { "Target already exists or cannot be created: $target" }
                        checkParent(child.path)
                    }
                }
            checkParent(WorkspacePath.packRoot(target.packId))
        }
    }

    private inner class Transaction(
        private val edit: WorkspaceEdit,
        private val cancellation: CancellationToken,
    ) {

        private val stamps = edit.originals.mapValues { it.value.stamp }.toMutableMap()
        private val journal = ArrayDeque<Pair<WorkspacePath, () -> CompletionStage<WriteResult>>>()

        fun run(): CompletionStage<Unit> =
            serial(edit.creations.entries) { (path, text) ->
                step(path, { port.create(path, text.toByteArray()) }) { stamp ->
                    port.delete(path, stamp)
                }
            }.thenCompose {
                serial(edit.textEdits.entries) { (path, changes) ->
                    val original = edit.originals.getValue(path)
                    val buffer = StringBuilder(original.text)
                    for ((range, replacement) in changes) buffer.replace(
                        range.start,
                        range.end,
                        replacement,
                    )
                    step(
                        path,
                        {
                            port.write(path, buffer.toString().toByteArray(), original.stamp)
                        }) { stamp ->
                        port.write(path, original.text.toByteArray(), stamp)
                    }
                }
            }.thenCompose {
                serial(edit.deleted) { path ->
                    val original = edit.originals.getValue(path)
                    step(path, { port.delete(path, original.stamp) }) {
                        port.create(path, original.text.toByteArray())
                    }
                }
            }.thenCompose {
                cancellation.throwIfCancelled()
                val dir = edit.directory
                if (dir != null) {
                    val expected = dir.stamps.mapValues { (path, stamp) -> stamps[path] ?: stamp }
                    (port as NamespacePort).moveNamespace(dir.source, dir.target, expected)
                            .thenApply {
                                checkWrite(dir.source, it)
                                Unit
                            }
                } else {
                    serial(edit.moves.entries) { (source, target) ->
                        port.rename(source, target, stamps.getValue(source)).thenApply {
                            checkWrite(source, it)
                        }
                    }
                }
            }

        private fun step(
            path: WorkspacePath,
            write: () -> CompletionStage<WriteResult>,
            undo: (FileStamp) -> CompletionStage<WriteResult>,
        ): CompletionStage<Unit> {
            cancellation.throwIfCancelled()
            return write().thenApply { result ->
                val stamp = checkWrite(path, result)
                stamps[path] = stamp
                journal.addFirst(path to { undo(stamp) })
            }
        }

        fun rollback(cause: String): CompletionStage<RefactoringResult> {
            val failures = mutableListOf<String>()
            return serial(journal) { (path, undo) ->
                runCatching { undo() }.getOrElse { CompletableFuture.failedFuture(it) }
                        .handle { result, error ->
                            if (result !is WriteResult.Success)
                                failures += "$path: ${error?.let(::reason) ?: result}"
                        }
            }.thenApply {
                val detail = if (failures.isEmpty()) {
                    ""
                } else {
                    " • Recovery required: ${failures.joinToString()}"
                }
                RefactoringResult(false, cause + detail, failures.isNotEmpty())
            }
        }

        private fun checkWrite(path: WorkspacePath, result: WriteResult): FileStamp =
            when (result) {
                is WriteResult.Success -> result.stamp
                is WriteResult.Conflict -> error("File changed during refactoring: $path")
                is WriteResult.Failure -> error("$path: ${result.error.detail ?: result.error}")
            }

    }

    private companion object {

        const val MAX_CHARACTERS = 32L * 1024 * 1024

        fun <T> serial(
            items: Iterable<T>,
            action: (T) -> CompletionStage<*>,
        ): CompletionStage<Unit> {
            var result: CompletionStage<Unit> = CompletableFuture.completedFuture(Unit)
            for (item in items) result = result.thenCompose { action(item).thenApply { } }
            return result
        }

        fun unwrap(error: Throwable): Throwable =
            if (error is CompletionException) error.cause ?: error else error

        fun reason(error: Throwable): String =
            unwrap(error).let { it.message ?: it.javaClass.simpleName }

    }

}
