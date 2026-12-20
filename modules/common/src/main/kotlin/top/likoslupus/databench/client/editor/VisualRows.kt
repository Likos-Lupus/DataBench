package top.likoslupus.databench.client.editor

import top.likoslupus.databench.core.document.LineIndex

internal data class RowPosition(val line: Int, val segment: Int = 0) : Comparable<RowPosition> {

    override fun compareTo(other: RowPosition) =
        compareValuesBy(this, other, { it.line }, { it.segment })

}

internal class VisualRows(
    val lines: FoldedLines,
    private val index: LineIndex,
    private val wrapWidth: Int?,
    private val layout: (Int) -> EditorLineLayout,
) {

    private val wrapped = HashSet<Int>()
    private val extra = HashMap<Int, Int>()

    init {
        if (wrapWidth != null && index.length <= 32_768 && lines.count <= 256) {
            for (row in 0 until lines.count) starts(lines.lineAt(row))
        }
    }

    private fun starts(line: Int): IntArray {
        val limit = wrapWidth ?: return SINGLE
        val cuts = layout(line).wrapStarts(limit)
        if (cuts.size > 1 && wrapped.add(line)) {
            var node = lines.rowOf(line) + 1
            while (node <= lines.count) {
                extra[node] = (extra[node] ?: 0) + cuts.lastIndex
                node += node and -node
            }
        }
        return cuts
    }

    private fun before(row: Int): Int {
        if (extra.isEmpty()) return row
        var count = row
        var node = row
        while (node > 0) {
            count += extra[node] ?: 0
            node -= node and -node
        }
        return count
    }

    val rowCount get() = before(lines.count)

    fun ordinal(position: RowPosition) =
        before(lines.rowOf(position.line)) + position.segment

    fun fromRow(row: Int): RowPosition {
        val target = row.coerceIn(0, rowCount - 1)
        if (extra.isEmpty()) return RowPosition(lines.lineAt(target))
        var low = 0
        var high = lines.count
        while (low + 1 < high) {
            val mid = (low + high) ushr 1
            if (before(mid) <= target) low = mid else high = mid
        }
        return position(lines.lineAt(low), target - before(low))
    }

    fun clampTop(top: RowPosition, page: Int): RowPosition {
        val last = lines.lineAt(lines.count - 1)
        val end = RowPosition(last, starts(last).lastIndex)
        val lastStart = step(end, 1 - page) ?: end
        return minOf(top, lastStart)
    }

    fun position(line: Int, segment: Int): RowPosition {
        val actual = lines.lineAt(lines.rowOf(line))
        return RowPosition(
            actual,
            if (line == actual) segment.coerceIn(starts(actual).indices) else 0
        )
    }

    fun at(offset: Int): RowPosition {
        val line = index.lineOf(offset)
        val actual = lines.lineAt(lines.rowOf(line))
        if (actual != line) return RowPosition(actual)
        val found = starts(line).binarySearch(index.columnOf(offset))
        return RowPosition(line, if (found < 0) -found - 2 else found)
    }

    fun row(position: RowPosition, top: Int): EditorRow {
        val cuts = starts(position.line)
        val line = layout(position.line)
        return EditorRow(
            position.line,
            top,
            line,
            cuts[position.segment],
            cuts.getOrNull(position.segment + 1) ?: line.logical.length,
        )
    }

    fun xOf(offset: Int): Int {
        val row = row(at(offset), 0)
        return row.layout.xOf(index.columnOf(offset)) - row.shift
    }

    fun offset(position: RowPosition, x: Int): Int {
        val row = row(position, 0)
        return index.offsetOf(position.line, row.columnAt(x))
    }

    fun step(from: RowPosition, delta: Int, clamp: Boolean = true): RowPosition? {
        if (wrapWidth == null) {
            val next = lines.rowOf(from.line) + delta
            if (!clamp && next !in 0 until lines.count) return null
            return RowPosition(lines.lineAt(next))
        }
        var line = from.line
        var segment = from.segment + delta
        while (segment < 0) {
            val previous = lines.rowOf(line) - 1
            if (previous < 0) return if (clamp) RowPosition(0) else null
            line = lines.lineAt(previous)
            segment += starts(line).size
        }
        while (segment >= starts(line).size) {
            val next = lines.rowOf(line) + 1
            if (next >= lines.count)
                return if (clamp) RowPosition(line, starts(line).lastIndex) else null
            segment -= starts(line).size
            line = lines.lineAt(next)
        }
        return RowPosition(line, segment)
    }

    fun reveal(top: RowPosition, caret: RowPosition, pageSize: Int): RowPosition {
        if (caret <= top) return caret
        val bottom = step(top, pageSize - 1) ?: return top
        return if (caret <= bottom) top else step(caret, 1 - pageSize) ?: caret
    }

    companion object {

        private val SINGLE = intArrayOf(0)

    }

}
