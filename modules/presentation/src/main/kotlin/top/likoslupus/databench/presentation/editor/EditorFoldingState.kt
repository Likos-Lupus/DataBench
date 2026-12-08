package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.TextRange

data class FoldRegion(
    val id: String,
    val range: TextRange,
    val startLine: Int,
    val endLine: Int,
    val placeholder: String = "…",
)

data class EditorFoldingState(
    val regions: List<FoldRegion> = emptyList(),
    val collapsed: Set<String> = emptySet(),
) {

    fun regionAtLine(line: Int): FoldRegion? =
        regions.firstOrNull { it.startLine == line }

    fun regionContaining(offset: Int): FoldRegion? =
        regions.firstOrNull { offset in it.range.start..it.range.end }

    fun pruned(): EditorFoldingState {
        val ids = regions.map { it.id }.toSet()
        return copy(collapsed = collapsed.filter { it in ids }.toSet())
    }

}
