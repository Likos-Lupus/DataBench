package top.likoslupus.databench.language.json

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import java.util.concurrent.CancellationException

class JsonDocumentParser(
    private val maxInputCharacters: Int = DEFAULT_MAX_INPUT_CHARACTERS,
    private val maxDepth: Int = DEFAULT_MAX_DEPTH,
) : DocumentParser {

    override val languageId: LanguageId = LanguageId.JSON

    override fun supports(descriptor: ResourceFileDescriptor): Boolean =
        descriptor.language == LanguageId.JSON

    override fun parse(request: ParseRequest): ParseResult {
        if (!supports(request.descriptor)) {
            return ParseResult.Unsupported(
                request.stamp,
                request.descriptor,
                "not a JSON descriptor",
            )
        }
        if (request.text.length > maxInputCharacters) {
            return ParseResult.Unsupported(
                request.stamp,
                request.descriptor,
                "document exceeds the $maxInputCharacters character analysis limit",
            )
        }

        return try {
            val tokenization = JsonTokenizer(request.text, request.cancellation).tokenize()
            if (request.cancellation.isCancellationRequested()) {
                return ParseResult.Cancelled(request.stamp, request.descriptor)
            }
            val issues = ArrayList<ParseIssue>(tokenization.issues)
            val parser = JsonParser(
                source = request.text,
                tokens = tokenization.tokens,
                cancellation = request.cancellation,
                maxDepth = maxDepth,
                issues = issues,
            )
            val root = parser.parseDocument()
            val sorted = issues
                    .map { it.copy(range = it.range.clamp(request.text.length)) }
                    .sortedWith(
                        compareBy(
                            { it.range.start },
                            { it.range.end },
                            { it.code })
                    )
            ParseResult.Parsed(
                stamp = request.stamp,
                descriptor = request.descriptor,
                document = ParsedDocument.Json(
                    JsonSyntaxTree(
                        sourceLength = request.text.length,
                        root = root,
                        issues = sorted,
                    )
                ),
                issues = sorted,
            )
        } catch (_: CancellationException) {
            ParseResult.Cancelled(request.stamp, request.descriptor)
        } catch (exception: Exception) {
            ParseResult.Failed(
                request.stamp,
                request.descriptor,
                AnalysisFailure.from(exception),
            )
        }
    }

    companion object {

        const val DEFAULT_MAX_INPUT_CHARACTERS: Int = 4 * 1024 * 1024
        const val DEFAULT_MAX_DEPTH: Int = 256

    }

}

private enum class JsonTokenType {

    LEFT_BRACE,
    RIGHT_BRACE,
    LEFT_BRACKET,
    RIGHT_BRACKET,
    COLON,
    COMMA,
    STRING,
    NUMBER,
    TRUE,
    FALSE,
    NULL,
    INVALID,
    END,

}

private data class JsonToken(
    val type: JsonTokenType,
    val range: TextRange,
    val raw: String = "",
    val value: String? = null,
    val terminated: Boolean = true,
    val valid: Boolean = true,
)

private data class JsonTokenization(
    val tokens: List<JsonToken>,
    val issues: List<ParseIssue>,
)

