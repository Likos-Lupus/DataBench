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

    data class SmartHome(val extend: Boolean = false) : EditorCommand

    data class SmartEnd(val extend: Boolean = false) : EditorCommand

    data object DeleteLine : EditorCommand

    data object DuplicateLineOrSelection : EditorCommand

    data object JoinLines : EditorCommand

    data object IndentSelection : EditorCommand

    data object UnindentSelection : EditorCommand

    data object Newline : EditorCommand

    data object Tab : EditorCommand

    data object AddCaretAbove : EditorCommand

    data object AddCaretBelow : EditorCommand

    data object SelectNextOccurrence : EditorCommand

    data object ClearSecondaryCarets : EditorCommand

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
        is EditorCommand.SmartHome,
        is EditorCommand.SmartEnd,
        EditorCommand.AddCaretAbove,
        EditorCommand.AddCaretBelow,
        EditorCommand.SelectNextOccurrence,
        EditorCommand.ClearSecondaryCarets,
        EditorCommand.Copy,
        EditorCommand.SelectAll,
            -> false

        is EditorCommand.Delete,
        EditorCommand.DeleteLine,
        EditorCommand.DuplicateLineOrSelection,
        EditorCommand.JoinLines,
        EditorCommand.IndentSelection,
        EditorCommand.UnindentSelection,
        EditorCommand.Newline,
        EditorCommand.Tab,
        EditorCommand.Cut,
        EditorCommand.Paste,
        EditorCommand.Undo,
        EditorCommand.Redo,
            -> true
    }
