package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class UndoManagerTest {

    private fun single(anchor: Int, caret: Int = anchor): EditorSelectionSet =
        EditorSelectionSet.single(Selection(anchor, caret))

    @Test
    fun groupedTypingIsOneUndoEntry() {
        val document = EditorDocument("")
        val undo = UndoManager()
        val before = single(0)

        undo.begin(before, "typing")
        repeat(30) { index ->
            val offset = document.length
            val edit = document.replace(TextRange.caret(offset), "a")
            undo.add(edit, single(index + 1))
        }
        undo.end(single(30))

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
            single(30),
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
            single(0),
            single(500)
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
            single(0),
            single(1)
        )
        assertFalse(undo.canRedo)
        assertNotNull(undo.undo())
        assertTrue(undo.canRedo)

        val second = document.replace(TextRange.caret(document.length), "b")
        undo.record(
            second,
            single(1),
            single(2)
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
                single(it),
                single(it + 1)
            )
        }
        assertNotNull(undo.undo())
        assertNotNull(undo.undo())
        assertTrue(undo.undo() == null)
    }

    @Test
    fun multiEditTransactionRecordsAllEditsInApplicationOrder() {
        val document = EditorDocument("abcdef")
        val undo = UndoManager()
        val edits = listOf(
            TextEdit(TextRange(4, 6), "XY"),
            TextEdit(TextRange(0, 2), "AB")
        )
        val applied = document.apply(edits)

        undo.record(applied, single(0), single(6))

        val entry = undo.undo()!!
        assertEquals(2, entry.edits.size)
        assertEquals(4, entry.edits.first().range.start)
        assertEquals(0, entry.edits.last().range.start)
    }

    @Test
    fun originViewIsRecorded() {
        val document = EditorDocument("a")
        val undo = UndoManager()
        undo.record(
            document.replace(TextRange(0, 1), "b"),
            single(0),
            single(1),
            originView = "SECONDARY",
        )

        assertEquals("SECONDARY", undo.undo()!!.originView)
    }

}
