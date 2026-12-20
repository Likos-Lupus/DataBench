package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.TextRange

enum class EditorDecorationKind {

    SEARCH_MATCH,
    ACTIVE_SEARCH_MATCH,
    BRACKET_MATCH,

}

data class EditorDecoration(
    val kind: EditorDecorationKind,
    val range: TextRange,
    val source: String = "editor",
)

class EditorDecorations(
    private val matches: List<TextRange>,
    private val overlays: List<EditorDecoration>,
) : AbstractList<EditorDecoration>() {

    override val size: Int get() = matches.size + overlays.size

    override fun get(index: Int): EditorDecoration =
        if (index < matches.size) EditorDecoration(
            EditorDecorationKind.SEARCH_MATCH,
            matches[index],
            "find"
        )
        else overlays[index - matches.size]

    fun forRange(start: Int, end: Int, draw: (TextRange, EditorDecorationKind) -> Unit) {
        var low = 0
        var high = matches.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (matches[mid].end <= start) low = mid + 1 else high = mid
        }
        while (low < matches.size && matches[low].start < end) {
            draw(matches[low++], EditorDecorationKind.SEARCH_MATCH)
        }
        for (overlay in overlays) {
            if (overlay.range.start < end && overlay.range.end > start) draw(
                overlay.range,
                overlay.kind
            )
        }
    }

}

data class EditorSearchState(
    val visible: Boolean = false,
    val replaceVisible: Boolean = false,
    val query: String = "",
    val replacement: String = "",
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
    val matches: List<TextRange> = emptyList(),
    val activeIndex: Int = -1,
) {

    val activeRange: TextRange?
        get() = matches.getOrNull(activeIndex)

    val matchCount: Int
        get() = matches.size

}
