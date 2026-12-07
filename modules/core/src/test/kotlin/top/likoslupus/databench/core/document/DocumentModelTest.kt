package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class DocumentModelTest {

    @Test
    fun textRangeIsHalfOpenAndValidated() {
        val range = TextRange(2, 5)
        assertEquals(3, range.length)
        assertTrue(2 in range)
        assertTrue(4 in range)
        assertTrue(5 !in range)
        assertThrows(IllegalArgumentException::class.java) { TextRange(5, 2) }
        assertThrows(IllegalArgumentException::class.java) { TextRange(-1, 2) }
    }

    @Test
    fun appliedEditInverseSwapsText() {
        val edit = AppliedEdit(TextRange(2, 3), removedText = "x", insertedText = "yz")
        val inverse = edit.inverse()
        assertEquals(TextRange(2, 4), inverse.range)
        assertEquals("yz", inverse.removedText)
        assertEquals("x", inverse.insertedText)
    }

    @Test
    fun documentVersionsAndSnapshots() {
        val document = EditorDocument("abc")
        val initial = document.snapshot()
        assertEquals(0, initial.version)
        val edit = document.replace(TextRange(1, 2), "XY")
        assertEquals("aXYc", document.snapshot().text)
        assertEquals(1, document.snapshot().version)
        assertEquals("b", edit.removedText)
        assertEquals("XY", edit.insertedText)
    }

    @Test
    fun lineEndingDetectionAndNormalization() {
        assertEquals(LineEndings.CRLF, LineEndings.detect("a\r\nb"))
        assertEquals(LineEndings.CR, LineEndings.detect("a\rb"))
        assertEquals(LineEndings.LF, LineEndings.detect("ab"))
        assertEquals("a\nb\nc", LineEndings.normalize("a\r\nb\rc", "\n"))
        assertEquals("a\r\nb", LineEndings.normalize("a\nb", "\r\n"))
    }

}
