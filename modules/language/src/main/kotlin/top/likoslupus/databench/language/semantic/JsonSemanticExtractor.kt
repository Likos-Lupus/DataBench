package top.likoslupus.databench.language.semantic

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.IssueCategory
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.api.ParseIssue
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.json.*
import top.likoslupus.databench.language.schema.*

data class JsonSemanticResult(
    val declarations: List<SymbolDeclaration>,
    val references: List<SymbolReference>,
    val issues: List<ParseIssue>,
)

object JsonSemanticExtractor {

    fun extract(
        stamp: AnalysisStamp,
        descriptor: ResourceFileDescriptor,
        tree: JsonSyntaxTree,
        schemaDefinition: SchemaDefinition?,
        schemaRegistry: SchemaRegistry,
    ): JsonSemanticResult {
        val sourceVersion = stamp.toSourceVersion()
        val declarations = ArrayList<SymbolDeclaration>()
        val references = ArrayList<SymbolReference>()
        val issues = ArrayList<ParseIssue>()
        val emitted = HashSet<ReferenceKey>()

        declaration(descriptor, sourceVersion)?.let { declarations += it }

        val root = tree.root
        if (root != null && schemaDefinition != null) {
            walk(
                node = root,
                schema = schemaDefinition.schema,
                path = JsonPath.ROOT,
                descriptor = descriptor,
                sourceVersion = sourceVersion,
                registry = schemaRegistry,
                references = references,
                issues = issues,
                emitted = emitted,
                referencesInProgress = HashSet(),
            )
        }

        return JsonSemanticResult(
            declarations = declarations,
            references = references,
            issues = issues,
        )
    }

    private fun declaration(
        descriptor: ResourceFileDescriptor,
        sourceVersion: SourceVersion,
    ): SymbolDeclaration? {
        if (descriptor.kind == ResourceKind.PACK_METADATA || descriptor.kind == ResourceKind.UNKNOWN) {
            return null
        }
        val kind = descriptor.kind.toSymbolKind() ?: return null
        val namespace = descriptor.namespace ?: return null
        val resourcePath = descriptor.resourcePath ?: return null
        val id = ResourceId.of(namespace, resourcePath) ?: return null
        val isFunctionTag = descriptor.isTag && descriptor.kind == ResourceKind.FUNCTION
        val symbolKind = if (isFunctionTag) SymbolKind.FUNCTION_TAG else kind
        val symbolId = if (descriptor.isTag) SymbolId.tag(kind, id)
        else SymbolId.resource(kind, id)
        return SymbolDeclaration(
            symbolId = symbolId,
            kind = symbolKind,
            path = descriptor.path,
            packId = descriptor.path.packId,
            range = TextRange.caret(0),
            sourceVersion = sourceVersion,
            resourceKind = descriptor.kind,
            isTag = descriptor.isTag,
        )
    }

    private fun walk(
        node: JsonValueNode,
        schema: SchemaNode,
        path: JsonPath,
        descriptor: ResourceFileDescriptor,
        sourceVersion: SourceVersion,
        registry: SchemaRegistry,
        references: MutableList<SymbolReference>,
        issues: MutableList<ParseIssue>,
        emitted: MutableSet<ReferenceKey>,
        referencesInProgress: MutableSet<SchemaId>,
    ) {
        when (schema) {
            is AnySchema,
            is BooleanSchema,
            is NullSchema,
            is NumberSchema,
                -> Unit

            is ReferenceSchema -> {
                if (!referencesInProgress.add(schema.target)) return
                val definition = registry.definition(schema.target)
                if (definition != null) {
                    walk(
                        node,
                        definition.schema,
                        path,
                        descriptor,
                        sourceVersion,
                        registry,
                        references,
                        issues,
                        emitted,
                        referencesInProgress,
                    )
                }
                referencesInProgress.remove(schema.target)
            }

            is UnionSchema -> {
                schema.alternatives.forEach { alternative ->
                    walk(
                        node,
                        alternative,
                        path,
                        descriptor,
                        sourceVersion,
                        registry,
                        references,
                        issues,
                        emitted,
                        referencesInProgress,
                    )
                }
            }

            is ObjectSchema -> {
                val objectNode = node as? JsonObjectNode ?: return
                objectNode.properties.forEach { property ->
                    val name = property.key.value ?: return@forEach
                    val value = property.value ?: return@forEach
                    val propertySchema = schema.properties[name] ?: return@forEach
                    walk(
                        value,
                        propertySchema,
                        path.property(name),
                        descriptor,
                        sourceVersion,
                        registry,
                        references,
                        issues,
                        emitted,
                        referencesInProgress,
                    )
                }
            }

            is ArraySchema -> {
                val arrayNode = node as? JsonArrayNode ?: return
                val itemSchema = schema.items ?: return
                arrayNode.elements.forEachIndexed { index, element ->
                    walk(
                        element,
                        itemSchema,
                        path.index(index),
                        descriptor,
                        sourceVersion,
                        registry,
                        references,
                        issues,
                        emitted,
                        referencesInProgress,
                    )
                }
            }

            is StringSchema -> {
                val stringNode = node as? JsonStringNode ?: return
                val value = stringNode.value ?: return
                val resourceSchema = schema.resource
                if (resourceSchema != null) {
                    addReference(
                        value = value,
                        range = stringNode.range,
                        path = path,
                        expectedKind = resourceSchema.expectedKind,
                        acceptsTag = resourceSchema.acceptsTag,
                        descriptor = descriptor,
                        sourceVersion = sourceVersion,
                        references = references,
                        issues = issues,
                        emitted = emitted,
                    )
                }
            }
        }
    }

    private fun addReference(
        value: String,
        range: TextRange,
        path: JsonPath,
        expectedKind: SymbolKind,
        acceptsTag: Boolean,
        descriptor: ResourceFileDescriptor,
        sourceVersion: SourceVersion,
        references: MutableList<SymbolReference>,
        issues: MutableList<ParseIssue>,
        emitted: MutableSet<ReferenceKey>,
    ) {
        val isTag = acceptsTag && value.startsWith("#")
        val rawId = if (isTag) value.substring(1) else value
        val id = ResourceId.parse(rawId)
        if (id == null) {
            issues += ParseIssue(
                code = "semantic.invalid-resource-id",
                message = "Invalid resource identifier: $value",
                range = range,
                severity = IssueSeverity.ERROR,
                category = IssueCategory.SEMANTIC,
                source = "json",
                details = mapOf("path" to path.pointer()),
            )
            return
        }

        val targetKind = if (isTag && expectedKind == SymbolKind.FUNCTION) {
            SymbolKind.FUNCTION_TAG
        } else {
            expectedKind
        }
        val symbolId = if (isTag) SymbolId.tag(expectedKind, id)
        else SymbolId.resource(expectedKind, id)
        val key = ReferenceKey(range, symbolId)
        if (!emitted.add(key)) return

        references += SymbolReference(
            symbolId = symbolId,
            expectedKinds = setOf(targetKind),
            path = descriptor.path,
            packId = descriptor.path.packId,
            range = range,
            targetText = value,
            referenceKind = if (descriptor.isTag) ReferenceKind.TAG_ENTRY
            else ReferenceKind.RESOURCE_REFERENCE,
            sourceVersion = sourceVersion,
            target = ResourceReference(
                id = id,
                expectedKind = targetKind,
                isTag = isTag,
            ),
            isTag = isTag,
        )
    }

    private data class ReferenceKey(
        val range: TextRange,
        val symbolId: SymbolId,
    )

}
