package top.likoslupus.databench.core.document

data class DocumentChange(val start: Int, val oldEnd: Int, val newEnd: Int)

class EditorDocument(
    initialText: String = "",
    val id: DocumentId = DocumentId.random(),
) {

    private val buffer = GapBuffer()

    var version: Long = 0L
        private set

    var preferredEol: String = LineEndings.detect(initialText)
        private set

    private var cachedSnapshot: DocumentSnapshot? = DocumentSnapshot(0, initialText)
    private var lines: LineIndex? = null

    var lastChange: DocumentChange? = null
        private set

    init {
        buffer.insert(0, initialText)
    }

    val length: Int get() = buffer.length

    fun snapshot(): DocumentSnapshot {
        cachedSnapshot?.let {
            if (it.version == version)
                return it
        }
        return DocumentSnapshot(version, buffer.snapshot()).also { cachedSnapshot = it }
    }

    fun lineIndex(): LineIndex =
        lines ?: LineIndex.of(snapshot().text).also { lines = it }

    private fun changed(edit: AppliedEdit?) {
        version++
        cachedSnapshot = null
        lines = if (edit == null) null else lines?.adjusted(edit)
        lastChange = edit?.let {
            DocumentChange(it.range.start, it.range.end, it.range.start + it.insertedText.length)
        }
    }

    fun replace(range: TextRange, text: String): AppliedEdit {
        val edit = applyOne(range, text)
        changed(edit)
        return edit
    }

    /**
     * Applies a non-overlapping batch expressed in one pre-edit coordinate space.
     *
     * The batch becomes one document version. Edits are applied in descending start-offset order
     * so ranges remain valid. The returned list preserves that deterministic application order.
     */
    fun apply(edits: List<TextEdit>): List<AppliedEdit> {
        if (edits.isEmpty()) return emptyList()
        val sorted = edits.sortedWith(
            compareByDescending<TextEdit> { it.range.start }
                    .thenByDescending { it.range.end }
        )
        var previousStart = Int.MAX_VALUE
        sorted.forEach { edit ->
            require(edit.range.end <= buffer.length) {
                "range ${edit.range} outside document length ${buffer.length}"
            }
            require(edit.range.end <= previousStart) {
                "batch edits must not overlap"
            }
            previousStart = edit.range.start
        }
        val applied = sorted.map { edit ->
            applyOne(edit.range, edit.text)
        }
        changed(applied.singleOrNull())
        return applied
    }

    /**
     * Applies edits whose ranges are already expressed in the coordinate space produced by the
     * preceding edit in the list. Used for undo/redo replay, which must preserve the recorded
     * application order. The whole sequence still publishes one document version.
     */
    fun applySequential(edits: List<TextEdit>): List<AppliedEdit> {
        if (edits.isEmpty()) return emptyList()
        val applied = edits.map { edit ->
            require(edit.range.end <= buffer.length) {
                "range ${edit.range} outside document length ${buffer.length}"
            }
            applyOne(edit.range, edit.text)
        }
        changed(applied.singleOrNull())
        return applied
    }

    fun insert(offset: Int, text: String): AppliedEdit =
        replace(TextRange.caret(offset), text)

    fun delete(range: TextRange): AppliedEdit =
        replace(range, "")

    fun reset(text: String) {
        buffer.clear()
        buffer.insert(0, text)
        changed(null)
        cachedSnapshot = DocumentSnapshot(version, text)
        preferredEol = LineEndings.detect(text)
    }

    private fun applyOne(range: TextRange, text: String): AppliedEdit {
        require(range.end <= buffer.length) {
            "range $range outside document length ${buffer.length}"
        }
        val removed = buffer.substring(range.start, range.end)
        buffer.replace(range.start, range.end, text)
        return AppliedEdit(
            range = range,
            removedText = removed,
            insertedText = text
        )
    }

}
