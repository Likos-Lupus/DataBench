package top.likoslupus.databench.language.structure

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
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
        if (text.isEmpty())
            return DocumentStructure()

        val lexer = DefaultLexicalHighlighter.lexerFor(languageId)
            ?: return DocumentStructure()
        val index = LineIndex.of(text)
        val stack = ArrayList<OpenBracket>()
        val pairs = ArrayList<BracketPair>()
        val folds = ArrayList<FoldRegionCandidate>()

        for (line in 0 until index.lineCount) {
            val start = index.lineStart(line)
            val lineText = index.lineText(text, line)
            val tokens = lexer.tokenize(lineText, start)
            tokens.forEach { token ->
                if (token.kind != TokenKind.PUNCTUATION)
                    return@forEach

                if (token.range.length != 1)
                    return@forEach

                val offset = token.range.start
                when (val character = text[offset]) {
                    '{', '[', '(' -> stack += OpenBracket(character, offset, line)
                    '}', ']', ')' -> {
                        val top = stack.lastOrNull()
                            ?: return@forEach

                        if (matching(top.character) != character)
                            return@forEach

                        stack.removeAt(stack.lastIndex)
                        val open = TextRange(top.offset, top.offset + 1)
                        val close = TextRange(offset, offset + 1)
                        pairs += BracketPair(open, close)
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

        return DocumentStructure(
            bracketPairs = pairs.sortedBy { it.open.start },
            foldRegions = folds.sortedWith(
                compareBy<FoldRegionCandidate> { it.startLine }
                        .thenByDescending { it.range.end }
            ),
        )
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
