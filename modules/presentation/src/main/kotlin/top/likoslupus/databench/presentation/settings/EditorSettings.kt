package top.likoslupus.databench.presentation.settings

import top.likoslupus.databench.core.editor.EditorOptions
import top.likoslupus.databench.core.editor.IndentationMode

enum class WhitespaceDisplay {

    NONE,
    TRAILING,
    ALL,

}

data class EditorSettings(
    val tabWidth: Int = 4,
    val indentationMode: IndentationMode = IndentationMode.SPACES,
    val showLineNumbers: Boolean = true,
    val highlightCurrentLine: Boolean = true,
    val whitespace: WhitespaceDisplay = WhitespaceDisplay.NONE,
    val autoPair: Boolean = true,
) {

    fun normalized(): EditorSettings =
        copy(tabWidth = tabWidth.coerceIn(1, 8))

    fun toEditorOptions(): EditorOptions =
        EditorOptions(
            tabWidth = normalized().tabWidth,
            indentationMode = indentationMode,
            autoPair = autoPair,
        )

}
