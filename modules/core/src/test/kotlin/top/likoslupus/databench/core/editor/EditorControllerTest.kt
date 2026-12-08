package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument

class EditorControllerTest {

    private class MemoryClipboard(var text: String? = null) : Clipboard {

        override fun read(): String? =
            text

        override fun write(text: String) {
            this.text = text
        }

    }

    private fun controller(
        text: String = "",
        clipboard: MemoryClipboard = MemoryClipboard()
    ): EditorController =
        EditorController(EditorDocument(text), clipboard)

    private fun EditorController.text(): String =
        snapshot().text

    @Test
    fun thirtyTypedCharactersAreOneUndoEntry() {
        val controller = controller()
        repeat(30) { controller.insertText("a") }
        assertEquals("a".repeat(30), controller.text())
        assertTrue(controller.undo())
        assertEquals("", controller.text())
    }

    @Test
    fun fiveHundredCharacterPasteIsOneUndoEntry() {
        val clipboard = MemoryClipboard("x".repeat(500))
        val controller = controller(clipboard = clipboard)
        assertTrue(controller.dispatch(EditorCommand.Paste))
        assertEquals(500, controller.text().length)
        assertTrue(controller.undo())
        assertEquals("", controller.text())
    }

    @Test
    fun copyAndPastePreserveSelectionText() {
        val clipboard = MemoryClipboard()
        val controller = controller("abcdef", clipboard)
        controller.setSelection(1, 4)
        assertTrue(controller.dispatch(EditorCommand.Copy))
        assertEquals("bcd", clipboard.text)

        controller.setCaret(6)
        assertTrue(controller.dispatch(EditorCommand.Paste))
        assertEquals("abcdefbcd", controller.text())
        assertTrue(controller.undo())
        assertEquals("abcdef", controller.text())
    }

    @Test
    fun cutRemovesSelectionAndRestoresItOnUndo() {
        val clipboard = MemoryClipboard()
        val controller = controller("abcdef", clipboard)
        controller.setSelection(1, 4)
        assertTrue(controller.dispatch(EditorCommand.Cut))
        assertEquals("aef", controller.text())
        assertEquals("bcd", clipboard.text)
        assertTrue(controller.undo())
        assertEquals("abcdef", controller.text())
        assertEquals(1, controller.selection.start)
        assertEquals(4, controller.selection.end)
    }

    @Test
    fun backspaceAndDeleteDoNotSplitSurrogatePairs() {
        val backspaceController = controller("😀a")
        backspaceController.setCaret(2)
        assertTrue(backspaceController.dispatch(EditorCommand.Delete(DeleteMotion.BACKWARD)))
        assertEquals("a", backspaceController.text())
        assertTrue(backspaceController.undo())
        assertEquals("😀a", backspaceController.text())

        val deleteController = controller("a😀")
        deleteController.setCaret(1)
        assertTrue(deleteController.dispatch(EditorCommand.Delete(DeleteMotion.FORWARD)))
        assertEquals("a", deleteController.text())
    }

    @Test
    fun wordDeletionAndVerticalMovement() {
        val controller = controller("hello world")
        controller.setCaret(11)
        assertTrue(controller.dispatch(EditorCommand.Delete(DeleteMotion.WORD_BACKWARD)))
        assertEquals("hello ", controller.text())

        val multiline = controller("abcdef\nx")
        multiline.setCaret(4)
        assertTrue(multiline.dispatch(EditorCommand.MoveCaret(CaretMotion.DOWN)))
        assertEquals(8, multiline.selection.caret)
        assertTrue(multiline.dispatch(EditorCommand.MoveCaret(CaretMotion.UP)))
        assertEquals(4, multiline.selection.caret)
    }

    @Test
    fun horizontalCaretMovementCrossesLineEndingsWithoutLandingInsideThem() {
        val controller = controller("a\nb")
        controller.setCaret(1)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.RIGHT)))
        assertEquals(2, controller.selection.caret)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.LEFT)))
        assertEquals(1, controller.selection.caret)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.LEFT)))
        assertEquals(0, controller.selection.caret)
    }

    @Test
    fun wordAndLineSelectionExpansion() {
        val controller = controller("hello world\nnext")
        controller.selectWordAt(8)
        assertEquals(6, controller.selection.start)
        assertEquals(11, controller.selection.end)

        controller.selectLineAt(0)
        assertEquals(0, controller.selection.start)
        assertEquals(12, controller.selection.end)
    }

    @Test
    fun lineAndDocumentBoundaries() {
        val controller = controller("abc\ndef")
        controller.setCaret(5)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.LINE_START)))
        assertEquals(4, controller.selection.caret)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.LINE_END)))
        assertEquals(7, controller.selection.caret)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.DOCUMENT_START)))
        assertEquals(0, controller.selection.caret)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.DOCUMENT_END)))
        assertEquals(7, controller.selection.caret)
    }

    @Test
    fun shiftSelectionCanBeReversedAndSelectedAll() {
        val controller = controller("abcdef")
        controller.setCaret(2)
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.RIGHT, extend = true)))
        assertEquals(2, controller.selection.anchor)
        assertEquals(3, controller.selection.caret)

        assertTrue(controller.dispatch(EditorCommand.SelectAll))
        assertEquals(0, controller.selection.start)
        assertEquals(6, controller.selection.end)
    }

    @Test
    fun tabAndNewlineUseDocumentPolicy() {
        val controller = controller("a\r\nb")
        controller.setCaret(0)
        assertTrue(controller.dispatch(EditorCommand.Tab))
        assertEquals("    a\r\nb", controller.text())

        assertTrue(controller.dispatch(EditorCommand.Newline))
        assertEquals("    \r\n    a\r\nb", controller.text())
    }

    @Test
    fun pasteNormalizesLineEndings() {
        val clipboard = MemoryClipboard("a\r\nb\rc\nd")
        val controller = controller(clipboard = clipboard)
        assertTrue(controller.dispatch(EditorCommand.Paste))
        assertEquals("a\nb\nc\nd", controller.text())
        assertEquals("\n", controller.preferredEol)
    }

    @Test
    fun imeCommitIsOneUndoEntry() {
        val controller = controller()
        controller.beginImeCommit()
        controller.insertText("中", InsertKind.IME)
        controller.insertText("文", InsertKind.IME)
        controller.endImeCommit()
        assertEquals("中文", controller.text())
        assertTrue(controller.undo())
        assertEquals("", controller.text())
    }

    @Test
    fun newEditClearsRedo() {
        val controller = controller()
        controller.insertText("a")
        assertTrue(controller.undo())
        assertTrue(controller.canRedo)
        controller.insertText("b")
        assertFalse(controller.canRedo)
        assertFalse(controller.redo())
    }

    @Test
    fun resetRestoresBaselineAndClearsHistory() {
        val controller = controller("base")
        controller.setCaret(4)
        controller.insertText("!")
        assertEquals("base!", controller.text())
        controller.reset("base")
        assertEquals("base", controller.text())
        assertEquals(0, controller.selection.caret)
        assertFalse(controller.canUndo)
    }

}
