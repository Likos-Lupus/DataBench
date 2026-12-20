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
    internal val executor: Executor,
    private val analyzeDocument: AnalyzeDocument,
    private val updateIndexedDocument: UpdateIndexedDocument,
    private val commandPort: BrigadierCommandAnalysisPort? = null,
    private val isCurrent: (AnalysisStamp) -> Boolean = { true },
    private val maxCommandBatchSize: Int = DEFAULT_COMMAND_BATCH_SIZE,
    private val maxCommandsPerDocument: Int = DEFAULT_MAX_COMMANDS,
) {

    private val cancellations = java.util.concurrent.ConcurrentHashMap<String, CancellationSource>()
    private val closed = AtomicBoolean(false)
    private val commands = CommandAnalysisCache()

    internal val usesCommandAdapter get() = commandPort != null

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
            run(effectiveRequest)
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
        commands.clear()
    }

    fun isClosed(): Boolean =
        closed.get()

    fun activeRequests(): Int =
        cancellations.size

    private fun run(
        request: ParseRequest,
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
            return CompletableFuture.completedFuture(finish(request, parse, emptyMap()))
        }

        val syntax = (parse.document as? ParsedDocument.McFunction)?.syntax
            ?: return CompletableFuture.completedFuture(finish(request, parse, emptyMap()))
        if (commandPort == null) {
            return CompletableFuture.completedFuture(finish(request, parse, emptyMap()))
        }

        val candidates = commandCandidates(syntax)
        if (candidates.isEmpty()) {
            return CompletableFuture.completedFuture(finish(request, parse, emptyMap()))
        }

        val limited = candidates.take(maxCommandsPerDocument)
        val overflow = candidates.drop(maxCommandsPerDocument)
        val analyses = LinkedHashMap<Int, CommandLineAnalysis>()
        overflow.forEach { line ->
            analyses[line.lineNumber] = CommandLineAnalysis.Unavailable(
                "command analysis limit of $maxCommandsPerDocument lines exceeded"
            )
        }

        val cacheable = commandPort.reusableByText && request.stamp.runtimeGeneration != null
        val pending = if (cacheable) commands.missing(request.stamp, limited, analyses) else limited
        if (pending.isEmpty()) return CompletableFuture.completedFuture(
            finish(
                request,
                parse,
                analyses
            )
        )
        return analyzeBatches(pending, request.cancellation).thenApplyAsync({ results ->
            if (cacheable) {
                val byText = pending.associate { it.text to results[it.lineNumber] }
                for ((lineNumber, text) in limited) {
                    byText[text]?.let { analyses[lineNumber] = it }
                }
                if (!request.cancellation.isCancellationRequested() && isCurrent(request.stamp)) {
                    commands.store(request.stamp, byText)
                }
            } else {
                analyses.putAll(results)
            }
            finish(request, parse, analyses)
        }, executor)
    }

    private fun finish(
        request: ParseRequest,
        parse: ParseResult,
        analyses: Map<Int, CommandLineAnalysis>,
    ): LanguageAnalysisOutcome {
        if (!isCurrent(request.stamp)) {
            return LanguageAnalysisOutcome.Rejected(request.stamp, "analysis result is stale")
        }

        return try {
            request.cancellation.throwIfCancelled()
            val analysis = analyzeDocument.finish(request, parse, analyses)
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
        val port = requireNotNull(commandPort)
        val results = LinkedHashMap<Int, CommandLineAnalysis>(lines.size)
        var stage: CompletionStage<Unit> = CompletableFuture.completedFuture(Unit)
        for (chunk in lines.chunked(maxCommandBatchSize)) {
            stage = stage.thenCompose {
                if (cancellation.isCancellationRequested() || closed.get()) {
                    return@thenCompose CompletableFuture.completedFuture(Unit)
                }
                port.analyze(CommandBatchAnalysisRequest(chunk, cancellation))
                        .handle { batch, error ->
                            val failure = when {
                                error != null -> error.cause?.message ?: error.message
                                ?: "command analysis failed"

                                batch == null || batch.analyses.size != chunk.size ->
                                    "command adapter returned a malformed batch"

                                else -> null
                            }
                            chunk.forEachIndexed { index, line ->
                                results[line.lineNumber] =
                                    if (failure == null) batch.analyses[index]
                                    else CommandLineAnalysis.Unavailable(failure)
                            }
                        }
            }
        }
        return stage.thenApply { results }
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
