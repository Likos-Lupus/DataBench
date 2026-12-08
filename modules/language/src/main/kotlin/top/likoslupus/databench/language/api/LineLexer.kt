package top.likoslupus.databench.language.api

import top.likoslupus.databench.core.document.TextRange

/**
 * Line-oriented lexical contract.
 *
 * Spans are absolute UTF-16 ranges in the document, sorted by start offset, non-overlapping and
 * half-open. Gaps between spans are rendered as [TokenKind.DEFAULT]. Every span must lie inside
 * `[lineStartOffset, lineStartOffset + line.length]`. Lexing never mutates the document and must
 * tolerate incomplete input.
 */
interface LineLexer {

    val languageId: LanguageId

    fun tokenize(line: String, lineStartOffset: Int): List<TokenSpan>

}

internal fun span(
    lineStartOffset: Int,
    start: Int,
    end: Int,
    kind: TokenKind,
): TokenSpan =
    TokenSpan(
        range = TextRange(lineStartOffset + start, lineStartOffset + end),
        kind = kind,
    )

internal fun String.codePointEndAt(index: Int): Int =
    when {
        index >= length -> length
        else -> if (
            Character.isHighSurrogate(this[index])
            && index + 1 < length
            && Character.isLowSurrogate(this[index + 1])
        ) {
            index + 2
        } else {
            index + 1
        }
    }
