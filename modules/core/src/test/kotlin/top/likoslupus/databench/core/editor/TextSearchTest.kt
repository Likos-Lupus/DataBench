package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.TextRange

class TextSearchTest {

    @Test
    fun updatedMatchesAgreeWithFullSearchAcrossLineJoinsAndUnicodeEdits() {
        val random = kotlin.random.Random(924)
        val fragments = listOf("a", "AA", "_a", "\n", "\r", "😀", "\r\n", "𐐨", " a ", "")
        for (query in listOf("aa", "a", "𐐀", "😀", "a\n")) {
            val document = EditorDocument("aa a\r\n𐐨😀\raA a\n".repeat(30))
            val options = SearchOptions(wholeWord = query == "a")
            var matches = TextSearch.findAll(document.snapshot().text, query, options)
            repeat(200) {
                val from = random.nextInt(document.length + 1)
                val end = (from + random.nextInt(4)).coerceAtMost(document.length)
                document.replace(TextRange(from, end), fragments.random(random))
                val text = document.snapshot().text
                matches = TextSearch.update(
                    text,
                    query,
                    options,
                    matches,
                    requireNotNull(document.lastChange),
                    document.lineIndex(),
                )
                assertEquals(TextSearch.findAll(text, query, options), matches)
            }
        }
    }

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

    @Test
    fun fallbackPrefixesAndSupplementaryCasePairsRetainOriginalOffsets() {
        val text = "🙂aAaAb𐐀i̇"
        assertEquals(listOf(TextRange(3, 7)), TextSearch.findAll(text, "aaab", SearchOptions()))
        assertEquals(listOf(TextRange(7, 10)), TextSearch.findAll(text, "𐐨İ", SearchOptions()))
        for (option in listOf(SearchOptions(), SearchOptions(caseSensitive = true))) {
            assertTrue(TextSearch.findAll(text, "\uD801", option).isEmpty())
            assertTrue(TextSearch.findAll(text, "\uDC00", option).isEmpty())
        }
    }

}
