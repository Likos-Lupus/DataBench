package top.likoslupus.databench.language.structure

import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.api.LineLexer
import top.likoslupus.databench.language.api.TokenKind

data class BracketPair(
    val open: TextRange,
    val close: TextRange,
)

data class FoldRegionCandidate(
    val range: TextRange,
    val startLine: Int,
    val endLine: Int,
)

data class DocumentStructure(
    val bracketPairs: List<BracketPair> = emptyList(),
    val foldRegions: List<FoldRegionCandidate> = emptyList(),
) {

    fun pairAt(offset: Int): BracketPair? =
        bracketPairs.firstOrNull {
            it.open.start == offset || it.close.start == offset
        }

}

/**
 * Derives bracket pairs and multi-line fold candidates from lexical punctuation tokens. Strings and
 * comments are therefore excluded by construction. This is lexical structure, not parser output.
 */
object StructureAnalyzer {

    fun analyze(text: String, languageId: LanguageId): DocumentStructure {
        val lexer = DefaultLexicalHighlighter.lexerFor(languageId) ?: return DocumentStructure()
        val index = LineIndex.of(text)
        return assemble(text, index, Array(index.lineCount) { brackets(text, index, it, lexer) })
    }

    class Cache(private val document: EditorDocument) {

        private var language: LanguageId? = null
        private var version = -1L
        private var previous: LineIndex? = null
        private var offsets = arrayOfNulls<IntArray>(0)
        private var structure = DocumentStructure()

        fun analyze(languageId: LanguageId): DocumentStructure {
            if (version == document.version && language == languageId) return structure
            val lexer = DefaultLexicalHighlighter.lexerFor(languageId) ?: return DocumentStructure()
            val text = document.snapshot().text
            val index = document.lineIndex()
            val old = previous
            val change = document.lastChange
            var first = 0
            var limit = index.lineCount
            if (old != null && change != null && version + 1 == document.version &&
                language == languageId
            ) {
                first = old.lineOf(change.start - 1)
                val oldTail = old.lineOf(change.oldEnd + 1) + 1
                limit = index.lineCount - (old.lineCount - oldTail)
                if (old.lineCount != index.lineCount) {
                    val updated = arrayOfNulls<IntArray>(index.lineCount)
                    offsets.copyInto(updated, 0, 0, first)
                    offsets.copyInto(updated, limit, oldTail)
                    offsets = updated
                }
            } else {
                offsets = arrayOfNulls(index.lineCount)
            }

            for (line in first until limit) {
                offsets[line] = brackets(text, index, line, lexer)
            }

            structure = assemble(text, index, offsets)
            previous = index
            language = languageId
            version = document.version
            return structure
        }
    }

    private fun brackets(text: String, index: LineIndex, line: Int, lexer: LineLexer): IntArray? {
        val start = index.lineStart(line)
        val end = index.lineContentEnd(line)
        var cursor = start

        while (cursor < end && text[cursor] !in "{}[]()") cursor++
        if (cursor == end) return null

        val tokens = lexer.tokenize(index.lineText(text, line), start)
        var result: IntArray? = null
        var count = 0

        for ((range, kind) in tokens) {
            if (kind != TokenKind.PUNCTUATION || range.length != 1 ||
                text[range.start] !in "{}[]()"
            ) continue
            if (result == null) result = IntArray(4)
            if (count == result.size) result = result.copyOf(count * 2)
            result[count++] = range.start - start
        }

        return result?.copyOf(count)
    }

    private fun assemble(
        text: String,
        index: LineIndex,
        offsets: Array<IntArray?>,
    ): DocumentStructure {
        val stack = ArrayList<OpenBracket>()
        val pairs = ArrayList<BracketPair>()
        val folds = ArrayList<FoldRegionCandidate>()
        for (line in offsets.indices) {
            val columns = offsets[line] ?: continue
            val start = index.lineStart(line)
            for (column in columns) {
                val offset = start + column
                when (val character = text[offset]) {
                    '{', '[', '(' -> stack += OpenBracket(character, offset, line)
                    '}', ']', ')' -> {
                        val top = stack.lastOrNull() ?: continue
                        if (matching(top.character) != character) continue
                        stack.removeAt(stack.lastIndex)
                        pairs += BracketPair(
                            TextRange(top.offset, top.offset + 1),
                            TextRange(offset, offset + 1),
                        )
                        if (top.line < line) {
                            folds += FoldRegionCandidate(
                                range = TextRange(top.offset, offset + 1),
                                startLine = top.line,
                                endLine = line,
                            )
                        }
                    }
                }
            }
        }
        pairs.sortBy { it.open.start }
        folds.sortBy { it.range.start }
        return DocumentStructure(pairs, folds)
    }

    fun isProtectedOffset(
        text: String,
        offset: Int,
        languageId: LanguageId
    ): Boolean {
        if (offset < 0 || offset > text.length)
            return false

        val lexer = DefaultLexicalHighlighter.lexerFor(languageId)
            ?: return false
        val safe = offset.coerceIn(0, text.length)
        val index = LineIndex.of(text)
        val line = index.lineOf(safe)
        val lineStart = index.lineStart(line)
        val lineText = index.lineText(text, line)
        val tokens = lexer.tokenize(lineText, lineStart)
        return tokens.any { token ->
            if (token.kind != TokenKind.STRING &&
                token.kind != TokenKind.COMMENT &&
                token.kind != TokenKind.ESCAPE_SEQUENCE
            ) {
                return@any false
            }

            when {
                safe >= token.range.start && safe < token.range.end -> true
                safe == token.range.end && token.kind != TokenKind.COMMENT -> {
                    val last = token.range.end - 1
                    token.kind == TokenKind.ESCAPE_SEQUENCE
                            || (last >= 0 &&
                            text[last] != '"' &&
                            (languageId != LanguageId.MCFUNCTION || text[last] != '\''))
                }

                safe == token.range.end && token.kind == TokenKind.COMMENT -> true
                else -> false
            }
        }
    }

    private data class OpenBracket(
        val character: Char,
        val offset: Int,
        val line: Int,
    )

    private fun matching(open: Char): Char =
        when (open) {
            '{' -> '}'
            '[' -> ']'
            '(' -> ')'
            else -> '\u0000'
        }

}
