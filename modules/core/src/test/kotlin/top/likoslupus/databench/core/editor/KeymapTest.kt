package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class KeymapTest {

    private val keymap = Keymap.default()

    @Test
    fun arrowsAndShiftSelection() {
        assertEquals(
            EditorCommand.MoveCaret(CaretMotion.LEFT),
            keymap.commandFor(EditorKey.LEFT, ctrl = false, shift = false, alt = false),
        )
        assertEquals(
            EditorCommand.MoveCaret(CaretMotion.RIGHT, extend = true),
            keymap.commandFor(EditorKey.RIGHT, ctrl = false, shift = true, alt = false),
        )
        assertEquals(
            EditorCommand.MoveCaret(CaretMotion.WORD_LEFT),
            keymap.commandFor(EditorKey.LEFT, ctrl = true, shift = false, alt = false),
        )
        assertEquals(
            EditorCommand.MoveCaret(CaretMotion.WORD_RIGHT, extend = true),
            keymap.commandFor(EditorKey.RIGHT, ctrl = true, shift = true, alt = false),
        )
    }

    @Test
    fun editingShortcuts() {
        assertEquals(
            EditorCommand.Delete(DeleteMotion.WORD_BACKWARD),
            keymap.commandFor(EditorKey.BACKSPACE, ctrl = true, shift = false, alt = false),
        )
        assertEquals(
            EditorCommand.SelectAll,
            keymap.commandFor(EditorKey.A, ctrl = true, shift = false, alt = false),
        )
        assertEquals(
            EditorCommand.Undo,
            keymap.commandFor(EditorKey.Z, ctrl = true, shift = false, alt = false),
        )
        assertEquals(
            EditorCommand.Redo,
            keymap.commandFor(EditorKey.Z, ctrl = true, shift = true, alt = false),
        )
        assertEquals(
            EditorCommand.Redo,
            keymap.commandFor(EditorKey.Y, ctrl = true, shift = false, alt = false),
        )
    }

}
