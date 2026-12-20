package top.likoslupus.databench.language.semantic

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.IssueCategory
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.api.ParseIssue
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.mcfunction.*

data class McFunctionSemanticResult(
    val declarations: List<SymbolDeclaration>,
    val references: List<SymbolReference>,
    val issues: List<ParseIssue>,
)

object McFunctionSemanticExtractor {

    fun extract(
        stamp: AnalysisStamp,
        descriptor: ResourceFileDescriptor,
        syntax: McFunctionFileSyntax,
        analyses: Map<Int, CommandLineAnalysis> = emptyMap(),
        inferCommandReferences: Boolean = false,
    ): McFunctionSemanticResult {
        val sourceVersion = stamp.toSourceVersion()
        val declarations = ArrayList<SymbolDeclaration>()
        val references = ArrayList<SymbolReference>()
        val issues = ArrayList<ParseIssue>()

        functionDeclaration(descriptor, sourceVersion)?.let { declarations += it }

        syntax.commandLines.forEach { line ->
            if (!line.isStaticallyAnalyzable) return@forEach
            if (line.commandText.isEmpty()) return@forEach
            val arguments = analyses[line.lineNumber]?.arguments ?: run {
                if (!inferCommandReferences) return@forEach
                val previous = syntax.lines.getOrNull(line.lineNumber - 1) as? CommandLine
                if (previous?.commandText?.endsWith('\\') == true) return@forEach
                StaticCommandArguments.extract(line.commandText)
            }
            extractArguments(
                descriptor = descriptor,
                line = line,
                arguments = arguments,
                sourceVersion = sourceVersion,
                declarations = declarations,
                references = references,
                issues = issues,
            )
        }

        return McFunctionSemanticResult(
            declarations = declarations,
            references = references,
            issues = issues,
        )
    }

    private fun functionDeclaration(
        descriptor: ResourceFileDescriptor,
        sourceVersion: SourceVersion,
    ): SymbolDeclaration? {
        if (descriptor.kind != ResourceKind.FUNCTION) {
            return null
        }
        val namespace = descriptor.namespace ?: return null
        val resourcePath = descriptor.resourcePath ?: return null
        val id = ResourceId.of(namespace, resourcePath) ?: return null
        return SymbolDeclaration(
            symbolId = SymbolId.function(id),
            kind = SymbolKind.FUNCTION,
            path = descriptor.path,
            packId = descriptor.path.packId,
            range = TextRange.caret(0),
            sourceVersion = sourceVersion,
            resourceKind = descriptor.kind,
        )
    }

    private fun extractArguments(
        descriptor: ResourceFileDescriptor,
        line: CommandLine,
        arguments: List<CommandArgumentAnalysis>,
        sourceVersion: SourceVersion,
        declarations: MutableList<SymbolDeclaration>,
        references: MutableList<SymbolReference>,
        issues: MutableList<ParseIssue>,
    ) {
        arguments.forEach { argument ->
            extractArgument(
                descriptor = descriptor,
                line = line,
                argument = argument,
                sourceVersion = sourceVersion,
                declarations = declarations,
                references = references,
                issues = issues,
            )
        }
    }

