package top.likoslupus.databench.tooling

import top.likoslupus.databench.language.schema.*

internal class Mcdoc(
    private val input: String,
    private val provenance: SchemaProvenance,
) {

    private var position = 0
    private val references = mutableSetOf<SchemaId>()

    fun convert(): List<SchemaDefinition> {
        val definitions = linkedMapOf<SchemaId, SchemaDefinition>()
        while (peek() != null) {
            val declaration = identifier()
            val id = SchemaId(identifier())
            require(id !in definitions) { "Duplicate MCDoc definition: $id" }
            val schema = when (declaration) {
                "struct" -> structure(1)
                "type" -> {
                    expect('=')
                    type(1)
                }

                else -> unsupported()
            }
            definitions[id] = SchemaDefinition(id, schema, provenance)
        }
        require(definitions.isNotEmpty()) { "No MCDoc definitions" }
        require(definitions.keys.containsAll(references)) {
            "Unknown MCDoc reference: " + (references - definitions.keys)
        }
        return definitions.values.toList()
    }

    private fun type(depth: Int): SchemaNode {
        require(depth <= 32) { "MCDoc definition is too deep" }
        if (accept('[')) return ArraySchema(type(depth + 1)).also { expect(']') }
        if (accept('(')) {
            val alternatives = mutableListOf(type(depth + 1))
            while (accept('|')) alternatives += type(depth + 1)
            expect(')')
            return UnionSchema(alternatives)
        }
        if (peek() == '"') return StringSchema(enumValues = setOf(quoted()))
        return when (val name = identifier()) {
            "boolean" -> BooleanSchema()
            "byte" -> NumberSchema(true, -128.0, 127.0)
            "short" -> NumberSchema(true, -32768.0, 32767.0)
            "int" -> NumberSchema(true, Int.MIN_VALUE.toDouble(), Int.MAX_VALUE.toDouble())
            "long" -> NumberSchema(true, Long.MIN_VALUE.toDouble(), Long.MAX_VALUE.toDouble())
            "double", "float" -> NumberSchema()
            "string" -> StringSchema()
            "struct" -> structure(depth)
            "any" -> AnySchema()
            else -> ReferenceSchema(SchemaId(name).also(references::add))
        }
    }

    private fun structure(depth: Int): ObjectSchema {
        expect('{')
        val properties = sortedMapOf<String, SchemaNode>()
        val required = sortedSetOf<String>()
        while (!accept('}')) {
            val name = if (peek() == '"') quoted() else identifier()
            require(name !in properties) { "Duplicate MCDoc property: $name" }
            if (!accept('?')) required += name
            expect(':')
            properties[name] = type(depth + 1)
            if (!accept(',')) {
                expect('}')
                break
            }
        }
        return ObjectSchema(properties, required, allowUnknownProperties = false)
    }

    private fun identifier(): String {
        val c = peek() ?: unsupported()
        if (!c.isLetter() && c != '_') unsupported()
        val start = position++
        while (position < input.length &&
            (input[position].isLetterOrDigit() || input[position] == '_')
        ) position++
        return input.substring(start, position)
    }

    private fun quoted(): String {
        val start = position
        expect('"')
        while (position < input.length) {
            when (input[position++]) {
                '"' ->
                    return Json.parse("{\"value\":" + input.substring(start, position) + "}")
                            .string("value")

                '\\' -> position++
            }
        }
        unsupported()
    }

    private fun peek(): Char? {
        while (position < input.length) {
            if (input[position].isWhitespace()) position++
            else if (input.startsWith("//", position)) {
                while (position < input.length && input[position] !in "\r\n") position++
            } else break
        }
        return input.getOrNull(position)
    }

    private fun accept(token: Char): Boolean {
        if (peek() != token) return false
        position++
        return true
    }

    private fun expect(token: Char) {
        if (!accept(token)) unsupported()
    }

    private fun unsupported(): Nothing =
        throw IllegalArgumentException(
            "Unsupported or invalid MCDoc syntax at UTF-16 offset $position"
        )

}

internal fun SchemaNode.catalogValue(): JsonObject =
    when (this) {
        is ObjectSchema -> mapOf(
            "type" to "object",
            "properties" to properties.mapValues { it.value.catalogValue() },
            "required" to required,
            "additionalProperties" to allowUnknownProperties,
        )

        is ArraySchema -> mapOf("type" to "array", "items" to items?.catalogValue())
        is NumberSchema -> mapOf(
            "type" to if (integer) "integer" else "number",
            "minimum" to minimum,
            "maximum" to maximum,
        )

        is StringSchema -> mapOf("type" to "string", "enum" to enumValues)
        is BooleanSchema -> mapOf("type" to "boolean")
        is UnionSchema -> mapOf("anyOf" to alternatives.map(SchemaNode::catalogValue))
        is ReferenceSchema -> mapOf("ref" to target.value)
        is AnySchema -> emptyMap()
        is NullSchema -> mapOf("type" to "null")
    }
