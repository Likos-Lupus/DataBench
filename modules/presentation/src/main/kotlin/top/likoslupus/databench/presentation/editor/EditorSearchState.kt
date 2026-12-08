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
