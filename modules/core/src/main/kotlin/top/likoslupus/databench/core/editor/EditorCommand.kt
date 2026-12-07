package top.likoslupus.databench.core.editor

enum class CaretMotion {

    LEFT,
    RIGHT,
    WORD_LEFT,
    WORD_RIGHT,
    UP,
    DOWN,
    LINE_START,
    LINE_END,
    DOCUMENT_START,
    DOCUMENT_END,
    PAGE_UP,
    PAGE_DOWN,

}

enum class DeleteMotion {

    BACKWARD,
    FORWARD,
    WORD_BACKWARD,
    WORD_FORWARD,

}

sealed interface EditorCommand {

    data class MoveCaret(
        val motion: CaretMotion,
        val extend: Boolean = false,
    ) : EditorCommand

    data class Delete(
        val motion: DeleteMotion,
    ) : EditorCommand

    data object Newline : EditorCommand

    data object Tab : EditorCommand

    data object SelectAll : EditorCommand

    data object Copy : EditorCommand

    data object Cut : EditorCommand

    data object Paste : EditorCommand

    data object Undo : EditorCommand

    data object Redo : EditorCommand

}

val EditorCommand.mutatesDocument: Boolean
    get() = when (this) {
        is EditorCommand.MoveCaret,
        EditorCommand.Copy,
        EditorCommand.SelectAll,
            -> false

        is EditorCommand.Delete,
        EditorCommand.Newline,
        EditorCommand.Tab,
        EditorCommand.Cut,
        EditorCommand.Paste,
        EditorCommand.Undo,
        EditorCommand.Redo,
            -> true
    }
