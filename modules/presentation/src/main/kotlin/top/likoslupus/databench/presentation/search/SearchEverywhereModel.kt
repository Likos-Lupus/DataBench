package top.likoslupus.databench.presentation.search

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.semantic.SymbolKind
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionUiState
import top.likoslupus.databench.presentation.state.UiText
import java.util.*

enum class SearchMode(val labelKey: String) {

    ALL("screen.databench.search.all"),
    FILES("screen.databench.search.tab.files"),
    SYMBOLS("screen.databench.search.symbols"),
    RESOURCE_IDS("screen.databench.search.resources"),
    DATA_PACKS("screen.databench.search.datapacks"),
    REGISTRY("screen.databench.search.registry"),
    RECENT("screen.databench.search.tab.recent"),
    ACTIONS("screen.databench.toolbar.actions"),

}

enum class SearchResultKind {

    ACTION,
    FILE,
    RECENT,
    SYMBOLS,
    REGISTRY,

}

data class SearchResult(
    val kind: SearchResultKind,
    val title: String,
    val subtitle: String? = null,
    val actionId: ActionId? = null,
    val path: WorkspacePath? = null,
    val enabled: Boolean = true,
    val reason: UiText? = null,
    val displayLabel: UiText? = null,
    val icon: ActionIcon? = null,
    val range: TextRange? = null,
    val contentHash: Long? = null,
    val category: SearchMode = when (kind) {
        SearchResultKind.ACTION -> SearchMode.ACTIONS
        SearchResultKind.FILE -> SearchMode.FILES
        SearchResultKind.RECENT -> SearchMode.RECENT
        SearchResultKind.SYMBOLS -> SearchMode.SYMBOLS
        SearchResultKind.REGISTRY -> SearchMode.REGISTRY
    },
)

object SearchEverywhereModel {

