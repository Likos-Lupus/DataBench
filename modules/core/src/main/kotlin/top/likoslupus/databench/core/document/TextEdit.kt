package top.likoslupus.databench.core.document

data class TextEdit(
    val range: TextRange,
    val text: String,
)

data class AppliedEdit(
    val range: TextRange,
    val removedText: String,
    val insertedText: String,
) {

    init {
        require(removedText.length == range.length) {
            "removedText length must match the edited range"
        }
    }

    fun inverse(): AppliedEdit = AppliedEdit(
        range = TextRange(range.start, range.start + insertedText.length),
        removedText = insertedText,
        insertedText = removedText,
    )

}
