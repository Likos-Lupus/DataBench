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

    @Test
    fun incrementalEditsPreserveMixedLineEndingsAndPublishedOffsets() {
        val random = kotlin.random.Random(399)
        var text = "a\rb\nc\r\nd"
        val doc = EditorDocument(text)
        val old = doc.lineIndex()
        doc.delete(TextRange(2, 3))
        text = "a\r\nc\r\nd"
        assertEquals(3, doc.lineIndex().lineCount)
        assertEquals(4, old.lineCount)
        repeat(500) {
            val start = random.nextInt(text.length + 1)
            val end = minOf(text.length, start + random.nextInt(4))
            val insert = listOf("a", "\n", "", "\r", "\r\n", "汉字", "😀").random(random)
            doc.replace(TextRange(start, end), insert)
            text = text.replaceRange(start, end, insert)
            assertEquals(text, doc.snapshot().text)
            val lines = doc.lineIndex()
            assertEquals(text.lines().size, lines.lineCount)
            assertEquals(LineEndings.detect(text), lines.preferredEol)
            assertEquals(text.lines(), List(lines.lineCount) { lines.lineText(text, it) })
            assertEquals(
                text,
                (0 until lines.lineCount).joinToString("") {
                    lines.lineText(text, it, true)
                })
        }
    }

}
