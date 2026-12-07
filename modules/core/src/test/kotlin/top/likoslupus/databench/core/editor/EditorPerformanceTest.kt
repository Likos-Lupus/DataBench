package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument

class EditorPerformanceTest {

    private class MemoryClipboard : Clipboard {

        override fun read(): String? =
            null

        override fun write(text: String) =
            Unit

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
