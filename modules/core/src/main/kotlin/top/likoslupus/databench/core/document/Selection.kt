package top.likoslupus.databench.core.document

data class Selection(
    val anchor: Int,
    val caret: Int,
) {

    init {
        require(anchor >= 0) { "anchor must not be negative" }
        require(caret >= 0) { "caret must not be negative" }
    }

    val start: Int get() = minOf(anchor, caret)
    val end: Int get() = maxOf(anchor, caret)
    val isReversed: Boolean get() = caret < anchor
    val isEmpty: Boolean get() = anchor == caret

    fun normalizedRange(): TextRange = TextRange(start, end)

    fun clamp(maxLength: Int): Selection = Selection(
        anchor = anchor.coerceIn(0, maxLength),
        caret = caret.coerceIn(0, maxLength),
    )

    fun withCaret(newCaret: Int, extend: Boolean): Selection =
        if (extend) {
            copy(caret = newCaret)
        } else {
            Selection(newCaret, newCaret)
        }

}
