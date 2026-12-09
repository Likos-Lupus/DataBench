package top.likoslupus.databench.application.language

import top.likoslupus.databench.application.port.BrigadierCommandAnalysisPort
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalysis
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.index.IndexRejection
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.mcfunction.CommandBatchAnalysisRequest
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.mcfunction.CommandSourceLine
import top.likoslupus.databench.language.mcfunction.McFunctionFileSyntax
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface LanguageAnalysisOutcome {

    data class Analyzed(val analysis: DocumentAnalysis) : LanguageAnalysisOutcome

    data class Rejected(val stamp: AnalysisStamp, val reason: String) : LanguageAnalysisOutcome

    data class Failed(val stamp: AnalysisStamp, val message: String) : LanguageAnalysisOutcome

    data class Cancelled(val stamp: AnalysisStamp) : LanguageAnalysisOutcome

}

/**
 * Coordinates pure parsing, Minecraft command analysis and index publication.
 *
 * The executor is supplied by the workspace/Minecraft adapter. No method blocks a caller or creates
 * an executor. Results are accepted only while [isCurrent] reports that their stamp still matches
 * the current document, workspace and runtime generations.
 */
class LanguageAnalysisCoordinator(
    private val executor: Executor,
    private val analyzeDocument: AnalyzeDocument,
    private val updateIndexedDocument: UpdateIndexedDocument,
    private val commandPort: BrigadierCommandAnalysisPort? = null,
    private val isCurrent: (AnalysisStamp) -> Boolean = { true },
    private val maxCommandBatchSize: Int = DEFAULT_COMMAND_BATCH_SIZE,
    private val maxCommandsPerDocument: Int = DEFAULT_MAX_COMMANDS,
) {

    private val cancellations = java.util.concurrent.ConcurrentHashMap<String, CancellationSource>()
    private val closed = AtomicBoolean(false)

    fun analyze(request: ParseRequest): CompletionStage<LanguageAnalysisOutcome> {
        if (closed.get()) {
            return CompletableFuture.completedFuture(
                LanguageAnalysisOutcome.Rejected(request.stamp, "language analysis is closed")
            )
        }

        if (!isCurrent(request.stamp)) {
            return CompletableFuture.completedFuture(
                LanguageAnalysisOutcome.Rejected(request.stamp, "analysis request is already stale")
            )
        }

        val key = request.stamp.documentId?.value ?: request.stamp.path.toString()
        val source = CancellationSource()
        cancellations.put(key, source)?.cancel()
        val combined = CancellationToken {
            source.isCancelled || request.cancellation.isCancellationRequested()
        }
        val effectiveRequest = request.copy(cancellation = combined)

        val stage = submit(effectiveRequest) {
            run(effectiveRequest, source.token)
        }
        stage.whenComplete { _, _ -> cancellations.remove(key, source) }
        return stage
    }

    fun analyzeAndIndex(request: ParseRequest): CompletionStage<IndexUpdateResult> =
        analyze(request).thenApply { outcome ->
            when (outcome) {
                is LanguageAnalysisOutcome.Analyzed -> {
                    if (!isCurrent(request.stamp)) {
                        IndexUpdateResult.Rejected(
                            IndexRejection.STALE_DOCUMENT,
                            "analysis became stale before index publication",
                        )
                    } else {
                        updateIndexedDocument.invoke(outcome.analysis, request.stamp)
                    }
                }

                is LanguageAnalysisOutcome.Rejected -> IndexUpdateResult.Rejected(
                    IndexRejection.STALE_DOCUMENT,
                    outcome.reason,
                )

                is LanguageAnalysisOutcome.Cancelled -> IndexUpdateResult.Rejected(
                    IndexRejection.STALE_DOCUMENT,
                    "analysis was cancelled",
                )

                is LanguageAnalysisOutcome.Failed -> IndexUpdateResult.Rejected(
                    IndexRejection.NO_CONTRIBUTION,
                    outcome.message,
                )
            }
        }

    fun cancel(documentId: DocumentId) {
        cancellations.remove(documentId.value)?.cancel()
    }

    fun cancel(path: WorkspacePath) {
        cancellations.remove(path.toString())?.cancel()
    }

    fun cancelAll() {
        val keys = cancellations.keys.toList()
        keys.forEach { key -> cancellations.remove(key)?.cancel() }
    }

    fun close() {
        closed.set(true)
        cancelAll()
    }

    fun isClosed(): Boolean =
        closed.get()

    fun activeRequests(): Int =
        cancellations.size

    private fun run(
        request: ParseRequest,
        token: CancellationToken,
    ): CompletionStage<LanguageAnalysisOutcome> {
        if (!isCurrent(request.stamp)) {
            return CompletableFuture.completedFuture(
                LanguageAnalysisOutcome.Rejected(request.stamp, "analysis request is stale")
            )
        }

        val parse = try {
            analyzeDocument.parse(request)
        } catch (_: java.util.concurrent.CancellationException) {
            return CompletableFuture.completedFuture(LanguageAnalysisOutcome.Cancelled(request.stamp))
        } catch (exception: Exception) {
            return CompletableFuture.completedFuture(
                LanguageAnalysisOutcome.Failed(request.stamp, failureMessage(exception))
            )
        }

        if (parse is ParseResult.Cancelled) {
            return CompletableFuture.completedFuture(LanguageAnalysisOutcome.Cancelled(request.stamp))
        }

        if (parse !is ParseResult.Parsed) {
            return CompletableFuture.completedFuture(finish(request, emptyMap()))
        }

        val syntax = (parse.document as? ParsedDocument.McFunction)?.syntax
            ?: return CompletableFuture.completedFuture(finish(request, emptyMap()))
        if (commandPort == null) {
            return CompletableFuture.completedFuture(finish(request, emptyMap()))
        }

        val candidates = commandCandidates(syntax)
        if (candidates.isEmpty()) {
            return CompletableFuture.completedFuture(finish(request, emptyMap()))
        }

        val limited = candidates.take(maxCommandsPerDocument)
        val overflow = candidates.drop(maxCommandsPerDocument)
        val analyses = LinkedHashMap<Int, CommandLineAnalysis>()
        overflow.forEach { line ->
            analyses[line.lineNumber] = CommandLineAnalysis.Unavailable(
                "command analysis limit of $maxCommandsPerDocument lines exceeded"
            )
        }

        return analyzeBatches(limited, request.cancellation)
                .thenApplyAsync({ batchAnalyses ->
                    analyses.putAll(batchAnalyses)
                    finish(request, analyses)
                }, executor)
    }

    private fun finish(
        request: ParseRequest,
        analyses: Map<Int, CommandLineAnalysis>,
    ): LanguageAnalysisOutcome {
        if (!isCurrent(request.stamp)) {
            return LanguageAnalysisOutcome.Rejected(request.stamp, "analysis result is stale")
        }

        return try {
            val analysis = analyzeDocument.invoke(request, analyses)
            if (!isCurrent(request.stamp)) {
                LanguageAnalysisOutcome.Rejected(request.stamp, "analysis result is stale")
            } else {
                LanguageAnalysisOutcome.Analyzed(analysis)
            }
        } catch (_: java.util.concurrent.CancellationException) {
            LanguageAnalysisOutcome.Cancelled(request.stamp)
        } catch (exception: Exception) {
            LanguageAnalysisOutcome.Failed(request.stamp, failureMessage(exception))
        }
    }

    private fun commandCandidates(syntax: McFunctionFileSyntax): List<CommandSourceLine> =
        syntax.commandLines
                .asSequence()
                .filter { it.isStaticallyAnalyzable }
                .filter { it.commandText.isNotEmpty() }
                .map { line ->
                    CommandSourceLine(
                        lineNumber = line.lineNumber,
                        text = line.commandText,
                        sourceOffset = line.commandRange.start,
                    )
                }
                .toList()

    private fun analyzeBatches(
        lines: List<CommandSourceLine>,
        cancellation: CancellationToken,
    ): CompletionStage<Map<Int, CommandLineAnalysis>> {
        var stage: CompletionStage<Map<Int, CommandLineAnalysis>> =
            CompletableFuture.completedFuture(emptyMap())
        lines.chunked(maxCommandBatchSize).forEach { chunk ->
            stage = stage.thenCompose { accumulated ->
                if (cancellation.isCancellationRequested() || closed.get()) {
                    val withCancelled = LinkedHashMap(accumulated)
                    chunk.forEach { line ->
                        withCancelled[line.lineNumber] = CommandLineAnalysis.Unavailable("cancelled")
                    }
                    CompletableFuture.completedFuture(withCancelled)
                } else {
                    val port = commandPort
                    if (port == null) {
                        val next = LinkedHashMap(accumulated)
                        chunk.forEach { line ->
                            next[line.lineNumber] = CommandLineAnalysis.Unavailable(
                                "command analysis port is unavailable"
                            )
                        }
                        return@thenCompose CompletableFuture.completedFuture(next)
                    }
                    port.analyze(CommandBatchAnalysisRequest(chunk, cancellation))
                            .handle { batch, error ->
                                val next = LinkedHashMap(accumulated)
                                if (error != null) {
                                    chunk.forEach { line ->
                                        next[line.lineNumber] = CommandLineAnalysis.Unavailable(
                                            error.cause?.message ?: error.message
                                            ?: "command analysis failed"
                                        )
                                    }
                                } else if (batch == null || batch.analyses.size != chunk.size) {
                                    chunk.forEach { line ->
                                        next[line.lineNumber] = CommandLineAnalysis.Unavailable(
                                            "command adapter returned a malformed batch"
                                        )
                                    }
                                } else {
                                    chunk.forEachIndexed { index, line ->
                                        next[line.lineNumber] = batch.analyses[index]
                                    }
                                }
                                next
                            }
                }
            }
        }
        return stage
    }

    private fun submit(
        request: ParseRequest,
        block: () -> CompletionStage<LanguageAnalysisOutcome>,
    ): CompletionStage<LanguageAnalysisOutcome> {
        val result = CompletableFuture<LanguageAnalysisOutcome>()
        try {
            executor.execute {
                try {
                    block().whenComplete { outcome, error ->
                        if (error != null) {
                            result.completeExceptionally(error)
                        } else if (outcome != null) {
                            result.complete(outcome)
                        } else {
                            result.completeExceptionally(
                                IllegalStateException("analysis produced no outcome")
                            )
                        }
                    }
                } catch (exception: Exception) {
                    result.complete(
                        LanguageAnalysisOutcome.Failed(
                            request.stamp,
                            failureMessage(exception),
                        )
                    )
                }
            }
        } catch (_: RejectedExecutionException) {
            result.complete(
                LanguageAnalysisOutcome.Failed(
                    request.stamp,
                    "language analysis queue is full",
                )
            )
        }
        return result
    }

    private fun failureMessage(exception: Exception): String =
        exception.message ?: exception::class.java.simpleName

    private companion object {

        const val DEFAULT_COMMAND_BATCH_SIZE = 128
        const val DEFAULT_MAX_COMMANDS = 5_000

    }

}
