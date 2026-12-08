package top.likoslupus.databench.language.json

import top.likoslupus.databench.language.api.*

/**
 * Lexical JSON highlighter. It is not a JSON parser and does not validate schemas. Comments are
 * not recognised because standard JSON has none; malformed input is lexed conservatively and
 * remains editable.
 */
class JsonLexer : LineLexer {

    override val languageId: LanguageId = LanguageId.JSON

    override fun tokenize(line: String, lineStartOffset: Int): List<TokenSpan> {
        if (line.isEmpty()) return emptyList()

        val tokens = ArrayList<TokenSpan>()
        var index = 0
        while (index < line.length) {
            val character = line[index]
            when {
                character.isWhitespace() -> index++

                character == '"' -> {
                    val stringStart = index
                    val end = scanString(
                        line,
                        lineStartOffset,
                        stringStart,
                        tokens,
                        false
                    )
                    index = end
                    val property = isPropertyName(line, end)
                    if (property) {
                        for (position in tokens.indices) {
                            val token = tokens[position]
                            if (
                                token.kind == TokenKind.STRING &&
                                token.range.start >= lineStartOffset + stringStart &&
                                token.range.end <= lineStartOffset + end
                            ) {
                                tokens[position] = token.copy(kind = TokenKind.PROPERTY_NAME)
                            }
                        }
                    }
                }

                character == '-' || character.isDigit() -> {
                    val match = NUMBER.find(line, index)
                    if (match != null && match.range.first == index) {
                        tokens += span(
                            lineStartOffset,
                            index,
                            match.range.last + 1,
                            TokenKind.NUMBER,
                        )
                        index = match.range.last + 1
                    } else {
                        index++
                    }
                }

                character.isLetter() -> {
                    val end = readWordEnd(line, index)
                    val word = line.substring(index, end)
                    val kind = when (word) {
                        "true", "false" -> TokenKind.BOOLEAN
                        "null" -> TokenKind.NULL_LITERAL
                        else -> null
                    }
                    if (kind != null) {
                        tokens += span(lineStartOffset, index, end, kind)
                    }
                    index = end
                }

                isPunctuation(character) -> {
                    tokens += span(lineStartOffset, index, index + 1, TokenKind.PUNCTUATION)
                    index++
                }

                else -> index = line.codePointEndAt(index)
            }
        }
        return tokens
    }

    private fun scanString(
        line: String,
        lineStartOffset: Int,
        start: Int,
        tokens: MutableList<TokenSpan>,
        propertyName: Boolean,
    ): Int {
        var index = start + 1
        var segmentStart = start
        while (index < line.length) {
            when (line[index]) {
                '\\' -> {
                    if (segmentStart < index) {
                        tokens += span(
                            lineStartOffset,
                            segmentStart,
                            index,
                            if (propertyName) TokenKind.PROPERTY_NAME else TokenKind.STRING,
                        )
                    }
                    val escapeEnd = minOf(index + 2, line.length)
                    tokens += span(
                        lineStartOffset,
                        index,
                        escapeEnd,
                        TokenKind.ESCAPE_SEQUENCE,
                    )
                    index = escapeEnd
                    segmentStart = index
                }

                '"' -> {
                    index++
                    tokens += span(
                        lineStartOffset,
                        segmentStart,
                        index,
                        if (propertyName) TokenKind.PROPERTY_NAME else TokenKind.STRING,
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
                if (propertyName) TokenKind.PROPERTY_NAME else TokenKind.STRING,
            )
        }
        return line.length
    }

    private fun isPropertyName(line: String, afterString: Int): Boolean {
        var index = afterString
        while (index < line.length && line[index].isWhitespace())
            index++
        return index < line.length && line[index] == ':'
    }

    private fun readWordEnd(line: String, start: Int): Int {
        var index = start
        while (index < line.length && line[index].isLetterOrDigit())
            index++
        return index
    }

    private fun isPunctuation(character: Char): Boolean =
        character == '{'
                || character == '}'
                || character == '['
                || character == ']'
                || character == ','
                || character == ':'

    private companion object {

        val NUMBER = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")

    }

}
