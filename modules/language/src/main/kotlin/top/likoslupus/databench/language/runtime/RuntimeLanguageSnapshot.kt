package top.likoslupus.databench.language.runtime

import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackId

class RegistrySnapshot private constructor(
    val id: String,
    entries: Set<String>,
    tags: Map<String, Set<String>>,
) {

    val entries: Set<String> = entries.toSet()
    val tags: Map<String, Set<String>> = tags.mapValues { it.value.toSet() }

    companion object {

        fun of(
            id: String,
            entries: Collection<String>,
            tags: Map<String, Collection<String>> = emptyMap(),
        ): RegistrySnapshot =
            RegistrySnapshot(
                id = id,
                entries = entries.toSet(),
                tags = tags.mapValues { it.value.toSet() },
            )

    }

}

data class RuntimePackSnapshot(
    val runtimeId: String,
    val workspacePackId: String?,
    val order: Int,
    val enabled: Boolean,
)

class EnabledPackSnapshot private constructor(
    packs: List<RuntimePackSnapshot>,
) {

    val packs: List<RuntimePackSnapshot> = packs.sortedBy { it.order }

    val orderedPackIds: List<String>
        get() = packs.filter { it.enabled }.map { it.runtimeId }

    val workspacePackOrder: List<PackId>
        get() = packs
                .filter { it.enabled }
                .mapNotNull { it.workspacePackId }
                .mapNotNull { PackId.parse(it) }

    fun priorityOf(packId: PackId): Int? {
        val index = workspacePackOrder.indexOf(packId)
        return if (index < 0) null else index
    }

    companion object {

        fun of(packs: Collection<RuntimePackSnapshot>): EnabledPackSnapshot =
            EnabledPackSnapshot(packs.toList())

        val UNKNOWN: EnabledPackSnapshot = EnabledPackSnapshot(emptyList())

    }

}

class CommandTreeSnapshot private constructor(
    rootCommands: Set<String>,
    val commandCount: Int,
    val captured: Boolean,
    usage: Map<String, String>,
) {

    val rootCommands: Set<String> = rootCommands.toSet()
    val usage: Map<String, String> = usage.toMap()

    companion object {

        fun of(
            rootCommands: Collection<String>,
            commandCount: Int,
            captured: Boolean = true,
            usage: Map<String, String> = emptyMap(),
        ): CommandTreeSnapshot =
            CommandTreeSnapshot(
                rootCommands = rootCommands.toSet(),
                commandCount = commandCount,
                captured = captured,
                usage = usage,
            )

        val UNKNOWN: CommandTreeSnapshot = CommandTreeSnapshot(
            rootCommands = emptySet(),
            commandCount = 0,
            captured = false,
            usage = emptyMap(),
        )

    }

}

class RuntimeLanguageSnapshot private constructor(
    val generation: Long,
    val minecraftVersion: String,
    val dataPackFormat: PackFormat?,
    registries: Map<String, RegistrySnapshot>,
    val enabledPacks: EnabledPackSnapshot,
    val commandTree: CommandTreeSnapshot,
    val capturedAtEpochMillis: Long,
    features: Set<String>,
) {

    val registries: Map<String, RegistrySnapshot> = registries.toMap()
    val features: Set<String> = features.toSet()

    fun registry(id: String): RegistrySnapshot? =
        registries[id]

    companion object {

        fun of(
            generation: Long,
            minecraftVersion: String,
            dataPackFormat: PackFormat?,
            registries: Map<String, RegistrySnapshot>,
            enabledPacks: EnabledPackSnapshot,
            commandTree: CommandTreeSnapshot,
            capturedAtEpochMillis: Long,
            features: Set<String> = emptySet(),
        ): RuntimeLanguageSnapshot {
            require(generation >= 0) { "generation must not be negative" }
            require(minecraftVersion.isNotBlank()) { "minecraftVersion must not be blank" }
            return RuntimeLanguageSnapshot(
                generation = generation,
                minecraftVersion = minecraftVersion,
                dataPackFormat = dataPackFormat,
                registries = registries.toMap(),
                enabledPacks = enabledPacks,
                commandTree = commandTree,
                capturedAtEpochMillis = capturedAtEpochMillis,
                features = features.toSet(),
            )
        }

    }

}
