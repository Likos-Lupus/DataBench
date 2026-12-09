package top.likoslupus.databench.minecraft.language

import net.minecraft.client.server.IntegratedServer
import net.minecraft.core.Registry
import net.minecraft.core.registries.Registries
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RegistrySnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.runtime.RuntimePackSnapshot
import top.likoslupus.databench.application.port.RuntimeLanguageDataPort
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicLong

/**
 * Captures the declared runtime-data allowlist on the integrated server thread.
 *
 * The published snapshot contains strings and value objects only. No registry, dispatcher, server
 * or Codec instance escapes this adapter.
 */
class MinecraftRuntimeLanguageDataProvider(
    private val server: IntegratedServer,
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
) : RuntimeLanguageDataPort {

    private val generations = AtomicLong(0)
    private val closed = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var latest: RuntimeLanguageSnapshot? = null

    override fun capture(): CompletionStage<RuntimeLanguageSnapshot> {
        if (closed.get() || !server.isRunning || server.isStopped) {
            return CompletableFuture.failedFuture(
                IllegalStateException("integrated server is not available for runtime data capture")
            )
        }
        return try {
            server.submit<RuntimeLanguageSnapshot> {
                val snapshot = captureOnServerThread()
                latest = snapshot
                snapshot
            }
        } catch (exception: Exception) {
            CompletableFuture.failedFuture(exception)
        }
    }

    override fun current(): RuntimeLanguageSnapshot? =
        latest

    override fun invalidate() {
        latest = null
    }

    fun close() {
        closed.set(true)
        latest = null
    }

    private fun captureOnServerThread(): RuntimeLanguageSnapshot {
        val generation = generations.incrementAndGet()
        val registries = LinkedHashMap<String, RegistrySnapshot>()
        val registryAccess = server.registryAccess()
        captureInto(registries, "minecraft:item") {
            snapshotOf("minecraft:item", registryAccess.lookupOrThrow(Registries.ITEM))
        }
        captureInto(registries, "minecraft:block") {
            snapshotOf("minecraft:block", registryAccess.lookupOrThrow(Registries.BLOCK))
        }
        captureInto(registries, "minecraft:entity_type") {
            snapshotOf("minecraft:entity_type", registryAccess.lookupOrThrow(Registries.ENTITY_TYPE))
        }
        captureInto(registries, "minecraft:enchantment") {
            snapshotOf(
                "minecraft:enchantment",
                registryAccess.lookupOrThrow(Registries.ENCHANTMENT),
            )
        }

        val packs = server.packRepository.selectedPacks.mapIndexed { index, pack ->
            RuntimePackSnapshot(
                runtimeId = pack.id,
                workspacePackId = workspacePackId(pack.id),
                order = index,
                enabled = true,
            )
        }
        val dispatcher = server.commands.dispatcher
        val root = dispatcher.root
        val commandTree = CommandTreeSnapshot.of(
            rootCommands = root.children.map { it.name },
            commandCount = root.children.sumOf { countNodes(it) },
            captured = true,
        )

        return RuntimeLanguageSnapshot.of(
            generation = generation,
            minecraftVersion = profile.minecraftVersion,
            dataPackFormat = profile.dataPackFormat,
            registries = registries,
            enabledPacks = EnabledPackSnapshot.of(packs),
            commandTree = commandTree,
            capturedAtEpochMillis = System.currentTimeMillis(),
        )
    }

    private fun captureInto(
        destination: MutableMap<String, RegistrySnapshot>,
        id: String,
        capture: () -> RegistrySnapshot,
    ) {
        val snapshot = try {
            capture()
        } catch (_: Exception) {
            return
        }
        destination[id] = snapshot
    }

    private fun <T : Any> snapshotOf(
        id: String,
        registry: Registry<T>,
    ): RegistrySnapshot {
        val entries = registry.keySet().map { it.toString() }.toSet()
        val tags = registry.getTags()
            .toList()
            .associate { tag ->
                val tagId = tag.key().location().toString()
                val values = tag.stream()
                    .toList()
                    .mapNotNull { holder -> registry.getKey(holder.value())?.toString() }
                    .toSet()
                tagId to values
            }
        return RegistrySnapshot.of(id, entries, tags)
    }

    private fun countNodes(node: com.mojang.brigadier.tree.CommandNode<*>): Int =
        1 + node.children.sumOf { countNodes(it) }

    private fun workspacePackId(runtimeId: String): String? {
        val name = when {
            runtimeId.startsWith("file/") -> runtimeId.substringAfter("file/")
            else -> return null
        }
        return name.removeSuffix(".zip")
    }

}
