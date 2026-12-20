package top.likoslupus.databench.application.refactor

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.mcfunction.McFunctionLexer

internal fun macroArgumentKeys(text: String, start: Int, end: Int): Map<String, TextRange>? {
    var brace = start
    while (brace < end && text[brace].isWhitespace()) brace++
    if (brace >= end || text[brace] != '{') return null

    val keys = mutableMapOf<String, TextRange>()
    val stack = ArrayDeque<Char>()
    var keyStart = -1

    McFunctionLexer().tokenize(
        text.substring(brace, end),
        brace
    ).forEach { (range, kind) ->
        if (kind != TokenKind.PUNCTUATION)
            return@forEach

        val pos = range.start
        when (val char = text[pos]) {
            '[', '{' -> {
                stack.addLast(if (char == '{') '}' else ']')
                if (stack.size == 1) keyStart = pos + 1
            }

            ']', '}' -> {
                if (stack.removeLastOrNull() != char) return null
                if (stack.isEmpty()) return keys.takeIf { text.substring(pos + 1, end).isBlank() }
            }

            ',' -> if (stack.size == 1) keyStart = pos + 1
            ':' -> if (stack.size == 1 && keyStart >= 0) {
                var last = pos
                while (keyStart < last && text[keyStart].isWhitespace()) keyStart++
                while (keyStart < last && text[last - 1].isWhitespace()) last--
                if (last - keyStart >= 2 &&
                    text[keyStart] in "\"'" &&
                    text[keyStart] == text[last - 1]
                ) {
                    keyStart++
                    last--
                }
                val name = text.substring(keyStart, last)
                if (name.isEmpty() || '\\' in name || '$' in name || name in keys)
                    return null
                keys[name] = TextRange(keyStart, last)
                keyStart = -1
            }
        }
    }
    return null
}
