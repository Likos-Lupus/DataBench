package top.likoslupus.databench.language.completion

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.api.ParsedDocument
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.json.*
import top.likoslupus.databench.language.schema.*

internal class JsonCompletion(
    private val schemas: SchemaRegistry,
) : CompletionProvider {

    private val classifier = DataPackFileClassifier()
    private val parser = JsonDocumentParser()

    private data class Position(
        val range: TextRange,
        val schema: SchemaNode,
        val key: JsonPropertyNode? = null,
        val siblings: Set<String> = emptySet(),
        val value: String? = null,
        val quoted: Boolean = false,
    )

    override fun complete(request: CompletionRequest): Sequence<CompletionItem> {
        val position = locate(request) ?: return emptySequence()
        return if (position.key != null) properties(position, request.smart) else values(
            request,
            position
        )
    }

    override fun documentation(request: CompletionRequest): String? {
        val position = locate(request) ?: return null
        val key = position.key?.key?.value
        if (key != null) {
            val parent = position.schema as? ObjectSchema ?: return null
            val field = parent.properties[key] ?: return null
            return "$key · ${describe(field, key in parent.required)}"
        }
        if (position.value != null) {
            for (schema in alternatives(position.schema).filterIsInstance<StringSchema>()) {
                val target =
                    schema.expected()?.documentation(request, position.range, position.value)
                if (target != null) return target
            }
        }
        return describe(position.schema)
    }

    private fun properties(position: Position, smart: Boolean): Sequence<CompletionItem> =
        sequence {
            val schema = position.schema as? ObjectSchema ?: return@sequence
            val key = position.key ?: return@sequence
            val missing = schema.required - position.siblings
            for ((name, field) in schema.properties) {
                if (name in position.siblings) continue
                val required = name in schema.required
                if (smart && key.key.raw == "\"\"" && missing.isNotEmpty() && !required) continue
                val placeholder =
                    if (key.colon != null || key.value != null) "" else skeleton(field)
                val insert = quote(name) + if (key.colon != null) "" else ": $placeholder"
                yield(
                    CompletionItem(
                        name,
                        insert,
                        position.range,
                        CompletionKind.PROPERTY,
                        if (required) "required · ${type(field)}" else type(field),
                        describe(field, required),
                        if (required) 100 else 70,
                        "schema",
                        caretOffset = insert.length - if (placeholder.isEmpty()) 0 else 1,
                    )
                )
            }
        }

    private fun values(request: CompletionRequest, position: Position): Sequence<CompletionItem> =
        sequence {
            val range = position.range
            fun item(label: String, insert: String, node: SchemaNode, caret: Int = insert.length) =
                CompletionItem(
                    label,
                    insert,
                    range,
                    CompletionKind.VALUE,
                    type(node),
                    describe(node),
                    60,
                    "schema",
                    caret,
                )
            if (!position.quoted && request.smart) {
                for (example in position.schema.documentation?.examples.orEmpty()) {
                    yield(item(example, example, position.schema).copy(priority = 90))
                }
            }
            for (node in alternatives(position.schema)) {
                if (position.quoted && node !is StringSchema) continue
                when (node) {
                    is StringSchema -> {
                        node.enumValues?.forEach { yield(item(it, quote(it), node)) }
                        val expected = node.expected()
                        if (expected != null) {
                            for (candidate in expected.complete(request, range)) {
                                val insert = quote(candidate.insertText)
                                val caret = if (candidate.kind == CompletionKind.NAMESPACE)
                                    insert.length - 1
                                else insert.length
                                yield(candidate.copy(insertText = insert, caretOffset = caret))
                            }
                        } else if (node.enumValues == null && !position.quoted) {
                            yield(item("\"\"", "\"\"", node, 1))
                        }
                    }

                    is BooleanSchema -> {
                        yield(item("true", "true", node))
                        yield(item("false", "false", node))
                    }

                    is NullSchema -> yield(item("null", "null", node))
                    is ObjectSchema, is ArraySchema -> {
                        val insert = skeleton(node)
                        yield(item(insert, insert, node, 1))
                    }

                    else -> Unit
                }
            }
        }

    private fun locate(request: CompletionRequest): Position? {
        if (request.runtime != null &&
            request.runtime.minecraftVersion != schemas.profile.minecraftVersion
        )
            return null
        val descriptor = classifier.classify(request.path)
        val rootSchema = schemas.definitionFor(descriptor)?.schema ?: return null
        val text = request.text
        val offset = request.offset
        val stamp = AnalysisStamp.of(
            text,
            request.path,
            null,
            0,
            request.index.workspaceGeneration,
            request.runtime?.generation,
            schemas.profile,
        )

        fun parse(source: String): JsonSyntaxTree? {
            val parsed = parser.parse(ParseRequest(stamp, descriptor, source, request.cancellation))
            request.cancellation.throwIfCancelled()
            return ((parsed as? ParseResult.Parsed)?.document as? ParsedDocument.Json)?.tree
        }

        val original = parse(text) ?: return null
        val leaf = listOfNotNull(original.nodeAt(offset), original.nodeAt(offset - 1)).firstOrNull {
            it is JsonStringNode ||
                    it is JsonKeyNode ||
                    it is JsonBooleanNode ||
                    it is JsonNumberNode ||
                    it is JsonNullNode
        }
        if (leaf != null) {
            val range = when {
                leaf is JsonKeyNode && !leaf.terminated ||
                        leaf is JsonStringNode && !leaf.terminated ->
                    TextRange(leaf.range.start, offset)

                else -> leaf.range
            }
            return find(original.root ?: return null, rootSchema, range)
        }
        var start = offset
        var end = offset
        while (start > 0 && text[start - 1].isWord()) start--
        while (end < text.length && text[end].isWord()) end++
        val range = TextRange(start, end)
        // A temporary empty string lets the same recovering CST distinguish missing keys from values.
        val tree = parse(text.replaceRange(start, end, "\"\"")) ?: return null
        return find(tree.root ?: return null, rootSchema, range)?.copy(quoted = false)
    }

    private fun find(node: JsonValueNode, schema: SchemaNode, range: TextRange): Position? {
        if (node.range.start == range.start) {
            val string = node as? JsonStringNode
            return Position(range, schema, value = string?.value, quoted = string != null)
        }
        if (range.start !in node.range) return null
        for (alternative in alternatives(schema)) {
            if (node is JsonObjectNode && alternative is ObjectSchema) {
                val field = node.properties.firstOrNull { range.start in it.range } ?: continue
                if (field.key.range.start == range.start) {
                    val siblings = node.properties.filter { it !== field }.mapNotNull {
                        it.key.value
                    }.toSet()
                    return Position(range, alternative, field, siblings)
                }
                val child = alternative.properties[field.key.value] ?: continue
                find(field.value ?: continue, child, range)?.let { return it }
            }
            if (node is JsonArrayNode && alternative is ArraySchema) {
                val child = node.elements.firstOrNull { range.start in it.range } ?: continue
                find(child, alternative.items ?: continue, range)?.let { return it }
            }
        }
        return null
    }

    private fun alternatives(
        schema: SchemaNode,
        seen: Set<SchemaId> = emptySet(),
    ): List<SchemaNode> =
        when (schema) {
            is UnionSchema -> schema.alternatives.flatMap { alternatives(it, seen) }
            is ReferenceSchema -> if (schema.target in seen) emptyList() else {
                schemas.definition(schema.target)?.let {
                    alternatives(it.schema, seen + schema.target)
                }.orEmpty()
            }

            else -> listOf(schema)
        }

    private fun StringSchema.expected(): ExpectedResource? =
        if (resource == null && registryId == null) null
        else ExpectedResource(resource?.expectedKind, registryId, resource?.acceptsTag == true)

    private fun describe(node: SchemaNode, required: Boolean = false): String =
        buildString {
            append(node.documentation?.summary ?: type(node))
            if (required) append(" · required")
            if (node is NumberSchema) {
                node.minimum?.let { append(" · min $it") }
                node.maximum?.let { append(" · max $it") }
            }
            if (node is StringSchema) {
                node.enumValues?.let { append(" · ").append(it.joinToString(", ", limit = 10)) }
                node.minLength?.let { append(" · min length $it") }
            }
            node.documentation?.examples?.firstOrNull()?.let { append(" · ").append(it) }
        }

    private fun type(node: SchemaNode): String =
        when (node) {
            is ObjectSchema -> "object"
            is ArraySchema -> "array"
            is BooleanSchema -> "boolean"
            is NullSchema -> "null"
            is NumberSchema -> if (node.integer) "integer" else "number"
            is StringSchema ->
                node.registryId ?: node.resource?.expectedKind?.name?.lowercase() ?: "string"

            is ReferenceSchema -> node.target.value
            is UnionSchema -> node.alternatives.joinToString(" | ") { type(it) }
            is AnySchema -> "value"
        }

    private fun skeleton(node: SchemaNode): String =
        when (alternatives(node).singleOrNull()) {
            is ObjectSchema -> "{}"
            is ArraySchema -> "[]"
            is StringSchema -> "\"\""
            else -> ""
        }

    private fun Char.isWord(): Boolean =
        isLetterOrDigit() || this == '_' || this == '-'

    private fun quote(value: String): String =
        buildString {
            append('"')
            for (c in value) when (c) {
                '"', '\\' -> append('\\').append(c)
                in '\u0000'..'\u001F' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> append(c)
            }
            append('"')
        }

}
