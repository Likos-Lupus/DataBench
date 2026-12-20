package top.likoslupus.databench.tooling

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.api.ParsedDocument
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.json.*

internal typealias JsonObject = Map<String, Any?>

internal fun Any?.obj(): JsonObject {
    require(this is Map<*, *> && keys.all { it is String }) { "Expected object" }
    @Suppress("UNCHECKED_CAST")
    return this as JsonObject
}

internal fun JsonObject.string(key: String): String =
    requireNotNull(this[key] as? String) { "Expected string: $key" }

internal fun JsonObject.integer(key: String): Int =
    requireNotNull((this[key] as? Long)?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()) {
        "Expected integer: $key"
    }

internal object Json {

    private val parser = JsonDocumentParser(maxInputCharacters = 16 * 1024 * 1024, maxDepth = 96)
    private val path = requireNotNull(WorkspacePath.parseFull("tool/message.json"))
    private val descriptor = DataPackFileClassifier().classify(path)

    fun parse(text: String): JsonObject {
        val stamp = AnalysisStamp.of(text, path, null, 0, 0, null, MinecraftVersionProfile.current)
        val parsed = parser.parse(ParseRequest(stamp, descriptor, text)) as? ParseResult.Parsed
        require(parsed != null && parsed.issues.isEmpty()) { "Invalid JSON" }
        return value((parsed.document as ParsedDocument.Json).tree.root).obj()
    }

    private fun value(node: JsonNode?): Any? =
        when (node) {
            is JsonStringNode -> node.value
            is JsonNumberNode -> node.raw.toLongOrNull() ?: node.raw.toBigDecimal()
            is JsonBooleanNode -> node.value
            is JsonNullNode -> null
            is JsonObjectNode -> buildMap {
                node.properties.forEach {
                    val key = requireNotNull(it.key.value)
                    require(!containsKey(key)) { "Duplicate JSON property" }
                    put(key, value(it.value))
                }
            }

            is JsonArrayNode -> node.elements.map(::value)
            else -> throw IllegalArgumentException("Malformed JSON value")
        }

    fun encode(value: Any?): String =
        buildString { write(value) }

    private fun StringBuilder.write(value: Any?) {
        when (value) {
            null, is Boolean, is Number -> append(value)
            is String -> {
                append('"')
                for (c in value) when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\t' -> append("\\t")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    else -> if (c < ' ' || c.isSurrogate()) {
                        append("\\u").append(c.code.toString(16).padStart(4, '0'))
                    } else append(c)
                }
                append('"')
            }

            is Map<*, *> -> {
                append('{')
                for ((i, entry) in value.entries.withIndex()) {
                    if (i != 0) append(',')
                    write(entry.key as String)
                    append(':')
                    write(entry.value)
                }
                append('}')
            }

            is Iterable<*> -> {
                append('[')
                for ((i, item) in value.withIndex()) {
                    if (i != 0) append(',')
                    write(item)
                }
                append(']')
            }

            else -> error("Unsupported JSON value")
        }
    }

}
