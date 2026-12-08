package top.likoslupus.databench.presentation.search

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionAvailability
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.action.ActionUiState
import top.likoslupus.databench.presentation.state.UiText

class SearchEverywhereModelTest {

    private val pack = PackId.parse("example")!!
    private val file = WorkspacePath.parse(pack, "data/example/function/tick.mcfunction")!!
    private val actions = ActionRegistry.all.map {
        ActionUiState(
            action = it,
            shortcut = null,
            availability = if (it.id == ActionIds.DATAPACK_RELOAD) {
                ActionAvailability(false, UiText("message.databench.action.runtime_unavailable"))
            } else {
                ActionAvailability.ENABLED
            },
        )
    }

    @Test
    fun findsActionsByLabelWords() {
        val result = SearchEverywhereModel.search(
            "save all",
            SearchMode.ACTIONS,
            actions,
            emptyList(),
            emptyList()
        )

        assertTrue(result.any { it.actionId == ActionIds.FILE_SAVE_ALL })
    }

    @Test
    fun findsFilesByPath() {
        val result = SearchEverywhereModel.search(
            "tick",
            SearchMode.FILES,
            actions,
            listOf(file),
            emptyList()
        )

        assertEquals(file, result.first().path)
    }

    @Test
    fun recentResultsRankAheadOfRegularFiles() {
        val result = SearchEverywhereModel.search(
            "tick",
            SearchMode.ALL,
            emptyList(),
            listOf(file),
            listOf(file)
        )

        assertEquals(SearchResultKind.RECENT, result.first().kind)
    }

    @Test
    fun disabledActionsRemainSearchable() {
        val result = SearchEverywhereModel.search(
            "reload",
            SearchMode.ACTIONS,
            actions,
            emptyList(),
            emptyList()
        )

        val action = result.firstOrNull { it.actionId == ActionIds.DATAPACK_RELOAD }
        assertTrue(action != null)
        assertFalse(action!!.enabled)
    }

}
