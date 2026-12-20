package top.likoslupus.databench.client.editor

import top.likoslupus.databench.client.render.FontMetricsCache
import kotlin.math.ceil

data class EditorLineLayout(
    val logical: String,
    val display: String,
    val logicalToDisplay: IntArray,
    val xAtLogical: IntArray,
) {

    val width: Int
        get() = xAtLogical.lastOrNull() ?: 0

    internal val lastContent by lazy { logical.indexOfLast { !it.isWhitespace() } }
    internal var version = -1L
    internal val weight
        get() = 128L +
                6L * logical.length +
                4L * logicalToDisplay.size +
                if (display == logical) 0 else 2L * display.length

    private var cachedWidth = -1
    private var wrappedAtWords = false
    private var cuts = intArrayOf(0)

    internal fun wrapStarts(available: Int, atWords: Boolean = false): IntArray {
        val limit = available.coerceAtLeast(1)
        if (limit == cachedWidth && wrappedAtWords == atWords) return cuts
        cachedWidth = limit
        wrappedAtWords = atWords
        if (width <= limit) {
            cuts = intArrayOf(0)
            return cuts
        }
        val rows = ArrayList<Int>()
        rows += 0
        var start = 0
        var word = 0
        var column = 0
        while (column < logical.length) {
            val next = column + Character.charCount(logical.codePointAt(column))
            if (column > start && xOf(next) - xOf(start) > limit) {
                start =
                    if (atWords && word > start && xOf(next) - xOf(word) <= limit) word else column
                rows += start
            }
            if (atWords && logical[column].isWhitespace()) word = next
            column = next
        }
        cuts = rows.toIntArray()
        return cuts
    }

    fun xOf(logicalOffset: Int): Int =
        xAtLogical[logicalOffset.coerceIn(0, logical.length)]

    fun displayOf(start: Int, end: Int): String {
        val safeStart = start.coerceIn(0, logical.length)
        val safeEnd = end.coerceIn(safeStart, logical.length)
        if (logicalToDisplay.isEmpty()) return logical.substring(safeStart, safeEnd)
        val from = logicalToDisplay[safeStart]
        val to = logicalToDisplay[safeEnd]
        return if (from >= to) "" else display.substring(from, to)
    }

    companion object {

        fun build(
            lineText: String,
            tabWidth: Int,
            spaceWidth: Int,
            widthOf: (Int) -> Int,
        ): EditorLineLayout {
            if ('\t' !in lineText) {
                val positions = IntArray(lineText.length + 1)
                var offset = 0
                var width = 0
                while (offset < lineText.length) {
                    val cp = lineText.codePointAt(offset)
                    if (Character.isSupplementaryCodePoint(cp)) positions[++offset] = width
                    width += widthOf(cp)
                    positions[++offset] = width
                }
                return EditorLineLayout(
                    lineText,
                    lineText,
                    IntArray(0),
                    positions
                )
            }
            val display = StringBuilder(lineText.length + 8)
            val logicalToDisplay = IntArray(lineText.length + 1)
            val xAtLogical = IntArray(lineText.length + 1)
            val tabPixels = (tabWidth.coerceIn(1, 8) * spaceWidth).coerceAtLeast(1)
            var x = 0
            var index = 0
            while (index < lineText.length) {
                logicalToDisplay[index] = display.length
                xAtLogical[index] = x
                val codePoint = lineText.codePointAt(index)
                val charCount = Character.charCount(codePoint)
                if (codePoint == '\t'.code) {
                    val advance = tabPixels - (x % tabPixels)
                    val spaces = ceil(advance.toDouble() / spaceWidth).toInt().coerceAtLeast(1)
                    repeat(spaces) { display.append(' ') }
                    x += spaces * spaceWidth
                    logicalToDisplay[index + 1] = display.length
                    xAtLogical[index + 1] = x
                } else {
                    display.appendCodePoint(codePoint)
                    x += widthOf(codePoint)
                    for (interior in index + 1 until index + charCount) {
                        xAtLogical[interior] = xAtLogical[index]
                        logicalToDisplay[interior] = display.length
                    }
                    logicalToDisplay[index + charCount] = display.length
                    xAtLogical[index + charCount] = x
                }
                index += charCount
            }
            logicalToDisplay[lineText.length] = display.length
            xAtLogical[lineText.length] = x
            return EditorLineLayout(
                logical = lineText,
                display = display.toString(),
                logicalToDisplay = logicalToDisplay,
                xAtLogical = xAtLogical,
            )
        }

    }

    fun offsetAtX(x: Int): Int {
        if (logical.isEmpty() || x <= 0) return 0
        if (x >= width) return logical.length
        var low = 0
        var high = logical.length
        while (low < high) {
            val middle = (low + high) ushr 1
            if (xAtLogical[middle] <= x) low = middle + 1 else high = middle
        }
        var result = (low - 1).coerceIn(0, logical.length)
        if (result < logical.length) {
            val left = xAtLogical[result]
            val right = xAtLogical[result + 1]
            if (x - left > right - x) result++
        }
        while (
            result > 0 &&
            result < logical.length &&
            Character.isLowSurrogate(logical[result]) &&
            Character.isHighSurrogate(logical[result - 1])
        ) {
            result--
        }
        return result
    }

}

/**
 * Font-aware line layout. Tabs expand to configured tab stops; everything else is measured by the
 * same font metrics used for drawing, hit testing, selection and carets.
 */
class EditorLayoutEngine(
    private val metrics: FontMetricsCache,
) {

    private val layouts = LinkedHashMap<LineKey, EditorLineLayout>(64, 0.75f, true)
    private var weight = 0L

    val spaceWidth: Int = metrics.width(' '.code).coerceAtLeast(1)

    fun layout(
        version: Long,
        line: Int,
        lineText: String,
        tabWidth: Int,
    ): EditorLineLayout {
        return layout(version, line, tabWidth) { lineText }
    }

    internal fun layout(
        version: Long,
        line: Int,
        tabWidth: Int,
        source: () -> String
    ): EditorLineLayout {
        val key = LineKey(line, tabWidth.coerceIn(1, 8))
        val previous = layouts[key]
        if (previous?.version == version) return previous
        val text = source()
        if (previous != null && previous.logical == text) {
            previous.version = version
            return previous
        }
        val layout = build(text, key.tabWidth)
        layout.version = version
        weight += layout.weight - (previous?.weight ?: 0)
        layouts[key] = layout
        if (weight > MAX_BYTES || layouts.size > MAX_LAYOUTS) {
            val iterator = layouts.values.iterator()
            while (layouts.size > 1 && (weight > MAX_BYTES || layouts.size > MAX_LAYOUTS)) {
                weight -= iterator.next().weight
                iterator.remove()
            }
        }
        return layout
    }

    fun clear() {
        layouts.clear()
        weight = 0L
    }

    private fun build(lineText: String, tabWidth: Int): EditorLineLayout =
        EditorLineLayout.build(lineText, tabWidth, spaceWidth) { metrics.width(it) }

    private data class LineKey(
        val line: Int,
        val tabWidth: Int,
    )

    private companion object {

        const val MAX_LAYOUTS = 1024
        const val MAX_BYTES = 8L * 1024 * 1024

    }

}