    fun search(
        query: String,
        mode: SearchMode,
        actions: List<ActionUiState>,
        files: List<WorkspacePath>,
        recent: List<WorkspacePath>,
        index: IndexSnapshot? = null,
        runtime: RuntimeLanguageSnapshot? = null,
        translate: ((UiText) -> String)? = null,
    ): List<SearchResult> {
        val trimmed = query.trim().lowercase()
        val scored = ArrayList<Scored>()

        if (mode == SearchMode.ALL || mode == SearchMode.ACTIONS) {
            actions.forEach { action ->
                val label = translate?.invoke(action.action.label) ?: actionLabel(action)
                val score = matchScore(trimmed, label, action.id.value)
                if (score != null) {
                    scored += Scored(
                        score,
                        SearchResult(
                            kind = SearchResultKind.ACTION,
                            title = label,
                            subtitle = action.shortcut,
                            actionId = action.id,
                            enabled = action.enabled,
                            reason = action.availability.reason,
                            displayLabel = action.action.label,
                            icon = action.action.icon,
                        ),
                    )
                }
            }
        }

        if (mode == SearchMode.ALL || mode == SearchMode.FILES) {
            val seen = if (mode == SearchMode.ALL) recent.toSet() else emptySet()
            files.forEach { path ->
                if (path in seen) return@forEach
                val title = path.fileName ?: path.toString()
                val score = matchScore(trimmed, title, path.toString())
                if (score != null) {
                    scored += Scored(
                        score,
                        SearchResult(
                            kind = SearchResultKind.FILE,
                            title = title,
                            subtitle = path.toString(),
                            path = path,
                        ),
                    )
                }
            }
        }

        if (mode == SearchMode.ALL || mode == SearchMode.RECENT) {
            recent.distinct().forEach { path ->
                val title = path.fileName ?: path.toString()
                val score = matchScore(trimmed, title, path.toString())
                if (score != null) {
                    scored += Scored(
                        score + 25,
                        SearchResult(
                            kind = SearchResultKind.RECENT,
                            title = title,
                            subtitle = path.toString(),
                            path = path,
                        ),
                    )
                }
            }
        }

        if (mode == SearchMode.ALL || mode == SearchMode.SYMBOLS) {
            index?.declarationsById?.forEach { (id, declarations) ->
                for (declaration in declarations) {
                    val entry = index.files.getValue(declaration.path)
                    if (mode == SearchMode.ALL && declaration.kind != SymbolKind.FUNCTION &&
                        declaration.kind != SymbolKind.SCOREBOARD_OBJECTIVE
                    ) continue
                    val title = if (declaration.kind == SymbolKind.SCOREBOARD_OBJECTIVE) {
                        id.value.substringAfter(':')
                    } else entry.descriptor.resourceId ?: id.value
                    val score = matchScore(trimmed, title, id.value) ?: continue
                    scored += Scored(
                        score + 5,
                        SearchResult(
                            SearchResultKind.SYMBOLS,
                            title,
                            "${declaration.kind.name.lowercase()}   ${entry.path}",
                            path = entry.path,
                            range = declaration.range,
                            contentHash = entry.contentHash,
                            icon = if (entry.descriptor.isTag) {
                                ActionIcon.JSON
                            } else {
                                ActionIcon.FUNCTION
                            },
                        ),
                    )
                }
            }
        }
        if (mode == SearchMode.RESOURCE_IDS ||
            mode == SearchMode.DATA_PACKS ||
            mode == SearchMode.ALL
        ) {
            for (entry in index?.files?.values.orEmpty()) {
                val descriptor = entry.descriptor
                val path = descriptor.path
                val pack = path.packId.value
                val id = descriptor.resourceId?.let { if (descriptor.isTag) "#$it" else it }
                if (mode == SearchMode.DATA_PACKS ||
                    mode == SearchMode.ALL && descriptor.isPackMetadata
                ) {
                    if (!descriptor.isPackMetadata && path.relative.firstOrNull() != "data")
                        continue
                    val title = if (descriptor.isPackMetadata) pack else id ?: descriptor.fileName
                    val score = matchScore(trimmed, title, path.toString()) ?: continue
                    scored += Scored(
                        score + if (descriptor.isPackMetadata) 10 else 0,
                        SearchResult(
                            SearchResultKind.FILE,
                            title,
                            path.toString(),
                            path = path,
                            icon = when {
                                descriptor.isPackMetadata -> ActionIcon.DATAPACK
                                descriptor.fileName.endsWith(".mcfunction") -> ActionIcon.FUNCTION
                                else -> ActionIcon.JSON
                            },
                            category = SearchMode.DATA_PACKS,
                        ),
                    )
                } else if (id != null) {
                    if (mode == SearchMode.ALL &&
                        entry.declarations.any { it.kind == SymbolKind.FUNCTION }
                    )
                        continue
                    val score = matchScore(trimmed, id, path.toString()) ?: continue
                    scored += Scored(
                        score + 5,
                        SearchResult(
                            SearchResultKind.SYMBOLS,
                            id,
                            path.toString(),
                            path = path,
                            icon = if (descriptor.fileName.endsWith(".mcfunction")) {
                                ActionIcon.FUNCTION
                            } else {
                                ActionIcon.JSON
                            },
                            category = SearchMode.RESOURCE_IDS,
                        ),
                    )
                }
            }
        }
        if (mode == SearchMode.REGISTRY || (mode == SearchMode.ALL && trimmed.length >= 2)) {
            val best = PriorityQueue<Scored>(MAX_RESULTS, ranking.reversed())
            for ((registry, values) in runtime?.registries.orEmpty()) {
                for (id in values.entries) {
                    val score = matchScore(trimmed, id, registry) ?: continue
                    if (best.size == MAX_RESULTS && score < best.peek().score) continue
                    best += Scored(
                        score,
                        SearchResult(
                            SearchResultKind.REGISTRY,
                            id,
                            registry,
                            icon = ActionIcon.PACK,
                        ),
                    )
                    if (best.size > MAX_RESULTS) best.remove()
                }
            }
            scored.addAll(best)
        }

        val sorted = scored.sortedWith(ranking)
        if (mode == SearchMode.ACTIONS) return sorted.map { it.result }
        if (mode != SearchMode.ALL && mode != SearchMode.DATA_PACKS) {
            return sorted.take(MAX_RESULTS).map { it.result }
        }
        val groups = sorted.groupBy {
            if (mode == SearchMode.DATA_PACKS) {
                it.result.path?.packId?.value
            } else {
                it.result.category.name
            }
        }
        val visible = groups.values.take(MAX_RESULTS)
        val quota = MAX_RESULTS / visible.size.coerceAtLeast(1)
        var spare = MAX_RESULTS - visible.sumOf { minOf(it.size, quota) }
        return buildList {
            for (group in visible) {
                val count = minOf(group.size, quota + spare)
                spare -= (count - quota).coerceAtLeast(0)
                group.take(count).forEach { add(it.result) }
            }
        }
    }

    private fun actionLabel(action: ActionUiState): String {
        val key = action.action.label.key
        if (!key.startsWith("action.databench.")) return key
        val suffix = key.removePrefix("action.databench.")
        return suffix
                .replace('.', ' ')
                .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
                .split(' ')
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.replaceFirstChar { it.uppercase() }
                }
    }

    private fun matchScore(query: String, title: String, subtitle: String): Int? {
        if (query.isEmpty()) return 0
        val needle = query
        val haystackTitle = title.lowercase()
        val haystackSubtitle = subtitle.lowercase()
        return when {
            haystackTitle == needle -> 1000
            haystackTitle.startsWith(needle) -> 800
            haystackTitle.indices.any { i ->
                haystackTitle[i] in " ./-:#" && haystackTitle.startsWith(needle, i + 1)
            } -> 650

            haystackTitle.contains(needle) -> 500
            haystackSubtitle.contains(needle) -> 300
            fuzzyContains(haystackTitle, needle) -> 150
            else -> null
        }
    }

    private fun fuzzyContains(text: String, query: String): Boolean {
        var index = 0
        query.forEach { character ->
            index = text.indexOf(character, index)
            if (index < 0) return false
            index++
        }
        return true
    }

    private data class Scored(
        val score: Int,
        val result: SearchResult,
    )

    private val ranking = compareByDescending<Scored> { it.score }
            .thenBy(String.CASE_INSENSITIVE_ORDER) {
                if (it.result.kind == SearchResultKind.RECENT) "" else it.result.title
            }
            .thenBy {
                if (it.result.kind == SearchResultKind.RECENT) "" else it.result.subtitle.orEmpty()
            }

    private const val MAX_RESULTS = 80

}
