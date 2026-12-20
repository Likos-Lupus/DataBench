package top.likoslupus.databench.minecraft.language

import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.client.server.IntegratedServer
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.completion.CommandCursor
import top.likoslupus.databench.language.completion.CompletionItem
import top.likoslupus.databench.language.completion.CompletionKind
import top.likoslupus.databench.language.completion.CompletionRequest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class MinecraftCompletionAdapter(
    private val server: IntegratedServer,
) {

    fun suggestions(request: CompletionRequest): CompletionStage<List<CompletionItem>> {
        val cursor = CommandCursor.at(request)
        if (cursor == null ||
            !server.isRunning ||
            server.isStopped ||
            request.cancellation.isCancellationRequested()
        ) {
            return CompletableFuture.completedFuture(emptyList())
        }
        return try {
            server.submit<CompletableFuture<List<CompletionItem>>> { onServer(request, cursor) }
                    .thenCompose { it }
                    .completeOnTimeout(emptyList(), 2, TimeUnit.SECONDS)
                    .exceptionally { emptyList() }
        } catch (_: RejectedExecutionException) {
            CompletableFuture.completedFuture(emptyList())
        }
    }

    private fun onServer(
        request: CompletionRequest,
        cursor: CommandCursor,
    ): CompletableFuture<List<CompletionItem>> {
        request.cancellation.throwIfCancelled()
        val dispatcher = server.commands.dispatcher
        val source =
            server.createCommandSourceStack().withPermission(server.functionCompilationPermissions)
                    .withSuppressedOutput()
        val parsed = dispatcher.parse(cursor.prefix, source)
        val context = parsed.context.findSuggestionContext(cursor.prefix.length)
        val start = minOf(context.startPos, cursor.prefix.length)
        val command = parsed.context.build(cursor.prefix)
        val root = context.parent === dispatcher.root
        val kind = if (root) CompletionKind.COMMAND else CompletionKind.ARGUMENT
        val usage = dispatcher.getSmartUsage(context.parent, source)
        // Brigadier's dispatcher requests suggestions from all children, including inaccessible ones.
        val suggestions = usage.mapNotNull { (child, help) ->
            val future = try {
                child.listSuggestions(command, SuggestionsBuilder(cursor.prefix, start))
            } catch (_: Exception) {
                return@mapNotNull null
            }
            future.thenApplyAsync(
                { values ->
                    request.cancellation.throwIfCancelled()
                    values.list.asSequence().mapNotNull candidate@{ suggestion ->
                        val range = suggestion.range
                        if (range.start < 0 || range.end !in range.start..cursor.prefix.length)
                            return@candidate null
                        val end = if (range.end == cursor.prefix.length) {
                            cursor.range.end
                        } else {
                            cursor.start + range.end
                        }
                        val label = suggestion.text
                        CompletionItem(
                            label,
                            label,
                            TextRange(cursor.start + range.start, end),
                            kind,
                            detail = child.usageText,
                            documentation = suggestion.tooltip?.string ?: help,
                            priority = if (root) 75 else 60,
                            provider = "brigadier",
                        )
                    }.take(512).toList()
                },
                server,
            ).exceptionally { emptyList() }
        }
        return CompletableFuture.allOf(*suggestions.toTypedArray()).thenApply {
            request.cancellation.throwIfCancelled()
            suggestions.flatMap { it.getNow(emptyList()) }
        }
    }

}
