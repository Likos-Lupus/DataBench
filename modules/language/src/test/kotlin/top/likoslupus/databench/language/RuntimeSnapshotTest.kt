package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.language.runtime.*

class RuntimeSnapshotTest {

    @Test
    fun registrySnapshotDoesNotRetainMutableInputCollections() {
        val entries = mutableSetOf("minecraft:stone")
        val tags = mutableMapOf("minecraft:planks" to mutableSetOf("minecraft:oak_planks"))
        val snapshot = RegistrySnapshot.of("minecraft:item", entries, tags)

        entries += "minecraft:dirt"
        tags.getValue("minecraft:planks") += "minecraft:spruce_planks"

        assertEquals(setOf("minecraft:stone"), snapshot.entries)
        assertEquals(setOf("minecraft:oak_planks"), snapshot.tags.getValue("minecraft:planks"))
    }

    @Test
    fun enabledPackOrderIsExplicitAndWorkspaceIdsAreMapped() {
        val snapshot = EnabledPackSnapshot.of(
            listOf(
                RuntimePackSnapshot("vanilla", null, 0, true),
                RuntimePackSnapshot("file/base", "base", 1, true),
                RuntimePackSnapshot("file/addon", "addon", 2, false),
            )
        )
        assertEquals(listOf("vanilla", "file/base"), snapshot.orderedPackIds)
        assertEquals(listOf("base"), snapshot.workspacePackOrder.map { it.value })
        assertEquals(0, snapshot.priorityOf(packId("base")))
        assertNull(snapshot.priorityOf(packId("addon")))
    }

    @Test
    fun runtimeSnapshotExposesOnlyImmutableValues() {
        val registries = mutableMapOf(
            "minecraft:item" to RegistrySnapshot.of("minecraft:item", listOf("minecraft:stone"))
        )
        val features = mutableSetOf("minecraft:update_1_21")
        val snapshot = RuntimeLanguageSnapshot.of(
            generation = 4,
            minecraftVersion = "26.1.2",
            dataPackFormat = PackFormat(101, 1),
            registries = registries,
            enabledPacks = EnabledPackSnapshot.UNKNOWN,
            commandTree = CommandTreeSnapshot.of(listOf("give"), 3),
            capturedAtEpochMillis = 123L,
            features = features,
        )

        registries.clear()
        features += "other"
        assertEquals(setOf("minecraft:item"), snapshot.registries.keys)
        assertEquals(setOf("minecraft:update_1_21"), snapshot.features)
        assertEquals(listOf("give"), snapshot.commandTree.rootCommands.toList())
    }

    private fun packId(value: String): PackId = PackId.parse(value)!!
}
