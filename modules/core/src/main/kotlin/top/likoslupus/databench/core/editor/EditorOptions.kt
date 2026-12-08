package top.likoslupus.databench.core.editor

enum class IndentationMode {

    SPACES,
    TABS,

}

data class EditorOptions(
    val tabWidth: Int = 4,
    val indentationMode: IndentationMode = IndentationMode.SPACES,
    val autoPair: Boolean = true,
) {

    val normalized: EditorOptions
        get() = copy(tabWidth = tabWidth.coerceIn(1, 8))

    val indentUnit: String
        get() = when (indentationMode) {
            IndentationMode.SPACES -> " ".repeat(normalized.tabWidth)
            IndentationMode.TABS -> "\t"
        }

}
