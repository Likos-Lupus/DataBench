package top.likoslupus.databench.core.document

data class DocumentSnapshot(
    val version: Long,
    val text: String,
) {

    init {
        require(version >= 0) { "version must not be negative" }
    }

    val length: Int get() = text.length

}
