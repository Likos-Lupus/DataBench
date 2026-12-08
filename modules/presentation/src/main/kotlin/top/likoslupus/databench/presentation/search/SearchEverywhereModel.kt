package top.likoslupus.databench.presentation.search

import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionUiState
import top.likoslupus.databench.presentation.state.UiText

enum class SearchMode {

    ALL,
    ACTIONS,
    FILES,
    RECENT,

}

enum class SearchResultKind {

    ACTION,
    FILE,
    RECENT,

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
)

object SearchEverywhereModel {

    fun search(
        query: String,
        mode: SearchMode,
        actions: List<ActionUiState>,
        files: List<WorkspacePath>,
        recent: List<WorkspacePath>,
    ): List<SearchResult> {
        val trimmed = query.trim()
        val scored = ArrayList<Scored>()

        if (mode == SearchMode.ALL || mode == SearchMode.ACTIONS) {
            actions.forEach { action ->
                val label = actionLabel(action)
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
            files.forEach { path ->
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
            recent.forEach { path ->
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

        return scored
                .sortedWith(compareByDescending<Scored> { it.score }.thenBy { it.result.title.lowercase() })
                .distinctBy { item ->
                    when (item.result.kind) {
                        SearchResultKind.ACTION -> "action:${item.result.actionId}"
                        else -> "file:${item.result.path}"
                    }
                }
                .map { it.result }
                .take(MAX_RESULTS)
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
        val needle = query.lowercase()
        val haystackTitle = title.lowercase()
        val haystackSubtitle = subtitle.lowercase()
        return when {
            haystackTitle == needle -> 1000
            haystackTitle.startsWith(needle) -> 800
            haystackTitle.split(' ', '.', '/', '-').any { it.startsWith(needle) } -> 650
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

    private const val MAX_RESULTS = 80

}
