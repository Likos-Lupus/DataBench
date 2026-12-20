package top.likoslupus.databench.core.document

class LineIndex private constructor(
    private val starts: IntArray,
    private val contentEnds: IntArray,
    val length: Int,
    val preferredEol: String,
) {

    val lineCount: Int get() = starts.size

    fun lineStart(line: Int): Int {
        requireLine(line)
        return starts[line]
    }

    fun lineContentEnd(line: Int): Int {
        requireLine(line)
        return contentEnds[line]
    }

    fun lineEndIncludingEol(line: Int): Int {
        requireLine(line)
        return if (line + 1 < starts.size) starts[line + 1] else length
    }

    fun lineContentLength(line: Int): Int =
        lineContentEnd(line) - lineStart(line)

    fun lineOf(offset: Int): Int {
        val target = offset.coerceIn(0, length)
        var low = 0
        var high = starts.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (starts[middle] <= target) {
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return high.coerceAtLeast(0)
    }

    fun normalizeOffset(offset: Int): Int {
        val target = offset.coerceIn(0, length)
        val line = lineOf(target)
        val contentEnd = contentEnds[line]
        return if (target > contentEnd && target < lineEndIncludingEol(line)) contentEnd else target
    }

    fun columnOf(offset: Int): Int {
        val normalized = normalizeOffset(offset)
        return normalized - lineStart(lineOf(normalized))
    }

    fun offsetOf(line: Int, column: Int): Int {
        requireLine(line)
        val safeColumn = column.coerceIn(0, lineContentLength(line))
        return lineStart(line) + safeColumn
    }

    fun lineText(
        text: String,
        line: Int,
        includeEol: Boolean = false
    ): String {
        requireLine(line)
        val start = starts[line]
        val end = if (includeEol) lineEndIncludingEol(line) else contentEnds[line]
        return text.substring(start, end)
    }

    private fun requireLine(line: Int) {
        require(line in starts.indices) {
            "line $line outside 0..<${starts.size}"
        }
    }

    internal fun adjusted(edit: AppliedEdit): LineIndex? {
        val line = lineOf(edit.range.start)
        if (edit.range.end > contentEnds[line] ||
            '\n' in edit.insertedText || '\r' in edit.insertedText
        ) return null
        val shift = edit.insertedText.length - edit.range.length
        if (shift < 0 && lineContentLength(line) + shift == 0) return null
        if (shift == 0) return this
        val newStarts = starts.copyOf()
        val newEnds = contentEnds.copyOf()
        newEnds[line] += shift
        for (i in line + 1 until lineCount) {
            newStarts[i] += shift
            newEnds[i] += shift
        }
        return LineIndex(newStarts, newEnds, length + shift, preferredEol)
    }

    companion object {

        fun of(text: String): LineIndex {
            var starts = IntArray((text.length / 40 + 1).coerceAtMost(65536))
            var ends = IntArray(starts.size)
            var cr = text.indexOf('\r')
            var lf = text.indexOf('\n')
            val eol = when {
                cr < 0 || lf in 0 until cr -> LineEndings.LF
                lf == cr + 1 -> LineEndings.CRLF
                else -> LineEndings.CR
            }
            var line = 0
            while (cr >= 0 || lf >= 0) {
                val end = if (lf < 0 || cr >= 0 && cr < lf) cr else lf
                val next = if (end == cr && lf == cr + 1) end + 2 else end + 1
                ends[line++] = end
                if (line == starts.size) {
                    starts = starts.copyOf(line * 2)
                    ends = ends.copyOf(line * 2)
                }
                starts[line] = next
                if (cr == end) cr = text.indexOf('\r', next)
                if (lf in 0 until next) lf = text.indexOf('\n', next)
            }
            ends[line] = text.length
            return LineIndex(
                starts.copyOf(line + 1),
                ends.copyOf(line + 1),
                text.length,
                eol
            )
        }

    }

}
