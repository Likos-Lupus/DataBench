package top.likoslupus.databench.core.document

data class TextRange(
    val start: Int,
    val end: Int,
) : Comparable<TextRange> {

    init {
        require(start >= 0) { "start must not be negative" }
        require(end >= start) { "end must not precede start" }
    }

    val length: Int get() = end - start
    val isEmpty: Boolean get() = start == end

    operator fun contains(offset: Int): Boolean =
        offset in start until end

    fun clamp(maxLength: Int): TextRange {
        val clampedStart = start.coerceIn(0, maxLength)
        val clampedEnd = end.coerceIn(clampedStart, maxLength)
        return TextRange(clampedStart, clampedEnd)
    }

    override fun compareTo(other: TextRange): Int =
        compareValuesBy(this, other, { it.start }, { it.end })

    companion object {

        fun caret(offset: Int): TextRange =
            TextRange(offset, offset)

        fun empty(offset: Int): TextRange =
            caret(offset)

    }

}
