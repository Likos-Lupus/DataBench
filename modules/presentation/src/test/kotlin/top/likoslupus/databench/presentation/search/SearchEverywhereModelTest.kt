package top.likoslupus.databench.presentation.search

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RegistrySnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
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
    fun resourcesUseQualifiedNamesAndPreserveTagAndPackIdentity() {
        val tag =
            requireNotNull(WorkspacePath.parseFull("example/data/example/tags/function/tick.json"))
        val other =
            requireNotNull(WorkspacePath.parseFull("overlay/data/example/function/tick.mcfunction"))
        val metadata = requireNotNull(WorkspacePath.parseFull("overlay/pack.mcmeta"))
        val paths = listOf(file, tag, other, metadata)
        val analyzer = DocumentAnalyzer()
        val files = paths.associateWith { path ->
            val text = if (path == tag) """{"values":[]}""" else ""
            val stamp =
                AnalysisStamp.of(text, path, null, 0, 1, null, MinecraftVersionProfile.current)
            requireNotNull(
                analyzer.analyze(
                    ParseRequest(stamp, analyzer.classify(path), text)
                ).fileEntry
            )
        }
        val index = IndexSnapshot.of(1, 1, files)
        fun find(mode: SearchMode, query: String) =
            SearchEverywhereModel.search(query, mode, emptyList(), paths, emptyList(), index)

        val ids = find(SearchMode.RESOURCE_IDS, "example:tick")
        assertEquals(setOf(file, other, tag), ids.map { it.path }.toSet())
        assertEquals("#example:tick", ids.single { it.path == tag }.title)
        assertEquals(tag, find(SearchMode.RESOURCE_IDS, "#example:tick").single().path)
        val overlay = find(SearchMode.DATA_PACKS, "overlay")
        assertEquals(listOf(metadata, other), overlay.map { it.path })
        val packs = find(SearchMode.DATA_PACKS, "")
        val rows = SearchRows(packs, SearchMode.DATA_PACKS, 4)
        assertEquals(setOf("overlay", "example"), (0 until rows.size).mapNotNull {
            rows.heading(it)?.key
        }.toSet())
        assertEquals(packs.indices.toList(), (0 until rows.size).mapNotNull(rows::item))
    }

    @Test
    fun broadQueriesLeaveRoomForEveryCategoryAndKeepExactRegistryHits() {
        val keys = (0..100).map { "mod:tick_$it" } + "mod:tick"
        val runtime = RuntimeLanguageSnapshot.of(
            0,
            "26.1.2",
            null,
            mapOf("mod:terms" to RegistrySnapshot.of("mod:terms", keys)),
            EnabledPackSnapshot.UNKNOWN,
            CommandTreeSnapshot.UNKNOWN,
            0,
        )
        val files = (0..100).map { WorkspacePath.packRoot(pack).child("tick_$it.json") }
        val items = SearchEverywhereModel.search(
            "tick",
            SearchMode.ALL,
            emptyList(),
            files,
            listOf(file),
            runtime = runtime,
        )
        assertTrue(items.size <= 80)
        assertEquals(setOf(SearchMode.FILES, SearchMode.REGISTRY, SearchMode.RECENT), items.map {
            it.category
        }.toSet())
        assertEquals(2, items.zipWithNext().count { (a, b) -> a.category != b.category })
        val registry = SearchEverywhereModel.search(
            "mod:tick",
            SearchMode.REGISTRY,
            actions,
            files,
            emptyList(),
            runtime = runtime,
        )
        assertEquals("mod:tick", registry.first().title)
    }

    @Test
    fun groupHeadingsDoNotReceiveKeyboardSelectionOrClicks() {
        val items = listOf(
            SearchResult(SearchResultKind.FILE, "a"),
            SearchResult(SearchResultKind.FILE, "b"),
            SearchResult(SearchResultKind.ACTION, "c"),
            SearchResult(SearchResultKind.ACTION, "d"),
        )
        val rows = SearchRows(items, SearchMode.ALL, 2)
        assertNull(rows.item(0))
        assertNull(rows.item(3))
        assertEquals(2, rows.pageFrom(0, 1))
        assertEquals(1, rows.pageFrom(3, -1))
        assertEquals(3, rows.reveal(2, 0))
        assertEquals(0, rows.reveal(0, 5))
        val tiny = SearchRows(items, SearchMode.ALL, 1)
        assertEquals(items.size, tiny.size)
        assertEquals(0, tiny.item(0))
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
