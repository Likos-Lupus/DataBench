package top.likoslupus.databench.minecraft.runtime

import net.minecraft.ChatFormatting
import net.minecraft.client.server.IntegratedServer
import net.minecraft.commands.CommandSource
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor
import net.minecraft.resources.FileToIdConverter
import net.minecraft.resources.Identifier
import top.likoslupus.databench.application.runtime.*
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

internal class IntegratedRuntimeServer(
    private val server: IntegratedServer,
    private val workspaceGeneration: Long,
    private val runtimeGeneration: () -> Long?,
    private val version: String,
    private val isCurrent: () -> Boolean,
) : RuntimeServer {

    override fun context(): CompletionStage<RuntimeContextSnapshot> =
        onServer {
            val source = owner()
            val repository = server.packRepository
            val order = repository.selectedIds.withIndex().associate { it.value to it.index }
            val packs = repository.availablePacks.map { pack ->
                val index = order[pack.id]
                RuntimePack(
                    pack.id,
                    pack.id.takeIf { it.startsWith("file/") }?.removePrefix("file/"),
                    index != null,
                    index,
                    pack.compatibility.isCompatible,
                )
            }.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.runtimeId }))
            RuntimeContextSnapshot(
                workspaceGeneration,
                runtimeGeneration(),
                version,
                packs,
                permitted("reload", source),
                permitted("function", source),
            )
        }

    override fun reloadPacks(): CompletionStage<Unit> =
        onServer {
            check(permitted("reload", owner())) {
                "The world owner does not have permission to reload data packs."
            }
            val repository = server.packRepository
            val selected = repository.selectedIds.toMutableSet()
            val disabled = server.worldData.dataConfiguration.dataPacks().disabled.toSet()
            repository.reload()
            selected += repository.availableIds.filterNot { it in disabled }
            server.reloadResources(selected)
        }.thenCompose { it }.thenApply { }

    override fun execute(target: FunctionTarget): CompletionStage<FunctionExecutionResult> =
        onServer {
            val source = owner()
            check(permitted("function", source)) {
                "The world owner does not have permission to run functions."
            }
            val id = Identifier.fromNamespaceAndPath(target.id.namespace, target.id.path)
            val file = FileToIdConverter("function", ".mcfunction").idToFile(id)
            val resource = server.resourceManager.getResource(file).orElse(null)
            check(resource != null && server.functions.get(id).isPresent) {
                "$id is not loaded. Validate and reload the data packs first."
            }
            check(resource.sourcePackId() == "file/${target.path.packId.value}") {
                "$id is supplied by ${resource.sourcePackId()}. The selected file is not active."
            }
            val sink = CommandOutput()
            val context = source.withSource(sink).withCallback { success, result ->
                sink.returnValue = result
                if (!success) sink.failed = true
            }
            val command = "function $id"
            val parsed = server.commands.dispatcher.parse(command, context)
            Commands.validateParseResults(parsed)
            check(parsed.context.lastChild.command != null) {
                "The function command could not be resolved."
            }
            server.commands.performCommand(parsed, command)
            val output =
                listOf("$command · ${source.textName} · ${resource.sourcePackId()}") + sink.lines
            val diagnostics = if (!sink.failed) emptyList() else listOf(
                Diagnostic(
                    target.path,
                    null,
                    DiagnosticSeverity.ERROR,
                    "runtime.function",
                    sink.lines.lastOrNull() ?: "Function execution failed.",
                    "Function",
                ),
            )
            FunctionExecutionResult(!sink.failed, output, diagnostics, sink.returnValue)
        }

    private fun owner(): CommandSourceStack {
        val id = checkNotNull(server.singleplayerProfile) { "The world owner is unavailable." }.id()
        val player = checkNotNull(server.playerList.getPlayer(id)) {
            "The world owner disconnected."
        }
        check(server.isSingleplayerOwner(player.nameAndId())) {
            "This player is not the world owner."
        }
        return player.createCommandSourceStack()
    }

    private fun permitted(command: String, source: CommandSourceStack): Boolean =
        server.commands.dispatcher.root.getChild(command)?.canUse(source) == true

    private fun <T : Any> onServer(action: () -> T): CompletableFuture<T> =
        server.submit<T> {
            check(isCurrent()) { "Workspace closed." }
            action()
        }

    private class CommandOutput : CommandSource {

        val lines = ArrayList<String>()
        var failed = false
        var returnValue: Int? = null

        override fun sendSystemMessage(message: Component) {
            // CommandSourceStack wraps sendFailure in a red component before calling the shared output sink.
            if (message.style.color == TextColor.fromLegacyFormat(ChatFormatting.RED)) failed = true
            if (lines.size < 128) lines += message.string.take(4096)
        }

        override fun acceptsSuccess() = true

        override fun acceptsFailure() = true

        override fun shouldInformAdmins() = false

    }

}
