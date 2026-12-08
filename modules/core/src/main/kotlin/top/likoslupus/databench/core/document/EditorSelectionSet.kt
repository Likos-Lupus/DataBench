package top.likoslupus.databench.core.document

@JvmInline
value class CaretId(val value: Long) {

    init {
        require(value > 0) { "CaretId must be positive" }
    }

}

data class CaretSelection(
    val id: CaretId,
    val anchor: Int,
    val caret: Int,
) {

    init {
        require(anchor >= 0) { "anchor must not be negative" }
        require(caret >= 0) { "caret must not be negative" }
    }

    val start: Int
        get() = minOf(anchor, caret)
    val end: Int
        get() = maxOf(anchor, caret)
    val isReversed: Boolean
        get() = caret < anchor
    val isEmpty: Boolean
        get() = anchor == caret

    fun normalizedRange(): TextRange = TextRange(start, end)

    fun clamp(maxLength: Int): CaretSelection =
        copy(
            anchor = anchor.coerceIn(0, maxLength),
            caret = caret.coerceIn(0, maxLength),
        )

    fun withCaret(newCaret: Int, extend: Boolean): CaretSelection =
        when {
            extend -> copy(caret = newCaret)
            else -> copy(anchor = newCaret, caret = newCaret)
        }

}

/**
 * Immutable multi-caret state for one editor view.
 *
 * Every caret has a stable identity. Exactly one caret is primary. Offsets are UTF-16 document
 * offsets and may temporarily be normalized by [EditorController]; callers must not construct
 * duplicate ids.
 */
data class EditorSelectionSet(
    val selections: List<CaretSelection>,
    val primaryCaretId: CaretId,
) {

    init {
        require(selections.isNotEmpty()) {
            "at least one caret is required"
        }
        require(selections.map { it.id }.distinct().size == selections.size) {
            "caret ids must be unique"
        }
        require(selections.any { it.id == primaryCaretId }) {
            "primary caret must exist in the selection set"
        }
    }

    val primary: CaretSelection
        get() = selections.first { it.id == primaryCaretId }

    val primarySelection: Selection
        get() = Selection(primary.anchor, primary.caret)

    val isEmpty: Boolean
        get() = selections.all { it.isEmpty }

    val totalSelectionLength: Int
        get() = selections.sumOf { it.normalizedRange().length }

    fun clamp(maxLength: Int): EditorSelectionSet =
        copy(selections = selections.map { it.clamp(maxLength) })

    fun mapOffsets(mapper: (Int) -> Int): EditorSelectionSet =
        copy(
            selections = selections.map {
                it.copy(anchor = mapper(it.anchor), caret = mapper(it.caret))
            }
        )

    fun withPrimary(caret: Int, extend: Boolean): EditorSelectionSet =
        copy(
            selections = selections.map {
                if (it.id == primaryCaretId) it.withCaret(caret, extend) else it
            }
        )

    fun add(selection: CaretSelection): EditorSelectionSet =
        when {
            selections.any { it.id == selection.id } -> this
            else -> copy(selections = selections + selection)
        }

    fun withoutSecondaryCarets(): EditorSelectionSet =
        copy(selections = listOf(primary))

    companion object {

        fun single(
            selection: Selection,
            id: CaretId = CaretId(1),
        ): EditorSelectionSet =
            EditorSelectionSet(
                selections = listOf(CaretSelection(id, selection.anchor, selection.caret)),
                primaryCaretId = id,
            )

    }

}