    private fun extractArgument(
        descriptor: ResourceFileDescriptor,
        line: CommandLine,
        argument: CommandArgumentAnalysis,
        sourceVersion: SourceVersion,
        declarations: MutableList<SymbolDeclaration>,
        references: MutableList<SymbolReference>,
        issues: MutableList<ParseIssue>,
    ) {
        val relative = argument.relativeRange
        if (
            relative.start < 0 ||
            relative.end < relative.start ||
            relative.end > line.commandText.length
        ) {
            issues += ParseIssue(
                code = "mcfunction.argument.range",
                message = "Command argument range is outside the command text.",
                range = line.commandRange,
                severity = IssueSeverity.ERROR,
                category = IssueCategory.SEMANTIC,
                source = "mcfunction",
            )
            return
        }

        val absolute = TextRange(
            line.commandRange.start + relative.start,
            line.commandRange.start + relative.end,
        )
        val text = line.commandText.substring(relative.start, relative.end)

        when (argument.kind) {
            CommandArgumentKind.FUNCTION_OR_TAG -> {
                val isTag = text.startsWith("#")
                val rawId = if (isTag) text.substring(1) else text
                val id = ResourceId.parse(rawId)
                if (id == null) {
                    issues += invalidIdIssue(absolute, rawId, descriptor)
                    return
                }
                val expected = if (isTag) SymbolKind.FUNCTION_TAG else SymbolKind.FUNCTION
                val symbolId = if (isTag) SymbolId.tag(SymbolKind.FUNCTION, id)
                else SymbolId.function(id)
                references += SymbolReference(
                    symbolId = symbolId,
                    expectedKinds = setOf(expected),
                    path = descriptor.path,
                    packId = descriptor.path.packId,
                    range = absolute,
                    targetText = text,
                    referenceKind = ReferenceKind.FUNCTION_CALL,
                    sourceVersion = sourceVersion,
                    target = ResourceReference(
                        id = id,
                        expectedKind = expected,
                        isTag = isTag,
                    ),
                    isTag = isTag,
                )
            }

            CommandArgumentKind.OBJECTIVE -> {
                if (text.isEmpty()) return
                val symbolId = SymbolId.objective(text)
                if (argument.role == CommandArgumentRole.DECLARATION) {
                    declarations += SymbolDeclaration(
                        symbolId = symbolId,
                        kind = SymbolKind.SCOREBOARD_OBJECTIVE,
                        path = descriptor.path,
                        packId = descriptor.path.packId,
                        range = absolute,
                        sourceVersion = sourceVersion,
                        resourceKind = descriptor.kind,
                    )
                } else {
                    references += SymbolReference(
                        symbolId = symbolId,
                        expectedKinds = setOf(SymbolKind.SCOREBOARD_OBJECTIVE),
                        path = descriptor.path,
                        packId = descriptor.path.packId,
                        range = absolute,
                        targetText = text,
                        referenceKind = ReferenceKind.OBJECTIVE_REFERENCE,
                        sourceVersion = sourceVersion,
                    )
                }
            }

            CommandArgumentKind.LOOT_TABLE,
            CommandArgumentKind.PREDICATE,
            CommandArgumentKind.ITEM_MODIFIER -> {
                val isTag = argument.acceptsTag && text.startsWith("#")
                val rawId = if (isTag) text.substring(1) else text
                val id = ResourceId.parse(rawId) ?: run {
                    issues += invalidIdIssue(absolute, rawId, descriptor)
                    return
                }
                val expected = when (argument.kind) {
                    CommandArgumentKind.LOOT_TABLE -> SymbolKind.LOOT_TABLE
                    CommandArgumentKind.PREDICATE -> SymbolKind.PREDICATE
                    CommandArgumentKind.ITEM_MODIFIER -> SymbolKind.ITEM_MODIFIER
                }
                val symbolId = if (isTag) SymbolId.tag(expected, id)
                else SymbolId.resource(expected, id)
                references += SymbolReference(
                    symbolId = symbolId,
                    expectedKinds = setOf(expected),
                    path = descriptor.path,
                    packId = descriptor.path.packId,
                    range = absolute,
                    targetText = text,
                    referenceKind = ReferenceKind.RESOURCE_REFERENCE,
                    sourceVersion = sourceVersion,
                    target = ResourceReference(id, expected, isTag),
                    isTag = isTag,
                    registryId = argument.registryId,
                )
            }

            CommandArgumentKind.REGISTRY_RESOURCE,
            CommandArgumentKind.OTHER -> Unit
        }
    }

    private fun invalidIdIssue(
        range: TextRange,
        text: String,
        descriptor: ResourceFileDescriptor,
    ): ParseIssue =
        ParseIssue(
            code = "semantic.invalid-resource-id",
            message = "Invalid resource identifier: $text",
            range = range,
            severity = IssueSeverity.ERROR,
            category = IssueCategory.SEMANTIC,
            source = "mcfunction",
            details = mapOf("path" to descriptor.path.toString()),
        )

}

fun AnalysisStamp.toSourceVersion(): SourceVersion =
    documentId?.let { SourceVersion.Editor(it, documentVersion) }
        ?: SourceVersion.File(contentHash)
