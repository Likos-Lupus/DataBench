package top.likoslupus.databench.language.diagnostics

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.language.api.IssueCategory
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.api.ParseIssue
import top.likoslupus.databench.language.index.RegistryUse
import top.likoslupus.databench.language.json.*
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandLine
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.schema.ObjectSchema
import top.likoslupus.databench.language.schema.SchemaNode
import top.likoslupus.databench.language.schema.StringSchema
import top.likoslupus.databench.language.semantic.ResourceId

internal object SourceInspections {

    fun registryUses(tree: JsonSyntaxTree, schema: SchemaNode): List<RegistryUse> {
        val properties = (schema as? ObjectSchema)?.properties ?: return emptyList()
        val root = tree.root as? JsonObjectNode ?: return emptyList()
        return root.properties.mapNotNull { property ->
            val field = properties[property.key.value] as? StringSchema ?: return@mapNotNull null
            val registry = field.registryId ?: return@mapNotNull null
            val value = property.value as? JsonStringNode ?: return@mapNotNull null
            val id = value.value?.let { ResourceId.parse(it) } ?: return@mapNotNull null
            RegistryUse(registry, id, value.range)
        }
    }

    fun registryUses(line: CommandLine, result: CommandLineAnalysis?): List<RegistryUse> {
        if (!line.isStaticallyAnalyzable || result !is CommandLineAnalysis.Parsed)
            return emptyList()
        return result.arguments.mapNotNull { arg ->
            if (arg.kind != CommandArgumentKind.REGISTRY_RESOURCE) return@mapNotNull null
            val registry = arg.registryId ?: return@mapNotNull null
            if (arg.relativeRange.end > line.commandText.length) return@mapNotNull null
            val text = line.commandText.substring(arg.relativeRange.start, arg.relativeRange.end)
            val tag = arg.acceptsTag && text.startsWith('#')
            val id = ResourceId.parse(if (tag) text.drop(1) else text) ?: return@mapNotNull null
            val start = line.commandRange.start
            RegistryUse(
                registry,
                id,
                TextRange(start + arg.relativeRange.start, start + arg.relativeRange.end),
                tag,
            )
        }
    }

    fun commandIssue(line: CommandLine, result: CommandLineAnalysis?): ParseIssue? {
        if (!line.isStaticallyAnalyzable) return null
        if (result is CommandLineAnalysis.InternalFailure) {
            return ParseIssue(
                "command.analysis-failed",
                result.message.ifBlank { "Command analysis failed." },
                line.commandRange,
                IssueSeverity.WARNING,
                IssueCategory.INTERNAL,
                source = "Brigadier",
            )
        }
        if (result !is CommandLineAnalysis.Invalid) return null
        val text = line.commandText
        var cursor = result.cursor.coerceIn(0, text.length)
        if (cursor in 1..<text.length &&
            text[cursor].isLowSurrogate() &&
            text[cursor - 1].isHighSurrogate()
        )
            cursor--
        while (cursor < text.length && text[cursor].isWhitespace()) cursor++
        var end = cursor
        while (end < text.length && !text[end].isWhitespace()) end++
        val base = line.commandRange.start
        return ParseIssue(
            "command.invalid",
            result.message.ifBlank { "Invalid command." },
            TextRange(base + cursor, base + end),
            source = "Brigadier",
        )
    }

    fun optionalTags(tree: JsonSyntaxTree): Set<TextRange> {
        val values =
            (tree.root as? JsonObjectNode)?.field("values") as? JsonArrayNode ?: return emptySet()
        return values.elements.mapNotNullTo(mutableSetOf()) { entry ->
            val obj = entry as? JsonObjectNode ?: return@mapNotNullTo null
            if ((obj.field("required") as? JsonBooleanNode)?.value == false) {
                obj.field("id")?.range
            } else {
                null
            }
        }
    }

    fun packIssues(tree: JsonSyntaxTree, format: PackFormat): List<ParseIssue> {
        val pack =
            (tree.root as? JsonObjectNode)?.field("pack") as? JsonObjectNode ?: return emptyList()
        val minNode = pack.field("min_format")
        val maxNode = pack.field("max_format")
        val legacy = pack.field("pack_format")
        if (minNode == null && maxNode == null && legacy != null) {
            val major = legacy.nonnegativeInt() ?: return emptyList()
            return if (major == format.major) emptyList() else listOf(
                incompatible(legacy.range, format)
            )
        }
        if (minNode == null || maxNode == null) {
            return listOfNotNull(
                "min_format".takeIf { minNode == null },
                "max_format".takeIf { maxNode == null },
            ).map { field ->
                ParseIssue(
                    "pack.missing-format",
                    "Missing pack format field '$field'.",
                    TextRange.caret(pack.closeBrace?.start ?: pack.range.end),
                    category = IssueCategory.SCHEMA,
                    source = "Pack metadata",
                    details = mapOf("property" to field),
                )
            }
        }
        val min = minNode.packFormat(0)
        val max = maxNode.packFormat(Int.MAX_VALUE)
        if (min == null || max == null || min > max) {
            return listOf(
                ParseIssue(
                    "pack.invalid-format",
                    "The pack format range is invalid.",
                    if (min == null) minNode.range else maxNode.range,
                    category = IssueCategory.SCHEMA,
                    source = "Pack metadata",
                    relatedRange = if (min != null && max != null) minNode.range else null,
                ),
            )
        }
        return when {
            format < min -> listOf(incompatible(minNode.range, format))
            format > max -> listOf(incompatible(maxNode.range, format))
            else -> emptyList()
        }
    }

    private fun incompatible(range: TextRange, format: PackFormat) =
        ParseIssue(
            "pack.incompatible",
            "Pack does not support data pack format $format.",
            range,
            IssueSeverity.WARNING,
            IssueCategory.SEMANTIC,
            source = "Version",
        )

    private fun JsonObjectNode.field(name: String): JsonValueNode? =
        propertiesNamed(name).singleOrNull()?.value

    private fun JsonValueNode.nonnegativeInt() =
        (this as? JsonNumberNode)?.raw?.toIntOrNull()?.takeIf { it >= 0 }

    private fun JsonValueNode.packFormat(defaultMinor: Int): PackFormat? {
        nonnegativeInt()?.let { return PackFormat(it, defaultMinor) }
        val pair = (this as? JsonArrayNode)?.elements?.takeIf { it.size == 2 } ?: return null
        return PackFormat(
            pair[0].nonnegativeInt() ?: return null,
            pair[1].nonnegativeInt() ?: return null
        )
    }

}
