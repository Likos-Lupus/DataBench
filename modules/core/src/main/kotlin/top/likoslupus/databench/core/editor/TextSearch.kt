package top.likoslupus.databench.core.editor

import top.likoslupus.databench.core.document.DocumentChange
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextRange

data class SearchOptions(
    val caseSensitive: Boolean = false,
    val wholeWord: Boolean = false,
)

object TextSearch {

    private val lower = CharArray(65536) { Character.toLowerCase(it.toChar()) }

    private class Matches(capacity: Int = 16) : AbstractList<TextRange>(), RandomAccess {

        private var offsets = IntArray(capacity * 2)
        override var size = 0
            private set

        override fun get(index: Int): TextRange {
            if (index !in indices)
                throw IndexOutOfBoundsException(index)
            return TextRange(offsets[index * 2], offsets[index * 2 + 1])
        }

        fun add(start: Int, end: Int) {
            if (size * 2 == offsets.size)
                offsets = offsets.copyOf(maxOf(32, offsets.size * 2))
            offsets[size * 2] = start
            offsets[size * 2 + 1] = end
            size++
        }

        fun append(other: Matches, from: Int, until: Int, shift: Int) {
            val destination = size * 2
            if (shift == 0) {
                other.offsets.copyInto(
                    offsets,
                    destination,
                    from * 2,
                    until * 2
                )
            } else {
                for (i in 0 until (until - from) * 2) {
                    offsets[destination + i] = other.offsets[from * 2 + i] + shift
                }
            }
            size += until - from
        }

    }

    /** Updates matches from the immediately preceding version with the same query and options. */
    fun update(
        text: String,
        query: String,
        options: SearchOptions,
        previous: List<TextRange>,
        change: DocumentChange,
        lines: LineIndex,
    ): List<TextRange> {
        if (previous !is Matches || '\r' in query || '\n' in query) return findAll(
            text,
            query,
            options
        )
        val start = lines.lineStart(lines.lineOf(change.start - 1))
        val end = lines.lineEndIncludingEol(lines.lineOf(change.newEnd + 1))
        if (start == 0 && end == text.length) return findAll(text, query, options)
        val delta = change.newEnd - change.oldEnd
        val first = previous.binarySearchBy(start) { it.start }.insertionIndex()
        val tail = previous.binarySearchBy(end - delta) { it.start }.insertionIndex()
        val changed = findAll(text.substring(start, end), query, options)
        return Matches(first + changed.size + previous.size - tail).apply {
            append(previous, 0, first, 0)
            for (range in changed) add(start + range.start, start + range.end)
            append(previous, tail, previous.size, delta)
        }
    }

    private fun Int.insertionIndex() = if (this < 0) inv() else this

    fun findAll(text: String, query: String, options: SearchOptions): List<TextRange> {
        if (query.isEmpty() || text.isEmpty()) return emptyList()
        val matches = Matches()
        if (options.caseSensitive) {
            var from = 0
            while (from <= text.length - query.length) {
                val start = text.indexOf(query, from)
                if (start < 0) break
                val end = start + query.length
                if (insidePair(text, start) || insidePair(text, end)) {
                    from = start + 1
                    continue
                }
                if (!options.wholeWord || isWholeWord(text, start, end)) {
                    matches.add(start, end)
                }
                from = end
            }
            return matches
        }

        val pattern = query.codePoints().map(Character::toLowerCase).toArray()
        val prefix = IntArray(pattern.size)
        for (i in 1 until pattern.size) {
            var k = prefix[i - 1]
            while (k > 0 && pattern[i] != pattern[k]) k = prefix[k - 1]
            if (pattern[i] == pattern[k]) k++
            prefix[i] = k
        }
        var matched = 0
        var offset = 0
        while (offset < text.length) {
            val cp = text.codePointAt(offset)
            val folded = if (cp < lower.size) lower[cp].code else Character.toLowerCase(cp)
            offset += Character.charCount(cp)
            while (matched > 0 && folded != pattern[matched]) matched = prefix[matched - 1]
            if (folded != pattern[matched]) continue
            if (++matched == pattern.size) {
                val start = text.offsetByCodePoints(offset, -matched)
                if (!options.wholeWord || isWholeWord(text, start, offset)) {
                    matches.add(start, offset)
                }
                matched = 0
            }
        }
        return matches
    }

    private fun insidePair(text: String, offset: Int) =
        offset in 1 until text.length &&
                text[offset].isLowSurrogate() &&
                text[offset - 1].isHighSurrogate()

    fun nextIndex(matches: List<TextRange>, caret: Int, forward: Boolean): Int? {
        if (matches.isEmpty()) return null
        return if (forward) {
            matches.binarySearchBy(caret) { it.start }.insertionIndex().takeIf { it < matches.size }
                ?: 0
        } else {
            val index = matches.binarySearchBy(caret) { it.end }
            if (index >= 0) index else (index.inv() - 1).takeIf { it >= 0 } ?: matches.lastIndex
        }
    }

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
