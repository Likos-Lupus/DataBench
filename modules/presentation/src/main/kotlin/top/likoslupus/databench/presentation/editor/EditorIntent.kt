package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.editor.EditorCommand
import top.likoslupus.databench.core.editor.InsertKind
import top.likoslupus.databench.presentation.settings.EditorSettings

sealed interface EditorIntent {

    data class Command(val command: EditorCommand) : EditorIntent

    data class InsertText(
        val text: String,
        val kind: InsertKind = InsertKind.TYPING,
    ) : EditorIntent

    data class SetCaret(val offset: Int) : EditorIntent

    data class SetSelection(val anchor: Int, val caret: Int) : EditorIntent

    data class SelectWordAt(val offset: Int) : EditorIntent

    data class SelectLineAt(val offset: Int) : EditorIntent

    data class SetScroll(val line: Int, val x: Int) : EditorIntent

    data object OpenFind : EditorIntent

    data object OpenReplace : EditorIntent

    data object CloseFind : EditorIntent

    data class UpdateSearchQuery(val query: String) : EditorIntent

    data class UpdateReplacement(val replacement: String) : EditorIntent

    data object ToggleCaseSensitive : EditorIntent

    data object ToggleWholeWord : EditorIntent

    data object FindNext : EditorIntent

    data object FindPrevious : EditorIntent

    data object ReplaceCurrent : EditorIntent

    data object ReplaceAll : EditorIntent

    data class ToggleFold(val regionId: String) : EditorIntent

    data object CollapseAll : EditorIntent

    data object ExpandAll : EditorIntent

    data class SetSettings(val settings: EditorSettings) : EditorIntent

}
