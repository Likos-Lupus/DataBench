package top.likoslupus.databench.language.schema

import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.semantic.SymbolKind

@JvmInline
value class SchemaId(val value: String) {

    init {
        require(value.isNotBlank()) { "SchemaId must not be blank" }
    }

    override fun toString(): String = value

}

data class SchemaDocumentation(
    val summary: String,
    val description: String? = null,
    val examples: List<String> = emptyList(),
    val externalReference: String? = null,
) {

    init {
        require(summary.isNotBlank()) { "schema summary must not be blank" }
    }

}

data class ResourceReferenceSchema(
    val expectedKind: SymbolKind,
    val acceptsTag: Boolean = false,
)

sealed interface SchemaNode {

    val documentation: SchemaDocumentation?

}

data class ObjectSchema(
    val properties: Map<String, SchemaNode> = emptyMap(),
    val required: Set<String> = emptySet(),
    val allowUnknownProperties: Boolean = true,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode {

    init {
        require(required.all { it in properties }) {
            "required properties must be declared: ${required - properties.keys}"
        }
    }

}

data class ArraySchema(
    val items: SchemaNode? = null,
    val minItems: Int? = null,
    val maxItems: Int? = null,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode {

    init {
        require(minItems == null || minItems >= 0) { "minItems must not be negative" }
        require(maxItems == null || maxItems >= 0) { "maxItems must not be negative" }
        require(minItems == null || maxItems == null || minItems <= maxItems) {
            "minItems must not exceed maxItems"
        }
    }

}

data class StringSchema(
    val enumValues: Set<String>? = null,
    val pattern: String? = null,
    val minLength: Int? = null,
    val maxLength: Int? = null,
    val resource: ResourceReferenceSchema? = null,
    val registryId: String? = null,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode {

    init {
        require(minLength == null || minLength >= 0) {
            "minLength must not be negative"
        }
        require(maxLength == null || maxLength >= 0) {
            "maxLength must not be negative"
        }
        require(minLength == null || maxLength == null || minLength <= maxLength) {
            "minLength must not exceed maxLength"
        }
        val expression = pattern
        require(expression == null || runCatching { Regex(expression) }.isSuccess) {
            "schema pattern is not a valid regular expression"
        }
    }

}

data class NumberSchema(
    val integer: Boolean = false,
    val minimum: Double? = null,
    val maximum: Double? = null,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode {

    init {
        require(minimum == null || maximum == null || minimum <= maximum) {
            "minimum must not exceed maximum"
        }
    }

}

data class BooleanSchema(
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode

data class NullSchema(
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode

data class UnionSchema(
    val alternatives: List<SchemaNode>,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode {

    init {
        require(alternatives.isNotEmpty()) { "union must contain at least one alternative" }
    }

}

data class ReferenceSchema(
    val target: SchemaId,
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode

data class AnySchema(
    override val documentation: SchemaDocumentation? = null,
) : SchemaNode

data class SchemaProvenance(
    val source: String,
    val version: String,
    val license: String,
    val notes: String,
    val generated: Boolean = false,
) {

    init {
        require(source.isNotBlank()) { "provenance source must not be blank" }
        require(version.isNotBlank()) { "provenance version must not be blank" }
        require(license.isNotBlank()) { "provenance license must not be blank" }
    }

}

data class SchemaDefinition(
    val id: SchemaId,
    val schema: SchemaNode,
    val provenance: SchemaProvenance,
    val resourceKind: ResourceKind? = null,
)
