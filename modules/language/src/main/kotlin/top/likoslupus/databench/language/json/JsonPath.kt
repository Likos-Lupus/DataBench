package top.likoslupus.databench.language.json

import top.likoslupus.databench.core.document.TextRange

sealed interface JsonPathSegment {

    data class Property(val name: String) : JsonPathSegment

    data class Index(val index: Int) : JsonPathSegment {

        init {
            require(index >= 0) { "array index must not be negative" }
        }

    }

}

/**
 * RFC 6901 JSON Pointer compatible path into a JSON document.
 *
 * Pointer syntax is used for display and schema metadata. Typed segments avoid the ambiguity of
 * concatenated dotted strings, and names containing `/` or `~` round-trip through escaping.
 */
data class JsonPath(
    val segments: List<JsonPathSegment> = emptyList(),
) {

    init {
        segments.forEach { segment ->
            if (segment is JsonPathSegment.Index) {
                require(segment.index >= 0) { "array index must not be negative" }
            }
        }
    }

    fun property(name: String): JsonPath =
        JsonPath(segments + JsonPathSegment.Property(name))

    fun index(index: Int): JsonPath =
        JsonPath(segments + JsonPathSegment.Index(index))

    fun pointer(): String =
        buildString {
            segments.forEach { segment ->
                append('/')
                when (segment) {
                    is JsonPathSegment.Property -> append(escape(segment.name))
                    is JsonPathSegment.Index -> append(segment.index)
                }
            }
        }

    override fun toString(): String =
        pointer()

    companion object {

        val ROOT: JsonPath = JsonPath()

        fun parse(pointer: String): JsonPath? {
            if (pointer.isEmpty()) return ROOT
            if (!pointer.startsWith('/')) return null
            val segments = ArrayList<JsonPathSegment>()
            pointer.substring(1).split('/').forEach { raw ->
                val decoded = unescape(raw) ?: return null
                segments += JsonPathSegment.Property(decoded)
            }
            return JsonPath(segments)
        }

        private fun escape(value: String): String =
            value.replace("~", "~0").replace("/", "~1")

        private fun unescape(value: String): String? {
            val result = StringBuilder()
            var index = 0
            while (index < value.length) {
                val character = value[index]
                if (character == '~') {
                    if (index + 1 >= value.length) return null
                    when (value[index + 1]) {
                        '0' -> result.append('~')
                        '1' -> result.append('/')
                        else -> return null
                    }
                    index += 2
                } else {
                    result.append(character)
                    index++
                }
            }
            return result.toString()
        }

    }

}

sealed interface JsonPathLookup {

    data class Found(val node: JsonValueNode) : JsonPathLookup

    data class Missing(
        val path: JsonPath,
        val parent: JsonNode?,
    ) : JsonPathLookup

    data class Ambiguous(
        val path: JsonPath,
        val candidates: List<JsonNode>,
    ) : JsonPathLookup

}

sealed interface JsonPropertyLookup {

    data class Found(val property: JsonPropertyNode) : JsonPropertyLookup

    data class Missing(val path: JsonPath) : JsonPropertyLookup

    data class Ambiguous(val properties: List<JsonPropertyNode>) : JsonPropertyLookup

}

fun JsonSyntaxTree.lookup(path: JsonPath): JsonPathLookup {
    val rootNode = root ?: return JsonPathLookup.Missing(path, null)
    var current: JsonNode = rootNode
    path.segments.forEachIndexed { index, segment ->
        current = when (segment) {
            is JsonPathSegment.Property -> {
                val objectNode = current as? JsonObjectNode
                if (objectNode == null) {
                    val arrayNode = current as? JsonArrayNode
                    if (arrayNode != null) {
                        val arrayIndex = segment.name.toIntOrNull()
                        val element = arrayIndex?.let { arrayNode.elements.getOrNull(it) }
                        if (element == null) return JsonPathLookup.Missing(path, current)
                        current = element
                        if (index == path.segments.lastIndex) {
                            return JsonPathLookup.Found(current)
                        }
                        return@forEachIndexed
                    }
                    return JsonPathLookup.Missing(path, current)
                }
                val matches = objectNode.propertiesNamed(segment.name)
                when {
                    matches.isEmpty() -> return JsonPathLookup.Missing(path, current)
                    matches.size > 1 -> return JsonPathLookup.Ambiguous(path, matches)
                    else -> matches.single().value
                        ?: return JsonPathLookup.Missing(path, matches.single())
                }
            }

            is JsonPathSegment.Index -> {
                val arrayNode = current as? JsonArrayNode
                    ?: return JsonPathLookup.Missing(path, current)
                arrayNode.elements.getOrNull(segment.index)
                    ?: return JsonPathLookup.Missing(path, current)
            }
        }
        if (index == path.segments.lastIndex) {
            return JsonPathLookup.Found(current)
        }
    }
    return JsonPathLookup.Found(rootNode)
}

fun JsonSyntaxTree.property(path: JsonPath): JsonPropertyLookup {
    if (path.segments.isEmpty()) return JsonPropertyLookup.Missing(path)
    val last = path.segments.last()
    if (last !is JsonPathSegment.Property) return JsonPropertyLookup.Missing(path)
    val parentPath = JsonPath(path.segments.dropLast(1))
    val parent = when (val result = lookup(parentPath)) {
        is JsonPathLookup.Found -> result.node
        is JsonPathLookup.Missing -> return JsonPropertyLookup.Missing(path)
        is JsonPathLookup.Ambiguous -> return JsonPropertyLookup.Ambiguous(
            result.candidates.filterIsInstance<JsonPropertyNode>()
        )
    }
    val objectNode = parent as? JsonObjectNode
        ?: return JsonPropertyLookup.Missing(path)
    val matches = objectNode.propertiesNamed(last.name)
    return when {
        matches.isEmpty() -> JsonPropertyLookup.Missing(path)
        matches.size > 1 -> JsonPropertyLookup.Ambiguous(matches)
        else -> JsonPropertyLookup.Found(matches.single())
    }
}

data class JsonRangeMapping(
    val keyRange: TextRange?,
    val valueRange: TextRange?,
    val propertyRange: TextRange?,
)

fun JsonSyntaxTree.rangeOf(path: JsonPath): JsonRangeMapping =
    when (val property = property(path)) {
        is JsonPropertyLookup.Found -> JsonRangeMapping(
            keyRange = property.property.key.range,
            valueRange = property.property.value?.range,
            propertyRange = property.property.range,
        )

        is JsonPropertyLookup.Ambiguous -> JsonRangeMapping(
            keyRange = property.properties.firstOrNull()?.key?.range,
            valueRange = property.properties.firstOrNull()?.value?.range,
            propertyRange = property.properties.firstOrNull()?.range,
        )

        is JsonPropertyLookup.Missing -> JsonRangeMapping(null, null, null)
    }

fun JsonSyntaxTree.smallestNodeAt(offset: Int): JsonNode? =
    nodeAt(offset)