private class JsonTokenizer(
    private val source: String,
    private val cancellation: CancellationToken,
) {

    private val tokens = ArrayList<JsonToken>()
    private val issues = ArrayList<ParseIssue>()
    private var index = 0

    fun tokenize(): JsonTokenization {
        while (index < source.length) {
            if (tokens.size % 1024 == 0) cancellation.throwIfCancelled()
            val character = source[index]
            when {
                character == '{' -> single(JsonTokenType.LEFT_BRACE)
                character == '}' -> single(JsonTokenType.RIGHT_BRACE)
                character == '[' -> single(JsonTokenType.LEFT_BRACKET)
                character == ']' -> single(JsonTokenType.RIGHT_BRACKET)
                character == ':' -> single(JsonTokenType.COLON)
                character == ',' -> single(JsonTokenType.COMMA)
                character == '"' -> string()
                character == '-' || character.isDigit() -> number()
                character == 't' || character == 'f' || character == 'n' -> keyword()
                character.isWhitespace() -> index++
                else -> unexpectedCharacter()
            }
        }
        tokens += JsonToken(JsonTokenType.END, TextRange.caret(source.length))
        return JsonTokenization(tokens, issues)
    }

    private fun single(type: JsonTokenType) {
        tokens += JsonToken(type, TextRange(index, index + 1))
        index++
    }

    private fun string() {
        val start = index
        index++
        val decoded = StringBuilder()
        var terminated = false
        var valid = true

        while (index < source.length) {
            if (index % 1024 == 0) cancellation.throwIfCancelled()
            val character = source[index]
            when {
                character == '"' -> {
                    index++
                    terminated = true
                }

                character == '\\' -> {
                    if (index + 1 >= source.length) {
                        valid = false
                        index = source.length
                    } else {
                        val escapeStart = index
                        when (val escape = source[index + 1]) {
                            '"', '\\', '/' -> {
                                decoded.append(escape)
                                index += 2
                            }

                            'b' -> {
                                decoded.append('\b')
                                index += 2
                            }

                            'f' -> {
                                decoded.append('\u000C')
                                index += 2
                            }

                            'n' -> {
                                decoded.append('\n')
                                index += 2
                            }

                            'r' -> {
                                decoded.append('\r')
                                index += 2
                            }

                            't' -> {
                                decoded.append('\t')
                                index += 2
                            }

                            'u' -> {
                                val end = minOf(index + 6, source.length)
                                val digits = source.substring(index + 2, end)
                                if (digits.length == 4 && digits.all { it.isHexDigit() }) {
                                    decoded.append(digits.toInt(16).toChar())
                                    index = end
                                } else {
                                    issue(
                                        "json.invalid-unicode-escape",
                                        "Unicode escape must contain four hexadecimal digits.",
                                        TextRange(escapeStart, end),
                                    )
                                    decoded.append('\uFFFD')
                                    valid = false
                                    index = end
                                }
                            }

                            else -> {
                                issue(
                                    "json.invalid-escape",
                                    "Invalid escape sequence \\\\$escape.",
                                    TextRange(escapeStart, minOf(escapeStart + 2, source.length)),
                                )
                                decoded.append(escape)
                                valid = false
                                index += 2
                            }
                        }
                    }
                }

                character.code < 0x20 -> {
                    issue(
                        "json.control-character",
                        "Unescaped control character in string.",
                        TextRange(index, index + 1),
                    )
                    decoded.append(character)
                    valid = false
                    index++
                }

                else -> {
                    decoded.append(character)
                    index++
                }
            }
            if (terminated) break
        }

        if (!terminated) {
            issue(
                "json.unterminated-string",
                "String is not terminated.",
                TextRange.caret(source.length),
                TextRange(start, source.length),
            )
            valid = false
        }

        tokens += JsonToken(
            type = JsonTokenType.STRING,
            range = TextRange(start, index),
            raw = source.substring(start, index),
            value = if (valid) decoded.toString() else null,
            terminated = terminated,
            valid = valid,
        )
    }

    private fun number() {
        val start = index
        var valid = true
        var problem: String? = null

        if (source[index] == '-') {
            index++
            if (index >= source.length || !source[index].isDigit()) {
                valid = false
                problem = "A number must contain digits after the minus sign."
            }
        }

        if (index < source.length && source[index].isDigit()) {
            if (source[index] == '0') {
                index++
                if (index < source.length && source[index].isDigit()) {
                    valid = false
                    problem = "A number must not contain leading zeroes."
                }
            }
            while (index < source.length && source[index].isDigit()) index++
        } else if (valid) {
            valid = false
            problem = "A number must contain an integer part."
        }

        if (index < source.length && source[index] == '.') {
            index++
            if (index >= source.length || !source[index].isDigit()) {
                valid = false
                problem = "A fraction must contain at least one digit."
            }
            while (index < source.length && source[index].isDigit()) index++
        }

        if (index < source.length && (source[index] == 'e' || source[index] == 'E')) {
            index++
            if (index < source.length && (source[index] == '+' || source[index] == '-')) index++
            if (index >= source.length || !source[index].isDigit()) {
                valid = false
                problem = "An exponent must contain at least one digit."
            }
            while (index < source.length && source[index].isDigit()) index++
        }

        if (index < source.length && !source[index].isValueDelimiter()) {
            while (index < source.length && !source[index].isValueDelimiter()) index++
            valid = false
            problem = "Invalid character in number."
        }

        if (!valid) {
            issue(
                "json.malformed-number",
                problem ?: "Malformed number.",
                TextRange(start, index),
            )
        }

        tokens += JsonToken(
            type = JsonTokenType.NUMBER,
            range = TextRange(start, index),
            raw = source.substring(start, index),
            valid = valid,
        )
    }

    private fun keyword() {
        val start = index
        while (index < source.length && source[index].isLetterOrDigit()) index++
        val raw = source.substring(start, index)
        val type = when (raw) {
            "true" -> JsonTokenType.TRUE
            "false" -> JsonTokenType.FALSE
            "null" -> JsonTokenType.NULL
            else -> JsonTokenType.INVALID
        }
        if (type == JsonTokenType.INVALID) {
            issue(
                "json.invalid-literal",
                "Expected true, false or null.",
                TextRange(start, index),
            )
        }
        tokens += JsonToken(type, TextRange(start, index), raw = raw)
    }

    private fun unexpectedCharacter() {
        val start = index
        val codePoint = source.codePointAt(index)
        index += Character.charCount(codePoint)
        issue(
            "json.unexpected-character",
            "Unexpected character in JSON input.",
            TextRange(start, index),
        )
        tokens += JsonToken(
            type = JsonTokenType.INVALID,
            range = TextRange(start, index),
            raw = source.substring(start, index),
            valid = false,
        )
    }

    private fun issue(
        code: String,
        message: String,
        range: TextRange,
        relatedRange: TextRange? = null,
    ) {
        issues += ParseIssue(
            code = code,
            message = message,
            range = range,
            severity = IssueSeverity.ERROR,
            category = IssueCategory.SYNTAX,
            relatedRange = relatedRange,
            source = "json",
        )
    }

    private fun Char.isHexDigit(): Boolean =
        this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    private fun Char.isValueDelimiter(): Boolean =
        this == ',' || this == ']' || this == '}' || isWhitespace()

}

