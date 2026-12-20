package top.likoslupus.databench.presentation.keymap

import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds

object KeymapDefaults {

    val bindings: Map<ActionId, KeyGesture> = linkedMapOf(
        ActionIds.DOCUMENTATION to chord(KeyToken.Q, ctrl = true),
        ActionIds.INLINE_FUNCTION to chord(KeyToken.N, ctrl = true, alt = true),
        ActionIds.CALL_HIERARCHY to chord(KeyToken.H, ctrl = true, alt = true),
        ActionIds.GO_TO_SYMBOL to chord(KeyToken.N, ctrl = true, alt = true, shift = true),
        ActionIds.BOOKMARKS to chord(KeyToken.F11, shift = true),
        ActionIds.NAVIGATION_SEARCH_EVERYWHERE to doubleTap(KeyToken.SHIFT),
        ActionIds.NAVIGATION_FIND_ACTION to chord(KeyToken.A, ctrl = true, shift = true),
        ActionIds.NAVIGATION_GO_TO_FILE to chord(KeyToken.N, ctrl = true, shift = true),
        ActionIds.NAVIGATION_RECENT_FILES to chord(KeyToken.E, ctrl = true),
        ActionIds.NAVIGATION_BACK to chord(KeyToken.LEFT, ctrl = true, alt = true),
        ActionIds.NAVIGATION_FORWARD to chord(KeyToken.RIGHT, ctrl = true, alt = true),
        ActionIds.NAVIGATION_SHOW_USAGES to chord(KeyToken.F7, ctrl = true, alt = true),
        ActionIds.NAVIGATION_GO_TO_DEFINITION to chord(KeyToken.B, ctrl = true),
        ActionIds.NAVIGATION_FIND_USAGES to chord(KeyToken.F7, alt = true),
        ActionIds.NAVIGATION_NEXT_PROBLEM to chord(KeyToken.F2),
        ActionIds.NAVIGATION_PREVIOUS_PROBLEM to chord(KeyToken.F2, shift = true),

        ActionIds.TOOLWINDOW_PROJECT to chord(KeyToken.DIGIT_1, alt = true),
        ActionIds.TOOLWINDOW_STRUCTURE to chord(KeyToken.DIGIT_2, alt = true),
        ActionIds.TOOLWINDOW_DATAPACK to chord(KeyToken.DIGIT_3, alt = true),
        ActionIds.TOOLWINDOW_PROBLEMS to chord(KeyToken.DIGIT_4, alt = true),
        ActionIds.TOOLWINDOW_RUN to chord(KeyToken.DIGIT_5, alt = true),
        ActionIds.CONSOLE to chord(KeyToken.DIGIT_6, alt = true),
        ActionIds.TOOLWINDOW_SEARCH_RESULTS to chord(KeyToken.DIGIT_7, alt = true),

        ActionIds.FILE_SAVE_ALL to chord(KeyToken.S, ctrl = true),
        ActionIds.FILE_RENAME to chord(KeyToken.F6, shift = true),
        ActionIds.TAB_CLOSE to chord(KeyToken.F4, ctrl = true),
        ActionIds.TAB_CLOSE_ALL to chord(KeyToken.F4, ctrl = true, shift = true),
        ActionIds.EXTEND_SELECTION to chord(KeyToken.W, ctrl = true),
        ActionIds.SHRINK_SELECTION to chord(KeyToken.W, ctrl = true, shift = true),
        ActionIds.SURROUND to chord(KeyToken.T, ctrl = true, alt = true),
        ActionIds.RECENT_LOCATIONS to chord(KeyToken.E, ctrl = true, shift = true),
        ActionIds.PREVIOUS_TAB to chord(KeyToken.LEFT, alt = true),
        ActionIds.NEXT_TAB to chord(KeyToken.RIGHT, alt = true),

        ActionIds.EDITOR_UNDO to chord(KeyToken.Z, ctrl = true),
        ActionIds.EDITOR_REDO to chord(KeyToken.Z, ctrl = true, shift = true),
        ActionIds.EDITOR_CUT to chord(KeyToken.X, ctrl = true),
        ActionIds.EDITOR_COPY to chord(KeyToken.C, ctrl = true),
        ActionIds.EDITOR_PASTE to chord(KeyToken.V, ctrl = true),
        ActionIds.EDITOR_SELECT_ALL to chord(KeyToken.A, ctrl = true),
        ActionIds.EDITOR_FIND to chord(KeyToken.F, ctrl = true),
        ActionIds.EDITOR_REPLACE to chord(KeyToken.R, ctrl = true),
        ActionIds.EDITOR_FIND_NEXT to chord(KeyToken.F3),
        ActionIds.EDITOR_FIND_PREVIOUS to chord(KeyToken.F3, shift = true),
        ActionIds.EDITOR_DELETE_LINE to chord(KeyToken.Y, ctrl = true),
        ActionIds.EDITOR_DUPLICATE to chord(KeyToken.D, ctrl = true),
        ActionIds.EDITOR_JOIN_LINES to chord(KeyToken.J, ctrl = true, shift = true),
        ActionIds.EDITOR_SELECT_NEXT_OCCURRENCE to chord(KeyToken.J, alt = true),
        ActionIds.EDITOR_CLEAR_CARETS to chord(KeyToken.J, alt = true, shift = true),
        ActionIds.EDITOR_ADD_CARET_ABOVE to doubleChord(KeyToken.UP, ctrl = true),
        ActionIds.EDITOR_ADD_CARET_BELOW to doubleChord(KeyToken.DOWN, ctrl = true),
        ActionIds.EDITOR_FOLD to chord(KeyToken.MINUS, ctrl = true),
        ActionIds.EDITOR_UNFOLD to chord(KeyToken.EQUALS, ctrl = true),
        ActionIds.EDITOR_COLLAPSE_ALL to chord(KeyToken.MINUS, ctrl = true, shift = true),
        ActionIds.EDITOR_EXPAND_ALL to chord(KeyToken.EQUALS, ctrl = true, shift = true),
        ActionIds.EDITOR_CONTEXT_ACTIONS to chord(KeyToken.ENTER, alt = true),
        ActionIds.EDITOR_COMPLETE to chord(KeyToken.SPACE, ctrl = true),
        ActionIds.EDITOR_SMART_COMPLETE to chord(KeyToken.SPACE, ctrl = true, shift = true),
        ActionIds.EDITOR_REFORMAT to chord(KeyToken.L, ctrl = true, alt = true),
        ActionIds.REFACTOR_THIS to chord(KeyToken.T, ctrl = true, alt = true, shift = true),

        ActionIds.ZOOM_RESET to chord(KeyToken.DIGIT_0, ctrl = true),
        ActionIds.VIEW_HIDE_ALL_WINDOWS to chord(KeyToken.F12, ctrl = true, shift = true),
        ActionIds.SETTINGS_OPEN to chord(KeyToken.S, ctrl = true, alt = true),
    )

    private fun chord(
        key: KeyToken,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ): KeyGesture.Chord =
        KeyGesture.Chord(
            KeyStroke(
                key,
                ctrl = ctrl,
                alt = alt,
                shift = shift
            )
        )

    private fun doubleTap(key: KeyToken): KeyGesture =
        KeyGesture.DoubleTap(key)

    private fun doubleChord(
        key: KeyToken,
        ctrl: Boolean = false,
        alt: Boolean = false,
        shift: Boolean = false,
    ): KeyGesture.DoubleChord =
        KeyGesture.DoubleChord(
            KeyStroke(
                key,
                ctrl = ctrl,
                alt = alt,
                shift = shift,
            )
        )

}
