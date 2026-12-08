package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.TextRange

class TextSearchTest {

    @Test
    fun emptyQueryOrDocumentHasNoMatches() {
        assertTrue(TextSearch.findAll("", "a", SearchOptions()).isEmpty())
        assertTrue(TextSearch.findAll("abc", "", SearchOptions()).isEmpty())
    }

    @Test
    fun caseInsensitiveMatchingDoesNotUseLocaleCaseExpansion() {
        val matches = TextSearch.findAll(
            "Foo foo FOO",
            "foo",
            SearchOptions()
        )
        assertEquals(3, matches.size)
        assertEquals(TextRange(0, 3), matches[0])
        assertEquals(TextRange(4, 7), matches[1])
        assertEquals(TextRange(8, 11), matches[2])
    }

    @Test
    fun caseSensitiveMatchingIsExact() {
        val matches = TextSearch.findAll(
            "Foo foo FOO",
            "foo",
            SearchOptions(caseSensitive = true)
        )
        assertEquals(1, matches.size)
        assertEquals(TextRange(4, 7), matches[0])
    }

    @Test
    fun wholeWordUsesUnicodeCodePointBoundaries() {
        val text = "cat catalog 猫 猫咪"
        val matches = TextSearch.findAll(
            text,
            "猫",
            SearchOptions(wholeWord = true)
        )
        assertEquals(1, matches.size)
        assertEquals(TextRange(12, 13), matches[0])

        val ascii = TextSearch.findAll(
            "cat catalog",
            "cat",
            SearchOptions(wholeWord = true)
        )
        assertEquals(1, ascii.size)
    }

    @Test
    fun matchesAreNonOverlappingAndOrdered() {
        val matches = TextSearch.findAll(
            "aaaa",
            "aa",
            SearchOptions()
        )
        assertEquals(listOf(TextRange(0, 2), TextRange(2, 4)), matches)
    }

    @Test
    fun surrogatePairsAreNotSplit() {
        val text = "a😀b😀c"
        val matches = TextSearch.findAll(
            text,
            "😀",
            SearchOptions()
        )
        assertEquals(listOf(TextRange(1, 3), TextRange(4, 6)), matches)
    }

    @Test
    fun crlfDocumentKeepsUtf16Offsets() {
        val text = "one\r\nTwo\r\none"
        val matches = TextSearch.findAll(
            text,
            "One",
            SearchOptions()
        )
        assertEquals(2, matches.size)
        assertEquals(TextRange(0, 3), matches[0])
        assertEquals(TextRange(10, 13), matches[1])
    }

    @Test
    fun nextIndexWrapsInBothDirections() {
        val matches = listOf(TextRange(2, 3), TextRange(6, 7))
        assertEquals(0, TextSearch.nextIndex(matches, 0, forward = true))
        assertEquals(0, TextSearch.nextIndex(matches, 2, forward = true))
        assertEquals(1, TextSearch.nextIndex(matches, 9, forward = false))
        assertEquals(1, TextSearch.nextIndex(matches, 2, forward = false))
    }

}
