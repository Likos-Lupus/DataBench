package top.likoslupus.databench.minecraft.language

import com.mojang.brigadier.ParseResults
import com.mojang.brigadier.context.CommandContextBuilder
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import net.minecraft.client.server.IntegratedServer
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.ObjectiveArgument
import net.minecraft.commands.arguments.ResourceArgument
import net.minecraft.commands.arguments.ResourceOrTagArgument
import net.minecraft.commands.arguments.item.FunctionArgument
import top.likoslupus.databench.application.port.BrigadierCommandAnalysisPort
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.CommandBatchAnalysis
import top.likoslupus.databench.language.mcfunction.CommandBatchAnalysisRequest
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.mcfunction.CommandSourceLine
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * Minecraft-facing Brigadier adapter.
 *
 * All dispatcher, command-source and registry access happens on the integrated server thread. The
 * pure language layer receives only DTOs with relative string ranges, which it maps to absolute
 * UTF-16 document offsets.
 */
class MinecraftBrigadierCommandAdapter(
    private val server: IntegratedServer,
) : BrigadierCommandAnalysisPort {

    override fun analyze(request: CommandBatchAnalysisRequest): CompletionStage<CommandBatchAnalysis> {
        if (!server.isRunning || server.isStopped) {
            return CompletableFuture.completedFuture(
                unavailable(request, "integrated server is not running")
            )
        }
        return try {
            server.submit<CommandBatchAnalysis> {
                analyzeOnServerThread(request)
            }
        } catch (exception: Exception) {
            CompletableFuture.completedFuture(
                unavailable(request, exception.message ?: "command analysis could not be scheduled")
            )
        }
    }

    private fun analyzeOnServerThread(request: CommandBatchAnalysisRequest): CommandBatchAnalysis {
        val started = System.nanoTime()
        val dispatcher = try {
            server.commands.dispatcher
        } catch (exception: Exception) {
            return unavailable(request, exception.message ?: "command dispatcher is unavailable")
        }
        val source = try {
            Commands.createCompilationContext(server.functionCompilationPermissions)
        } catch (exception: Exception) {
            return unavailable(request, exception.message ?: "function compilation context is unavailable")
        }

        val results = request.lines.map { line ->
            if (request.cancellation.isCancellationRequested()) {
                CommandLineAnalysis.Unavailable("command analysis was cancelled")
            } else {
                analyzeLine(dispatcher, source, line)
            }
        }
        return CommandBatchAnalysis(
            analyses = results,
            elapsedNanos = System.nanoTime() - started,
        )
    }

    private fun analyzeLine(
        dispatcher: com.mojang.brigadier.CommandDispatcher<CommandSourceStack>,
        source: CommandSourceStack,
        line: CommandSourceLine,
    ): CommandLineAnalysis =
        try {
            val parsed: ParseResults<CommandSourceStack> = dispatcher.parse(line.text, source)
            val arguments = ArrayList<CommandArgumentAnalysis>()
            collectArguments(parsed.context, line, arguments)
            val firstError = parsed.exceptions.entries
                .minWithOrNull(
                    compareBy<Map.Entry<CommandNode<CommandSourceStack>, com.mojang.brigadier.exceptions.CommandSyntaxException>>(
                        { it.value.cursor.coerceAtLeast(0) },
                        { it.key.name },
                    )
                )
            if (firstError == null) {
                CommandLineAnalysis.Parsed(
                    arguments = arguments,
                    cursor = parsed.reader.cursor.coerceIn(0, line.text.length),
                )
            } else {
                CommandLineAnalysis.Invalid(
                    arguments = arguments,
                    cursor = firstError.value.cursor
                        .takeIf { it >= 0 }
                        ?.coerceIn(0, line.text.length)
                        ?: parsed.reader.cursor.coerceIn(0, line.text.length),
                    message = firstError.value.rawMessage.string,
                )
            }
        } catch (_: com.mojang.brigadier.exceptions.CommandSyntaxException) {
            CommandLineAnalysis.Unavailable("Brigadier rejected the command without a parse result")
        } catch (exception: Exception) {
            CommandLineAnalysis.InternalFailure(
                exception.message ?: exception::class.java.simpleName
            )
        }

    private fun collectArguments(
        context: CommandContextBuilder<CommandSourceStack>,
        line: CommandSourceLine,
        destination: MutableList<CommandArgumentAnalysis>,
        prefix: List<String> = emptyList(),
    ) {
        val path = ArrayList(prefix)
        context.nodes.forEach { parsedNode ->
            val node = parsedNode.node
            path += node.name
            val argumentNode = node as? ArgumentCommandNode<CommandSourceStack, *>
            if (argumentNode != null) {
                val classification = classify(argumentNode.type) ?: return@forEach
                val start = parsedNode.range.start.coerceIn(0, line.text.length)
                val end = parsedNode.range.end.coerceIn(start, line.text.length)
                val role = when (classification.kind) {
                    CommandArgumentKind.OBJECTIVE -> {
                        val parentPath = path.dropLast(1)
                        if (parentPath.endsWithSequence("scoreboard", "objectives", "add")) {
                            CommandArgumentRole.DECLARATION
                        } else {
                            CommandArgumentRole.REFERENCE
                        }
                    }

                    else -> CommandArgumentRole.REFERENCE
                }
                destination += CommandArgumentAnalysis(
                    name = node.name,
                    kind = classification.kind,
                    role = role,
                    relativeRange = TextRange(start, end),
                    text = line.text.substring(start, end),
                    registryId = classification.registryId,
                    acceptsTag = classification.acceptsTag,
                )
            }
        }
        context.child?.let { child ->
            collectArguments(child, line, destination, path)
        }
    }

    private fun classify(type: com.mojang.brigadier.arguments.ArgumentType<*>): Classification? {
        val name = type.javaClass.name
        return when {
            type is FunctionArgument -> Classification(
                kind = CommandArgumentKind.FUNCTION_OR_TAG,
                acceptsTag = true,
            )

            type is ObjectiveArgument -> Classification(CommandArgumentKind.OBJECTIVE)
            type is ResourceOrTagArgument<*> -> Classification(
                kind = CommandArgumentKind.REGISTRY_RESOURCE,
                acceptsTag = true,
            )

            type is ResourceArgument<*> -> Classification(CommandArgumentKind.REGISTRY_RESOURCE)
            name.endsWith("LootTableArgument") -> Classification(CommandArgumentKind.LOOT_TABLE)
            name.endsWith("LootPredicateArgument") -> Classification(CommandArgumentKind.PREDICATE)
            name.endsWith("LootModifierArgument") -> Classification(CommandArgumentKind.ITEM_MODIFIER)
            else -> null
        }
    }

    private fun unavailable(
        request: CommandBatchAnalysisRequest,
        reason: String,
    ): CommandBatchAnalysis =
        CommandBatchAnalysis(
            analyses = request.lines.map { CommandLineAnalysis.Unavailable(reason) },
        )

    private data class Classification(
        val kind: CommandArgumentKind,
        val registryId: String? = null,
        val acceptsTag: Boolean = false,
    )

    private fun List<String>.endsWithSequence(vararg suffix: String): Boolean {
        if (size < suffix.size) return false
        return suffix.indices.all { index ->
            this[size - suffix.size + index] == suffix[index]
        }
    }

}
