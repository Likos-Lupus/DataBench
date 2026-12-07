package top.likoslupus.databench.core.document

object TextBoundaries {

    fun previousCodePoint(text: String, offset: Int): Int {
        if (offset <= 0)
            return 0

        var index = offset.coerceAtMost(text.length) - 1
        if (
            index > 0 &&
            Character.isLowSurrogate(text[index]) &&
            Character.isHighSurrogate(text[index - 1])
        ) {
            index--
        }
        return index
    }

    fun nextCodePoint(text: String, offset: Int): Int {
        if (offset >= text.length)
            return text.length

        val index = offset.coerceAtLeast(0)
        return if (
            Character.isHighSurrogate(text[index]) &&
            index + 1 < text.length &&
            Character.isLowSurrogate(text[index + 1])
        ) {
            index + 2
        } else {
            index + 1
        }
    }

    fun normalizeToCodePoint(text: String, offset: Int): Int {
        val index = offset.coerceIn(0, text.length)
        return if (
            index > 0 &&
            index < text.length &&
            Character.isLowSurrogate(text[index]) &&
            Character.isHighSurrogate(text[index - 1])
        ) {
            index - 1
        } else {
            index
        }
    }

    fun previousWord(text: String, offset: Int): Int {
        var index = offset.coerceIn(0, text.length)
        while (index > 0 && !isWordChar(text[index - 1])) {
            index--
        }
        while (index > 0 && isWordChar(text[index - 1])) {
            index--
        }
        return index
    }

    fun nextWord(text: String, offset: Int): Int {
        var index = offset.coerceIn(0, text.length)
        while (index < text.length && isWordChar(text[index])) {
            index++
        }
        while (index < text.length && !isWordChar(text[index])) {
            index++
        }
        return index
    }

    fun wordRange(text: String, offset: Int): TextRange {
        val safeOffset = normalizeToCodePoint(text, offset)
        if (text.isEmpty())
            return TextRange.caret(0)

        var start = safeOffset
        var end = safeOffset
        if (start == text.length) {
            start = previousCodePoint(text, start)
        }
        while (start > 0 && isWordChar(text[start - 1])) {
            start--
        }
        while (end < text.length && isWordChar(text[end])) {
            end++
        }
        if (start == end) {
            end = nextCodePoint(text, end)
        }
        return TextRange(start, end)
    }

    fun fromCodePoint(codePoint: Int): String? =
        when {
            !Character.isValidCodePoint(codePoint) -> null
            Character.isISOControl(codePoint) -> null
            else -> String(Character.toChars(codePoint))
        }

    fun sanitize(text: String): String {
        val result = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val character = text[index]
            when {
                Character.isHighSurrogate(character) -> {
                    if (
                        index + 1 < text.length
                        && Character.isLowSurrogate(text[index + 1])
                    ) {
                        result.append(character).append(text[index + 1])
                        index += 2
                    } else {
                        result.append('\uFFFD')
                        index++
                    }
                }

                Character.isLowSurrogate(character) -> {
                    result.append('\uFFFD')
                    index++
                }

                else -> {
                    result.append(character)
                    index++
                }
            }
        }
        return result.toString()
    }

    fun isWordChar(character: Char): Boolean =
        character.isLetterOrDigit() || character == '_'

}
