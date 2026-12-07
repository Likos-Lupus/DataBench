package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LineIndexTest {

    @Test
    fun emptyDocumentHasOneEmptyLine() {
        val index = LineIndex.of("")
        assertEquals(1, index.lineCount)
        assertEquals(0, index.lineStart(0))
        assertEquals(0, index.lineContentEnd(0))
        assertEquals("", index.lineText("", 0))
        assertEquals(0, index.lineOf(0))
        assertEquals(0, index.columnOf(0))
    }

    @Test
    fun textWithoutTrailingNewline() {
        val text = "abc"
        val index = LineIndex.of(text)
        assertEquals(1, index.lineCount)
        assertEquals(0, index.lineStart(0))
        assertEquals(3, index.lineContentEnd(0))
        assertEquals(3, index.lineEndIncludingEol(0))
        assertEquals("abc", index.lineText(text, 0))
        assertEquals(3, index.offsetOf(0, 99))
    }

    @Test
    fun lfSeparatedLines() {
        val text = "a\nb\n"
        val index = LineIndex.of(text)
        assertEquals(3, index.lineCount)
        assertEquals("a", index.lineText(text, 0))
        assertEquals("b", index.lineText(text, 1))
        assertEquals("", index.lineText(text, 2))
        assertEquals(0, index.lineStart(0))
        assertEquals(2, index.lineStart(1))
        assertEquals(4, index.lineStart(2))
        assertEquals(1, index.lineContentEnd(0))
        assertEquals(3, index.lineContentEnd(1))
        assertEquals(0, index.lineOf(1))
        assertEquals(1, index.normalizeOffset(1))
    }

    @Test
    fun crlfIsOneLineBreak() {
        val text = "a\r\nb"
        val index = LineIndex.of(text)
        assertEquals(2, index.lineCount)
        assertEquals(0, index.lineStart(0))
        assertEquals(3, index.lineStart(1))
        assertEquals(1, index.lineContentEnd(0))
        assertEquals(3, index.lineEndIncludingEol(0))
        assertEquals(1, index.normalizeOffset(2))
        assertEquals(0, index.lineOf(2))
        assertEquals(1, index.lineOf(3))
        assertEquals(LineEndings.CRLF, index.preferredEol)
    }

    @Test
    fun isolatedCrIsOneLineBreak() {
        val text = "a\rb"
        val index = LineIndex.of(text)
        assertEquals(2, index.lineCount)
        assertEquals(2, index.lineStart(1))
        assertEquals(1, index.lineContentEnd(0))
        assertEquals(LineEndings.CR, index.preferredEol)
    }

    @Test
    fun mixedLineEndingsAndBlankLines() {
        val text = "a\r\n\r\nb\nc\rd"
        val index = LineIndex.of(text)
        assertEquals(5, index.lineCount)
        assertEquals("a", index.lineText(text, 0))
        assertEquals("", index.lineText(text, 1))
        assertEquals("b", index.lineText(text, 2))
        assertEquals("c", index.lineText(text, 3))
        assertEquals("d", index.lineText(text, 4))
        assertEquals(0, index.lineOf(2))
        assertEquals(5, index.lineStart(2))
        assertEquals(7, index.lineStart(3))
    }

    @Test
    fun offsetAndColumnRoundTrip() {
        val text = "ab\r\ncde\nf"
        val index = LineIndex.of(text)
        (0 until index.lineCount).forEach { line ->
            assertEquals(line, index.lineOf(index.lineStart(line)))
            (0..index.lineContentLength(line)).forEach { column ->
                val offset = index.offsetOf(line, column)
                assertEquals(line, index.lineOf(offset))
                assertEquals(column, index.columnOf(offset))
            }
        }
    }

}