private class JsonParser(
    private val source: String,
    private val tokens: List<JsonToken>,
    private val cancellation: CancellationToken,
    private val maxDepth: Int,
    private val issues: MutableList<ParseIssue>,
) {

    private var index = 0

    fun parseDocument(): JsonValueNode? {
        val first = peek()
        if (first.type == JsonTokenType.END) {
            issue(
                "json.expected-value",
                "Empty document: expected a JSON value.",
                TextRange.caret(0),
            )
            return null
        }

        val root = parseValue(0)
        if (peek().type != JsonTokenType.END) {
            val token = peek()
            issue(
                "json.trailing-content",
                "Unexpected content after the root value.",
                token.range,
            )
            index = tokens.lastIndex
        }
        return root
    }

    private fun parseValue(depth: Int): JsonValueNode {
        cancellation.throwIfCancelled()
        val token = peek()
        if (depth > maxDepth) {
            issue(
                "json.max-depth",
                "JSON nesting exceeds the supported depth of $maxDepth.",
                token.range,
            )
            return skipNestedValue()
        }
        return when (token.type) {
            JsonTokenType.STRING -> {
                advance()
                JsonStringNode(
                    range = token.range,
                    raw = token.raw,
                    value = token.value,
                    terminated = token.terminated,
                    valid = token.valid,
                )
            }

            JsonTokenType.NUMBER -> {
                advance()
                JsonNumberNode(token.range, token.raw, token.valid)
            }

            JsonTokenType.TRUE -> {
                advance()
                JsonBooleanNode(token.range, true)
            }

            JsonTokenType.FALSE -> {
                advance()
                JsonBooleanNode(token.range, false)
            }

            JsonTokenType.NULL -> {
                advance()
                JsonNullNode(token.range)
            }

            JsonTokenType.LEFT_BRACE -> parseObject(depth)
            JsonTokenType.LEFT_BRACKET -> parseArray(depth)
            else -> {
                if (token.type != JsonTokenType.END) {
                    issue(
                        "json.expected-value",
                        "Expected a JSON value.",
                        token.range,
                    )
                    advance()
                } else {
                    issue(
                        "json.expected-value",
                        "Expected a JSON value.",
                        TextRange.caret(source.length),
                    )
                }
                JsonErrorNode(token.range, token.raw)
            }
        }
    }

    private fun parseObject(depth: Int): JsonObjectNode {
        val openToken = advance()
        val openBrace = openToken.range
        val properties = ArrayList<JsonPropertyNode>()
        var closeBrace: TextRange? = null

        while (true) {
            cancellation.throwIfCancelled()
            val token = peek()
            when (token.type) {
                JsonTokenType.RIGHT_BRACE -> {
                    closeBrace = advance().range
                    break
                }

                JsonTokenType.END -> {
                    issue(
                        "json.missing-closing-brace",
                        "Object is not closed.",
                        TextRange.caret(source.length),
                    )
                    break
                }

                JsonTokenType.COMMA -> {
                    issue(
                        "json.unexpected-comma",
                        "Expected a property name.",
                        token.range,
                    )
                    advance()
                }

                JsonTokenType.STRING -> {
                    properties += parseProperty(depth)
                }

                else -> {
                    issue(
                        "json.expected-property-name",
                        "Expected a quoted property name.",
                        token.range,
                    )
                    advance()
                }
            }
        }

        val end = closeBrace?.end ?: properties.lastOrNull()?.range?.end ?: openBrace.end
        return JsonObjectNode(
            range = TextRange(openBrace.start, maxOf(openBrace.end, end)),
            openBrace = openBrace,
            closeBrace = closeBrace,
            properties = properties,
        )
    }

    private fun parseProperty(depth: Int): JsonPropertyNode {
        val keyToken = advance()
        val key = JsonKeyNode(
            range = keyToken.range,
            raw = keyToken.raw,
            value = keyToken.value,
            terminated = keyToken.terminated,
            valid = keyToken.valid,
        )

        var colon: TextRange? = null
        if (peek().type == JsonTokenType.COLON) {
            colon = advance().range
        } else {
            issue(
                "json.missing-colon",
                "Expected ':' after property name.",
                TextRange.caret(key.range.end),
            )
        }

        val next = peek()
        val value = when (next.type) {
            JsonTokenType.COMMA,
            JsonTokenType.RIGHT_BRACE,
            JsonTokenType.END,
                -> {
                val insertion = TextRange.caret(colon?.end ?: key.range.end)
                issue(
                    "json.missing-value",
                    "Property has no value.",
                    insertion,
                )
                null
            }

            else -> parseValue(depth + 1)
        }

        val end = value?.range?.end ?: colon?.end ?: key.range.end
        val property = JsonPropertyNode(
            range = TextRange(key.range.start, maxOf(key.range.end, end)),
            key = key,
            value = value,
            colon = colon,
        )

        val after = peek()
        when (after.type) {
            JsonTokenType.COMMA -> advance()
            JsonTokenType.RIGHT_BRACE, JsonTokenType.END -> Unit
            else -> issue(
                "json.missing-comma",
                "Expected ',' or '}' after property.",
                after.range,
            )
        }
        return property
    }

    private fun parseArray(depth: Int): JsonArrayNode {
        val openToken = advance()
        val openBracket = openToken.range
        val elements = ArrayList<JsonValueNode>()
        var closeBracket: TextRange? = null

        while (true) {
            cancellation.throwIfCancelled()
            val token = peek()
            when (token.type) {
                JsonTokenType.RIGHT_BRACKET -> {
                    closeBracket = advance().range
                    break
                }

                JsonTokenType.END -> {
                    issue(
                        "json.missing-closing-bracket",
                        "Array is not closed.",
                        TextRange.caret(source.length),
                    )
                    break
                }

                JsonTokenType.COMMA -> {
                    issue(
                        "json.unexpected-comma",
                        "Expected an array element.",
                        token.range,
                    )
                    advance()
                }

                else -> {
                    val element = parseValue(depth + 1)
                    elements += element
                    val after = peek()
                    when (after.type) {
                        JsonTokenType.COMMA -> advance()
                        JsonTokenType.RIGHT_BRACKET, JsonTokenType.END -> Unit
                        else -> issue(
                            "json.missing-comma",
                            "Expected ',' or ']' after array element.",
                            after.range,
                        )
                    }
                }
            }
        }

        val end = closeBracket?.end ?: elements.lastOrNull()?.range?.end ?: openBracket.end
        return JsonArrayNode(
            range = TextRange(openBracket.start, maxOf(openBracket.end, end)),
            openBracket = openBracket,
            closeBracket = closeBracket,
            elements = elements,
        )
    }

    private fun skipNestedValue(): JsonValueNode {
        val start = peek().range.start
        var end = start
        var depth = 0
        while (true) {
            val token = peek()
            if (token.type == JsonTokenType.END) break
            advance()
            end = token.range.end
            when (token.type) {
                JsonTokenType.LEFT_BRACE, JsonTokenType.LEFT_BRACKET -> depth++
                JsonTokenType.RIGHT_BRACE, JsonTokenType.RIGHT_BRACKET -> {
                    if (depth > 0) depth--
                    if (depth == 0) break
                }

                else -> if (depth == 0) break
            }
        }
        return JsonErrorNode(TextRange(start, end))
    }

    private fun peek(): JsonToken =
        tokens[index.coerceIn(0, tokens.lastIndex)]

    private fun advance(): JsonToken {
        val token = peek()
        if (index < tokens.lastIndex) index++
        return token
    }

    private fun issue(
        code: String,
        message: String,
        range: TextRange,
        relatedRange: TextRange? = null,
    ) {
        issues += ParseIssue(
            code = code,
            message = message,
            range = range,
            severity = IssueSeverity.ERROR,
            category = IssueCategory.SYNTAX,
            relatedRange = relatedRange,
            source = "json",
        )
    }

}
