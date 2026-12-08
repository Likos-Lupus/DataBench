package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange

class EditorPerformanceTest {

    private class MemoryClipboard : Clipboard {

        override fun read(): String? =
            null

        override fun write(text: String) =
            Unit

    }

    @Test
    fun tenThousandLineDocumentSupportsMultiCaretEditing() {
        val text = (1..10_000).joinToString("\n") { "line $it" }
        val controller = EditorController(EditorDocument(text), MemoryClipboard())
        controller.setCaret(0)
        controller.addCaretAt(text.length)
        controller.insertText("x")
        assertEquals(text.length + 2, controller.snapshot().length)
        controller.endTyping()
        assertTrue(controller.undo())
        assertEquals(text.length, controller.snapshot().length)
    }

    @Test
    fun fiftyThousandLineDocumentSupportsBatchEditAndUndo() {
        val text = (1..50_000).joinToString("\n") { "line $it" }
        val controller = EditorController(EditorDocument(text), MemoryClipboard())
        val edits = listOf(
            TextEdit(TextRange(0, 4), "LINE"),
            TextEdit(
                TextRange(text.length - 4, text.length),
                "END!",
            ),
        )
        assertTrue(controller.applyBulkEdits(edits))
        assertTrue(controller.snapshot().text.startsWith("LINE"))
        assertTrue(controller.snapshot().text.endsWith("END!"))
        assertTrue(controller.undo())
        assertEquals(text, controller.snapshot().text)
    }

    @Test
    fun searchScalesToManyMatches() {
        val text = (1..10_000).joinToString("\n") { "needle $it" }
        val matches = TextSearch.findAll(text, "needle", SearchOptions())
        assertEquals(10_000, matches.size)
    }

    @Test
    fun fiveThousandLineDocumentCanBeEdited() {
        val text = (1..5_000).joinToString("\n") { "line $it" }
        val controller = EditorController(EditorDocument(text), MemoryClipboard())

        assertEquals(5_000, controller.lineIndex().lineCount)
        controller.setCaret(text.length)
        val insertion = "\nnew line"
        controller.insertText(insertion)

        repeat(200) {
            controller.dispatch(EditorCommand.MoveCaret(CaretMotion.UP))
            controller.dispatch(EditorCommand.MoveCaret(CaretMotion.DOWN))
        }

        controller.setCaret(text.length)
        controller.insertText("x")
        assertEquals(
            text.length + insertion.length + 1,
            controller.snapshot().length
        )
    }

}
