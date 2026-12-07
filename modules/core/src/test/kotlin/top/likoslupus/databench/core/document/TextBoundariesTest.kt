package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TextBoundariesTest {

    @Test
    fun codePointMovementDoesNotSplitSurrogatePairs() {
        val text = "a😀b"
        assertEquals(3, TextBoundaries.nextCodePoint(text, 1))
        assertEquals(1, TextBoundaries.previousCodePoint(text, 3))
        assertEquals(1, TextBoundaries.normalizeToCodePoint(text, 2))
        assertEquals(3, TextBoundaries.normalizeToCodePoint(text, 3))
    }

    @Test
    fun wordMovementAndWordRange() {
        val text = "hello, world_2"
        assertEquals(0, TextBoundaries.previousWord(text, 5))
        assertEquals(7, TextBoundaries.nextWord(text, 0))
        assertEquals(7, TextBoundaries.nextWord(text, 5))
        assertEquals(TextRange(7, 14), TextBoundaries.wordRange(text, 9))
    }

    @Test
    fun sanitizeReplacesUnpairedSurrogates() {
        assertEquals("a\uFFFDb", TextBoundaries.sanitize("a\uD83Db"))
        assertEquals("a\uFFFD", TextBoundaries.sanitize("a\uDE00"))
        assertEquals("😀", TextBoundaries.sanitize("😀"))
    }

    @Test
    fun codePointConversionRejectsControlCharacters() {
        assertNull(TextBoundaries.fromCodePoint(0))
        assertNull(TextBoundaries.fromCodePoint('\n'.code))
        assertEquals("😀", TextBoundaries.fromCodePoint(0x1F600))
        assertEquals("𠮷", TextBoundaries.fromCodePoint(0x20BB7))
    }

}
