package top.likoslupus.databench.core.document

class EditorDocument(
    initialText: String = "",
    val id: DocumentId = DocumentId.random(),
) {

    private val buffer = GapBuffer()

    var version: Long = 0L
        private set

    var preferredEol: String = LineEndings.detect(initialText)
        private set

    private var cachedSnapshot: DocumentSnapshot? = null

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

    fun replace(range: TextRange, text: String): AppliedEdit {
        require(range.end <= buffer.length) {
            "range $range outside document length ${buffer.length}"
        }
        val removed = buffer.substring(range.start, range.end)
        buffer.replace(range.start, range.end, text)
        version++
        cachedSnapshot = null
        return AppliedEdit(
            range = range,
            removedText = removed,
            insertedText = text
        )
    }

    fun insert(offset: Int, text: String): AppliedEdit =
        replace(TextRange.caret(offset), text)

    fun delete(range: TextRange): AppliedEdit =
        replace(range, "")

    fun reset(text: String) {
        buffer.clear()
        buffer.insert(0, text)
        version++
        cachedSnapshot = null
        preferredEol = LineEndings.detect(text)
    }

}
