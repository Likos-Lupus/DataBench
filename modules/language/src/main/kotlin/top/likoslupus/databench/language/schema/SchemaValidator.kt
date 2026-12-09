package top.likoslupus.databench.language.schema

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.json.*
import top.likoslupus.databench.language.semantic.ResourceId

data class SchemaViolation(
    val code: String,
    val schemaId: SchemaId,
    val schemaKind: ResourceKind?,
    val path: JsonPath,
    val range: TextRange?,
    val message: String,
    val severity: IssueSeverity = IssueSeverity.ERROR,
    val relatedRanges: List<TextRange> = emptyList(),
    val details: Map<String, String> = emptyMap(),
) {

    init {
        require(code.isNotBlank()) { "violation code must not be blank" }
        require(message.isNotBlank()) { "violation message must not be blank" }
    }

}

class SchemaValidator(
    private val maxIssues: Int = DEFAULT_MAX_ISSUES,
) {

    fun validate(
        definition: SchemaDefinition,
        tree: JsonSyntaxTree,
        registry: SchemaRegistry,
        cancellation: CancellationToken = CancellationToken.NONE,
    ): List<SchemaViolation> {
        cancellation.throwIfCancelled()
        val context = Context(definition, registry, cancellation)
        val root = tree.root ?: return emptyList()
        validateNode(root, definition.schema, JsonPath.ROOT, context, HashSet())
        return context.issues
                .sortedWith(
                    compareBy<SchemaViolation>(
                        { it.range?.start ?: -1 },
                        { it.range?.end ?: -1 },
                        { it.code },
                        { it.path.pointer() },
                    )
                )
    }

    private fun validateNode(
        node: JsonValueNode,
        schema: SchemaNode,
        path: JsonPath,
        context: Context,
        references: MutableSet<SchemaId>,
    ) {
        context.cancellation.throwIfCancelled()
        if (context.issues.size >= maxIssues) return
        if (node is JsonErrorNode || node is JsonMissingNode) return

        when (schema) {
            is AnySchema -> Unit
            is ReferenceSchema -> {
                if (!references.add(schema.target)) {
                    context.add(
                        code = "schema.reference-cycle",
                        path = path,
                        range = node.range,
                        message = "Schema reference cycle at ${schema.target}.",
                    )
                    return
                }
                val target = context.registry.definition(schema.target)
                if (target == null) {
                    context.add(
                        code = "schema.unknown-reference",
                        path = path,
                        range = node.range,
                        message = "Unknown schema definition ${schema.target}.",
                    )
                } else {
                    validateNode(node, target.schema, path, context, references)
                }
                references.remove(schema.target)
            }

            is UnionSchema -> validateUnion(node, schema, path, context, references)

            is ObjectSchema -> {
                val objectNode = node as? JsonObjectNode
                if (objectNode == null) {
                    expected(context, path, node, "object")
                    return
                }
                validateObject(objectNode, schema, path, context, references)
            }

            is ArraySchema -> {
                val arrayNode = node as? JsonArrayNode
                if (arrayNode == null) {
                    expected(context, path, node, "array")
                    return
                }
                validateArray(arrayNode, schema, path, context, references)
            }

            is StringSchema -> {
                val stringNode = node as? JsonStringNode
                if (stringNode == null) {
                    expected(context, path, node, "string")
                    return
                }
                validateString(stringNode, schema, path, context)
            }

            is NumberSchema -> {
                val numberNode = node as? JsonNumberNode
                if (numberNode == null) {
                    expected(context, path, node, "number")
                    return
                }
                validateNumber(numberNode, schema, path, context)
            }

            is BooleanSchema -> {
                if (node !is JsonBooleanNode) expected(context, path, node, "boolean")
            }

            is NullSchema -> {
                if (node !is JsonNullNode) expected(context, path, node, "null")
            }
        }
    }

    private fun validateUnion(
        node: JsonValueNode,
        schema: UnionSchema,
        path: JsonPath,
        context: Context,
        references: MutableSet<SchemaId>,
    ) {
        schema.alternatives.forEach { alternative ->
            val branch = Context(context.definition, context.registry, context.cancellation)
            validateNode(node, alternative, path, branch, HashSet(references))
            if (branch.issues.none { it.severity == IssueSeverity.ERROR }) {
                context.issues += branch.issues
                return
            }
        }
        context.add(
            code = "schema.no-matching-union",
            path = path,
            range = node.range,
            message = "Value does not match any allowed schema alternative.",
            details = mapOf(
                "alternatives" to schema.alternatives.joinToString(",") {
                    it::class.simpleName ?: "unknown"
                }
            ),
        )
    }

    private fun validateObject(
        node: JsonObjectNode,
        schema: ObjectSchema,
        path: JsonPath,
        context: Context,
        references: MutableSet<SchemaId>,
    ) {
        val knownNames = node.properties.mapNotNull { it.key.value }
        schema.required.forEach { required ->
            if (required !in knownNames) {
                val insertion = node.closeBrace?.start ?: node.range.end
                context.add(
                    code = "schema.missing-required",
                    path = path.property(required),
                    range = TextRange.caret(insertion),
                    message = "Missing required property '$required'.",
                    details = mapOf("property" to required),
                )
            }
        }

        val duplicates = node.properties
                .mapNotNull { property ->
                    property.key.value?.let { it to property }
                }
                .groupBy({ it.first }, { it.second })
                .filterValues { it.size > 1 }

        duplicates.forEach { (name, properties) ->
            val first = properties.first()
            properties.drop(1).forEach { duplicate ->
                context.add(
                    code = "schema.duplicate-property",
                    path = path.property(name),
                    range = duplicate.key.range,
                    message = "Duplicate property '$name'.",
                    severity = IssueSeverity.WARNING,
                    relatedRanges = listOf(first.key.range),
                    details = mapOf("property" to name),
                )
            }
        }

        node.properties.forEach { property ->
            val name = property.key.value
            if (name == null) return@forEach
            val propertySchema = schema.properties[name]
            if (propertySchema == null) {
                if (!schema.allowUnknownProperties) {
                    context.add(
                        code = "schema.unknown-property",
                        path = path.property(name),
                        range = property.key.range,
                        message = "Unknown property '$name'.",
                        details = mapOf("property" to name),
                    )
                }
                return@forEach
            }
            val value = property.value ?: return@forEach
            validateNode(value, propertySchema, path.property(name), context, references)
        }
    }

    private fun validateArray(
        node: JsonArrayNode,
        schema: ArraySchema,
        path: JsonPath,
        context: Context,
        references: MutableSet<SchemaId>,
    ) {
        schema.minItems?.let { minimum ->
            if (node.elements.size < minimum) {
                context.add(
                    code = "schema.too-few-items",
                    path = path,
                    range = node.range,
                    message = "Array must contain at least $minimum item(s).",
                )
            }
        }
        schema.maxItems?.let { maximum ->
            if (node.elements.size > maximum) {
                context.add(
                    code = "schema.too-many-items",
                    path = path,
                    range = node.range,
                    message = "Array must contain at most $maximum item(s).",
                )
            }
        }
        val itemSchema = schema.items ?: return
        node.elements.forEachIndexed { index, element ->
            validateNode(element, itemSchema, path.index(index), context, references)
        }
    }

    private fun validateString(
        node: JsonStringNode,
        schema: StringSchema,
        path: JsonPath,
        context: Context,
    ) {
        val value = node.value ?: return
        if (schema.enumValues != null && value !in schema.enumValues) {
            context.add(
                code = "schema.enum",
                path = path,
                range = node.range,
                message = "Value must be one of ${schema.enumValues.joinToString(", ")}.",
                details = mapOf("value" to value),
            )
        }
        schema.minLength?.let { minimum ->
            if (value.length < minimum) {
                context.add(
                    code = "schema.string-too-short",
                    path = path,
                    range = node.range,
                    message = "String must contain at least $minimum character(s).",
                )
            }
        }
        schema.maxLength?.let { maximum ->
            if (value.length > maximum) {
                context.add(
                    code = "schema.string-too-long",
                    path = path,
                    range = node.range,
                    message = "String must contain at most $maximum character(s).",
                )
            }
        }
        schema.pattern?.let { pattern ->
            if (!Regex(pattern).matches(value)) {
                context.add(
                    code = "schema.pattern",
                    path = path,
                    range = node.range,
                    message = "String does not match the required pattern.",
                    details = mapOf("pattern" to pattern),
                )
            }
        }
        schema.registryId?.let { registryId ->
            if (ResourceId.parse(value) == null) {
                context.add(
                    code = "schema.invalid-registry-id",
                    path = path,
                    range = node.range,
                    message = "Invalid registry identifier for $registryId.",
                )
            }
        }
        schema.resource?.let { reference ->
            val isTag = reference.acceptsTag && value.startsWith("#")
            val idText = if (isTag) value.substring(1) else value
            if (ResourceId.parse(idText) == null) {
                context.add(
                    code = "schema.invalid-resource-id",
                    path = path,
                    range = node.range,
                    message = "Invalid resource identifier: $value",
                )
            }
        }
    }

    private fun validateNumber(
        node: JsonNumberNode,
        schema: NumberSchema,
        path: JsonPath,
        context: Context,
    ) {
        if (!node.valid) return
        if (schema.integer && !INTEGER.matches(node.raw)) {
            context.add(
                code = "schema.expected-integer",
                path = path,
                range = node.range,
                message = "Number must be an integer.",
            )
            return
        }
        val value = node.raw.toDoubleOrNull() ?: return
        schema.minimum?.let { minimum ->
            if (value < minimum) {
                context.add(
                    code = "schema.number-too-small",
                    path = path,
                    range = node.range,
                    message = "Number must be at least $minimum.",
                )
            }
        }
        schema.maximum?.let { maximum ->
            if (value > maximum) {
                context.add(
                    code = "schema.number-too-large",
                    path = path,
                    range = node.range,
                    message = "Number must be at most $maximum.",
                )
            }
        }
    }

    private fun expected(
        context: Context,
        path: JsonPath,
        node: JsonValueNode,
        expected: String,
    ) {
        context.add(
            code = "schema.expected-$expected",
            path = path,
            range = node.range,
            message = "Expected a JSON $expected.",
        )
    }

    private class Context(
        val definition: SchemaDefinition,
        val registry: SchemaRegistry,
        val cancellation: CancellationToken,
        val issues: MutableList<SchemaViolation> = ArrayList(),
    ) {

        fun add(
            code: String,
            path: JsonPath,
            range: TextRange?,
            message: String,
            severity: IssueSeverity = IssueSeverity.ERROR,
            relatedRanges: List<TextRange> = emptyList(),
            details: Map<String, String> = emptyMap(),
        ) {
            cancellation.throwIfCancelled()
            issues += SchemaViolation(
                code = code,
                schemaId = definition.id,
                schemaKind = definition.resourceKind,
                path = path,
                range = range,
                message = message,
                severity = severity,
                relatedRanges = relatedRanges,
                details = details,
            )
        }

    }

    private companion object {

        const val DEFAULT_MAX_ISSUES = 500
        val INTEGER = Regex("-?(?:0|[1-9][0-9]*)")

    }

}
