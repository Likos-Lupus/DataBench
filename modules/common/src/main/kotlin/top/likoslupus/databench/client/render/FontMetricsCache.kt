package top.likoslupus.databench.client.render

import net.minecraft.client.gui.Font

class FontMetricsCache(
    private val font: Font,
) {

    private val codePointWidths = HashMap<Int, Int>()
    private val stringWidths = HashMap<String, Int>()

    val lineHeight: Int get() = font.lineHeight

    fun width(codePoint: Int): Int =
        codePointWidths.getOrPut(codePoint) {
            font.width(String(Character.toChars(codePoint)))
        }

    fun width(text: String): Int {
        if (text.isEmpty()) return 0
        return stringWidths.getOrPut(text) { font.width(text) }
    }

    fun prefixWidths(text: String): IntArray {
        val widths = IntArray(text.length + 1)
        var index = 0
        var accumulated = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val charCount = Character.charCount(codePoint)
            for (offset in index until index + charCount) {
                widths[offset] = accumulated
            }
            accumulated += width(codePoint)
            index += charCount
        }
        widths[text.length] = accumulated
        return widths
    }

    fun offsetAt(text: String, x: Int): Int {
        if (text.isEmpty() || x <= 0)
            return 0

        val widths = prefixWidths(text)
        if (x >= widths.last())
            return text.length

        var low = 0
        var high = widths.lastIndex
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (widths[middle] < x) {
                low = middle + 1
            } else {
                high = middle - 1
            }
        }

        var result = low.coerceIn(0, text.length)
        while (
            result > 0 &&
            result < text.length &&
            Character.isLowSurrogate(text[result]) &&
            Character.isHighSurrogate(text[result - 1])
        ) {
            result--
        }
        return result
    }

    fun clearTextWidths() {
        stringWidths.clear()
    }

}
