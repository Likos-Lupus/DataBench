package top.likoslupus.databench.core.editor

import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextRange

data class SearchOptions(
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
)

/**
 * Literal, non-overlapping in-file search over UTF-16 ranges.
 *
 * Case-insensitive matching folds code points individually and keeps an offset map back to the
 * original text, so it does not lowercase the whole document with the default locale. Whole-word
 * checks operate on Unicode code points. Matching never splits surrogate pairs.
 */
object TextSearch {

    fun findAll(text: String, query: String, options: SearchOptions): List<TextRange> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()

        val folded = fold(text)
        val foldedQuery = fold(query).text
        if (foldedQuery.isEmpty()) return emptyList()

        val matches = ArrayList<TextRange>()
        var searchFrom = 0
        while (searchFrom <= folded.text.length - foldedQuery.length) {
            val found = if (options.caseSensitive) {
                text.indexOf(query, findOriginalStart(folded.map, searchFrom))
            } else {
                folded.text.indexOf(foldedQuery, searchFrom)
            }
            if (found < 0) break

            val originalStart: Int
            val originalEnd: Int
            val nextSearch: Int
            if (options.caseSensitive) {
                originalStart = found
                originalEnd = found + query.length
                nextSearch = originalEnd
                searchFrom = nextSearch
            } else {
                originalStart = folded.map[found]
                val foldedEnd = found + foldedQuery.length
                originalEnd = if (foldedEnd >= folded.map.size) {
                    text.length
                } else {
                    folded.map[foldedEnd]
                }
                nextSearch = foldedEnd
                searchFrom = nextSearch
            }

            if (
                originalEnd > originalStart &&
                (!options.wholeWord || isWholeWord(text, originalStart, originalEnd))
            ) {
                matches += TextRange(originalStart, originalEnd)
            }

            if (searchFrom <= found) {
                searchFrom = found + 1
            }
        }
        return matches
    }

    fun nextIndex(matches: List<TextRange>, caret: Int, forward: Boolean): Int? {
        if (matches.isEmpty()) return null
        return if (forward) {
            matches.indexOfFirst { it.start >= caret }.takeIf { it >= 0 } ?: 0
        } else {
            matches.indexOfLast { it.end <= caret }.takeIf { it >= 0 }
                ?: matches.lastIndex
        }
    }

    private data class Folded(val text: String, val map: IntArray)

    private fun fold(text: String): Folded {
        val builder = StringBuilder(text.length)
        val map = ArrayList<Int>(text.length + 1)
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val count = Character.charCount(codePoint)
            val lower = Character.toLowerCase(codePoint)
            val foldedChars = String(Character.toChars(lower))
            repeat(foldedChars.length) { map += index }
            builder.append(foldedChars)
            index += count
        }
        map += text.length
        return Folded(builder.toString(), map.toIntArray())
    }

    private fun findOriginalStart(map: IntArray, foldedOffset: Int): Int =
        map.getOrElse(foldedOffset) { map.last() }

    private fun isWholeWord(text: String, start: Int, end: Int): Boolean {
        val before = if (start > 0) Character.codePointBefore(text, start) else -1
        val after = if (end < text.length) Character.codePointAt(text, end) else -1
        return (before < 0 || !isWordCodePoint(before)) &&
                (after < 0 || !isWordCodePoint(after))
    }

    private fun isWordCodePoint(codePoint: Int): Boolean =
        Character.isLetterOrDigit(codePoint) || codePoint == '_'.code ||
                Character.getType(codePoint) == Character.NON_SPACING_MARK.toInt() ||
                Character.getType(codePoint) == Character.COMBINING_SPACING_MARK.toInt() ||
                Character.getType(codePoint) == Character.ENCLOSING_MARK.toInt()

    fun wordRange(text: String, offset: Int): TextRange =
        TextBoundaries.wordRange(text, offset)

}
