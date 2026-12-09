package top.likoslupus.databench.language.json

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.ParseIssue

sealed interface JsonNode {

    val range: TextRange

    fun childNodes(): List<JsonNode>

}

sealed interface JsonValueNode : JsonNode

data class JsonPropertyNode(
    override val range: TextRange,
    val key: JsonKeyNode,
    val value: JsonValueNode?,
    val colon: TextRange?,
) : JsonNode {

    override fun childNodes(): List<JsonNode> =
        listOfNotNull(key, value)

}

data class JsonKeyNode(
    override val range: TextRange,
    val raw: String,
    val value: String?,
    val terminated: Boolean,
    val valid: Boolean,
) : JsonNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonObjectNode(
    override val range: TextRange,
    val openBrace: TextRange?,
    val closeBrace: TextRange?,
    val properties: List<JsonPropertyNode>,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = properties

    fun propertiesNamed(name: String): List<JsonPropertyNode> =
        properties.filter { it.key.value == name }

}

data class JsonArrayNode(
    override val range: TextRange,
    val openBracket: TextRange?,
    val closeBracket: TextRange?,
    val elements: List<JsonValueNode>,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = elements

}

data class JsonStringNode(
    override val range: TextRange,
    val raw: String,
    val value: String?,
    val terminated: Boolean,
    val valid: Boolean,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonNumberNode(
    override val range: TextRange,
    val raw: String,
    val valid: Boolean,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonBooleanNode(
    override val range: TextRange,
    val value: Boolean,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonNullNode(
    override val range: TextRange,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonErrorNode(
    override val range: TextRange,
    val raw: String = "",
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonMissingNode(
    override val range: TextRange,
) : JsonValueNode {

    override fun childNodes(): List<JsonNode> = emptyList()

}

data class JsonSyntaxTree(
    val sourceLength: Int,
    val root: JsonValueNode?,
    val issues: List<ParseIssue>,
) {

    init {
        require(sourceLength >= 0) { "sourceLength must not be negative" }
    }

    val range: TextRange
        get() = TextRange(0, sourceLength)

    fun nodeAt(offset: Int): JsonNode? {
        if (offset !in 0..sourceLength) return null
        val rootNode = root ?: return null
        if (offset == sourceLength && rootNode.range.end == sourceLength) {
            return deepest(rootNode, offset, allowEnd = true)
        }
        return deepest(rootNode, offset, allowEnd = false)
    }

    fun valueNodeAt(offset: Int): JsonValueNode? =
        nodeAt(offset) as? JsonValueNode

    fun allNodes(): Sequence<JsonNode> =
        sequence {
            root?.let { yieldAll(walk(it)) }
        }

    private fun deepest(node: JsonNode, offset: Int, allowEnd: Boolean): JsonNode? {
        val contains = if (allowEnd) {
            offset >= node.range.start && offset <= node.range.end
        } else {
            offset >= node.range.start && offset < node.range.end
        }
        if (!contains) return null
        var best: JsonNode = node
        node.childNodes().forEach { child ->
            deepest(child, offset, allowEnd)?.let { candidate ->
                if (candidate.range.length <= best.range.length) {
                    best = candidate
                }
            }
        }
        return best
    }

    private fun walk(node: JsonNode): Sequence<JsonNode> =
        sequence {
            yield(node)
            node.childNodes().forEach { yieldAll(walk(it)) }
        }

}
