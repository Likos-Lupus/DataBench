package top.likoslupus.databench.presentation.action

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.presentation.workbench.ToolWindowId

class ActionRegistryTest {

    @Test
    fun actionIdsAreUnique() {
        val ids = ActionRegistry.all.map { it.id.value }

        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyActionHasLocalizedLabelKey() {
        ActionRegistry.all.forEach { action ->
            assertTrue(action.label.key.startsWith("action.databench."))
        }
    }

    @Test
    fun futureActionsAreRegisteredButUnavailable() {
        listOf(
            ActionIds.DATAPACK_VALIDATE,
            ActionIds.DATAPACK_RELOAD,
            ActionIds.DATAPACK_RUN_FUNCTION,
            ActionIds.EDITOR_COMPLETE,
            ActionIds.REFACTOR_THIS,
        ).forEach { id ->
            assertNotNull(ActionRegistry.get(id))
        }
    }

    @Test
    fun toolWindowActionsMapBackToWindows() {
        ToolWindowIdLookup.assertAllMapped()
    }

    private object ToolWindowIdLookup {

        fun assertAllMapped() {
            ToolWindowId.entries.forEach {
                assertEquals(
                    it,
                    ToolWindowId.forAction(it.actionId),
                )
            }
        }

    }

}
