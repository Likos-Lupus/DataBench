package top.likoslupus.databench.language.mcfunction

import top.likoslupus.databench.language.api.*

/**
 * Conservative lexical highlighter for `.mcfunction` lines.
 *
 * This is not a Brigadier parser. It recognises the command root, quoted strings, full-line
 * comments, number-shaped literals, selectors, resource-location-shaped tokens and punctuation.
 * Anything else stays default text. An inline `#` is deliberately not treated as a comment
 * because function files only define comments at the start of a logical line.
 */
class McFunctionLexer : LineLexer {

    override val languageId: LanguageId = LanguageId.MCFUNCTION

    override fun tokenize(line: String, lineStartOffset: Int): List<TokenSpan> {
        if (line.isEmpty())
            return emptyList()

        val first = line.indexOfFirst { !it.isWhitespace() }
        if (first < 0)
            return emptyList()

        if (line[first] == '#') {
            return buildList {
                if (first > 0) {
                    add(
                        span(
                            lineStartOffset,
                            0, first,
                            TokenKind.DEFAULT
                        )
                    )
                }
                add(
                    span(
                        lineStartOffset,
                        first, line.length,
                        TokenKind.COMMENT
                    )
                )
            }
        }

        val tokens = ArrayList<TokenSpan>()
        var index: Int

        if (line[first] == '/') {
            tokens += span(
                lineStartOffset,
                first, first + 1,
                TokenKind.PUNCTUATION
            )
            index = first + 1
            while (index < line.length && line[index].isWhitespace())
                index++
        } else {
            index = first
        }

        if (index < line.length && !isDelimiter(line[index])) {
            val end = readWordEnd(line, index)
            tokens += span(lineStartOffset, index, end, TokenKind.COMMAND)
            index = end
        }

        while (index < line.length) {
            val character = line[index]
            when {
                character.isWhitespace() ->
                    index++

                character == '"' -> {
                    index = lexString(line, lineStartOffset, index, tokens)
                }

                character == '@' -> {
                    var end = index + 1
                    while (end < line.length && line[end].isLetterOrDigit()) end++
                    tokens += span(
                        lineStartOffset,
                        index, end,
                        TokenKind.SELECTOR
                    )
                    index = end
                }

                isPunctuation(character) -> {
                    tokens += span(
                        lineStartOffset,
                        index, index + 1,
                        TokenKind.PUNCTUATION
                    )
                    index++
                }

                isOperator(character) -> {
                    tokens += span(
                        lineStartOffset,
                        index, index + 1,
                        TokenKind.OPERATOR
                    )
                    index++
                }

                character == '#' ->
                    index++

                isDelimiter(character) -> index++

                else -> {
                    val end = readWordEnd(line, index)
                    tokens += span(
                        lineStartOffset,
                        index, end,
                        classifyWord(line.substring(index, end)),
                    )
                    index = end
                }
            }
        }
        return tokens
    }

    private fun lexString(
        line: String,
        lineStartOffset: Int,
        start: Int,
        tokens: MutableList<TokenSpan>,
    ): Int {
        var index = start + 1
        var segmentStart = start
        while (index < line.length) {
            when (line[index]) {
                '\\' -> {
                    if (segmentStart < index) {
                        tokens += span(
                            lineStartOffset,
                            segmentStart, index,
                            TokenKind.STRING,
                        )
                    }
                    val escapeEnd = minOf(index + 2, line.length)
                    tokens += span(
                        lineStartOffset,
                        index, escapeEnd,
                        TokenKind.ESCAPE_SEQUENCE,
                    )
                    index = escapeEnd
                    segmentStart = index
                }

                '"' -> {
                    index++
                    tokens += span(
                        lineStartOffset,
                        segmentStart, index,
                        TokenKind.STRING,
                    )
                    return index
                }

                else -> index = line.codePointEndAt(index)
            }
        }

        if (segmentStart < line.length) {
            tokens += span(
                lineStartOffset,
                segmentStart,
                line.length,
                TokenKind.STRING,
            )
        }

        return line.length
    }

    private fun classifyWord(word: String): TokenKind =
        when {
            NUMBER.matches(word) -> TokenKind.NUMBER
            RESOURCE_LOCATION.matches(word) -> TokenKind.RESOURCE_LOCATION
            else -> TokenKind.DEFAULT
        }

    private fun readWordEnd(line: String, start: Int): Int {
        var index = start
        while (index < line.length && !line[index].isWhitespace()) {
            val character = line[index]
            if (
                (isPunctuation(character) && character != ':') ||
                isOperator(character) ||
                character == '"'
            ) {
                break
            }
            index++
        }
        return index
    }

    private fun isPunctuation(character: Char): Boolean =
        character in "{}[](),:"

    private fun isOperator(character: Char): Boolean =
        character in "~^=<>!"

    private fun isDelimiter(character: Char): Boolean =
        character.isWhitespace()
                || isPunctuation(character)
                || isOperator(character)
                || character == '"'

    private companion object {

        val NUMBER = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?[bdf]?")
        val RESOURCE_LOCATION = Regex("[a-z0-9_.-]+:[a-z0-9_./-]+")

    }

}
