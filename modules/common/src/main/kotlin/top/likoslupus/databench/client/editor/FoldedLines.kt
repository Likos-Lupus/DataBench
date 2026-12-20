package top.likoslupus.databench.client.editor

import top.likoslupus.databench.presentation.editor.EditorFoldingState

internal class FoldedLines(val lineCount: Int, val folding: EditorFoldingState) {

    val regions = folding.regions.associateBy { it.startLine }
    private val lines: IntArray? = if (folding.collapsed.isEmpty()) null else {
        val visible = IntArray(lineCount)
        var line = 0
        var row = 0
        while (line < lineCount) {
            visible[row++] = line
            val region = regions[line]
            line = if (region != null && region.id in folding.collapsed)
                maxOf(line, region.endLine) + 1
            else line + 1
        }
        visible.copyOf(row)
    }

    val count = lines?.size ?: lineCount

    fun rowOf(line: Int): Int {
        val position = line.coerceIn(0, (lineCount - 1).coerceAtLeast(0))
        val result = lines?.binarySearch(position) ?: return position
        return if (result >= 0) result else -result - 2
    }

    fun lineAt(row: Int): Int {
        val position = row.coerceIn(0, (count - 1).coerceAtLeast(0))
        return lines?.getOrNull(position) ?: position
    }

}
