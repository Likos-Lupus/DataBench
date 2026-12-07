package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class UndoManagerTest {

    @Test
    fun groupedTypingIsOneUndoEntry() {
        val document = EditorDocument("")
        val undo = UndoManager()
        val before = Selection(0, 0)

        undo.begin(before, "typing")
        repeat(30) { index ->
            val offset = document.length
            val edit = document.replace(TextRange.caret(offset), "a")
            undo.add(edit, Selection(index + 1, index + 1))
        }
        undo.end(Selection(30, 30))

        assertEquals(
            30,
            document.length
        )
        val entry = undo.undo()!!
        assertEquals(
            30,
            entry.edits.size
        )
        assertEquals(
            before,
            entry.selectionBefore
        )
        assertEquals(
            Selection(30, 30),
            entry.selectionAfter
        )

        entry.edits.asReversed().forEach { edit ->
            val inverse = edit.inverse()
            document.replace(inverse.range, inverse.insertedText)
        }
        assertEquals(0, document.length)
    }

    @Test
    fun singlePasteIsOneUndoEntry() {
        val document = EditorDocument("")
        val undo = UndoManager()
        val paste = "x".repeat(500)
        val edit = document.replace(TextRange.caret(0), paste)
        undo.record(
            edit,
            Selection(0, 0),
            Selection(500, 500)
        )

        val entry = undo.undo()!!
        assertEquals(1, entry.edits.size)
        assertEquals(500, document.length)
    }

    @Test
    fun newEditClearsRedo() {
        val document = EditorDocument("")
        val undo = UndoManager()
        val first = document.replace(TextRange.caret(0), "a")
        undo.record(
            first,
            Selection(0, 0),
            Selection(1, 1)
        )
        assertFalse(undo.canRedo)
        assertNotNull(undo.undo())
        assertTrue(undo.canRedo)

        val second = document.replace(TextRange.caret(document.length), "b")
        undo.record(
            second,
            Selection(1, 1),
            Selection(2, 2)
        )
        assertFalse(undo.canRedo)
    }

    @Test
    fun stackIsBounded() {
        val undo = UndoManager(maxEntries = 2)
        val document = EditorDocument("")
        repeat(3) {
            val edit = document.replace(
                TextRange.caret(document.length),
                it.toString()
            )
            undo.record(
                edit,
                Selection(it, it),
                Selection(it + 1, it + 1)
            )
        }
        assertNotNull(undo.undo())
        assertNotNull(undo.undo())
        assertTrue(undo.undo() == null)
    }

}
