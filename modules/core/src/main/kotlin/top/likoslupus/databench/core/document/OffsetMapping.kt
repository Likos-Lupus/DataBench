package top.likoslupus.databench.core.document

/**
 * Maps offsets through a batch that was expressed in pre-edit coordinates.
 *
 * Edits may be supplied in application order (descending start offset); this object sorts a copy
 * by ascending start offset internally. [mapOffset] keeps an offset at an insertion point before
 * the inserted text; [mapOffsetAfterInsertions] moves a caret that sat at a line start after an
 * indentation insertion.
 */
object OffsetMapping {

    fun mapOffset(offset: Int, edits: List<AppliedEdit>): Int {
        val sorted = edits.sortedBy { it.range.start }
        var result = offset
        for (edit in sorted) {
            if (offset < edit.range.start) break
            when {
                offset >= edit.range.end ->
                    result += edit.insertedText.length - edit.removedText.length

                offset > edit.range.start ->
                    result = edit.range.start + edit.insertedText.length
            }
        }
        return result.coerceAtLeast(0)
    }

    fun mapOffsetAfterInsertions(offset: Int, edits: List<AppliedEdit>): Int {
        val sorted = edits.sortedBy { it.range.start }
        var result = offset
        for (edit in sorted) {
            if (offset < edit.range.start) break
            val delta = edit.insertedText.length - edit.removedText.length
            result += delta
        }
        return result.coerceAtLeast(0)
    }

    fun mapSelection(selection: CaretSelection, edits: List<AppliedEdit>): CaretSelection =
        selection.copy(
            anchor = mapOffset(selection.anchor, edits),
            caret = mapOffset(selection.caret, edits),
        )

    fun mapSelectionAfterInsertions(
        selection: CaretSelection,
        edits: List<AppliedEdit>,
    ): CaretSelection =
        selection.copy(
            anchor = mapOffsetAfterInsertions(selection.anchor, edits),
            caret = mapOffsetAfterInsertions(selection.caret, edits),
        )

}
