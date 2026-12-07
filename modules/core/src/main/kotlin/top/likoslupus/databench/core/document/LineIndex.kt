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

    companion object {

        fun of(text: String): LineIndex {
            val starts = ArrayList<Int>()
            val contentEnds = ArrayList<Int>()
            starts += 0
            var index = 0
            while (index < text.length) {
                when (text[index]) {
                    '\r' -> {
                        contentEnds += index
                        index += if (index + 1 < text.length && text[index + 1] == '\n') 2 else 1
                        starts += index
                    }

                    '\n' -> {
                        contentEnds += index
                        index++
                        starts += index
                    }

                    else -> index++
                }
            }
            contentEnds += text.length
            return LineIndex(
                starts = starts.toIntArray(),
                contentEnds = contentEnds.toIntArray(),
                length = text.length,
                preferredEol = LineEndings.detect(text),
            )
        }

    }

}
