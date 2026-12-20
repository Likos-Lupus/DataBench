package top.likoslupus.databench.language.analysis

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.diagnostics.SourceInspections
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.index.FileAnalysisStatus
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.RegistryUse
import top.likoslupus.databench.language.json.JsonSyntaxTree
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.mcfunction.MacroSegment
import top.likoslupus.databench.language.mcfunction.McFunctionFileSyntax
import top.likoslupus.databench.language.schema.SchemaDefinition
import top.likoslupus.databench.language.schema.SchemaRegistry
import top.likoslupus.databench.language.schema.SchemaValidator
import top.likoslupus.databench.language.schema.SchemaViolation
import top.likoslupus.databench.language.semantic.JsonSemanticExtractor
import top.likoslupus.databench.language.semantic.McFunctionSemanticExtractor
import top.likoslupus.databench.language.semantic.SymbolDeclaration
import top.likoslupus.databench.language.semantic.SymbolReference

class DocumentAnalysis private constructor(
    val stamp: AnalysisStamp,
    val descriptor: ResourceFileDescriptor,
    val parse: ParseResult,
    schemaViolations: List<SchemaViolation>,
    declarations: List<SymbolDeclaration>,
    references: List<SymbolReference>,
    issues: List<ParseIssue>,
    val status: FileAnalysisStatus,
    val fileEntry: FileIndexEntry?,
) {

    val schemaViolations: List<SchemaViolation> = schemaViolations.toList()
    val declarations: List<SymbolDeclaration> = declarations.toList()
    val references: List<SymbolReference> = references.toList()
    val issues: List<ParseIssue> = issues.toList()

    val jsonTree: JsonSyntaxTree?
        get() = (parse as? ParseResult.Parsed)
                ?.document
                ?.let { it as? ParsedDocument.Json }
                ?.tree

    val mcFunctionSyntax: McFunctionFileSyntax?
        get() = (parse as? ParseResult.Parsed)
                ?.document
                ?.let { it as? ParsedDocument.McFunction }
                ?.syntax

    companion object {

        fun create(
            stamp: AnalysisStamp,
            descriptor: ResourceFileDescriptor,
            parse: ParseResult,
            schemaViolations: List<SchemaViolation>,
            declarations: List<SymbolDeclaration>,
            references: List<SymbolReference>,
            issues: List<ParseIssue>,
            status: FileAnalysisStatus,
            fileEntry: FileIndexEntry?,
        ): DocumentAnalysis =
            DocumentAnalysis(
                stamp = stamp,
                descriptor = descriptor,
                parse = parse,
                schemaViolations = schemaViolations.toList(),
                declarations = declarations.toList(),
                references = references.toList(),
                issues = issues.toList(),
                status = status,
                fileEntry = fileEntry,
            )

    }

}

class DocumentAnalyzer(
    private val classifier: DataPackFileClassifier = DataPackFileClassifier(),
    private val parsers: ParserRegistry = ParserRegistry.standard(),
    private val schemaRegistry: SchemaRegistry = SchemaRegistry.forProfile(classifier.profile),
    private val schemaValidator: SchemaValidator = SchemaValidator(),
    private val parseCache: ParseCache? = null,
    private val inferCommandReferences: Boolean = false,
) {

    fun analyze(
        request: ParseRequest,
        commandAnalyses: Map<Int, CommandLineAnalysis> = emptyMap(),
    ): DocumentAnalysis = analyzeParsed(request, parse(request), commandAnalyses)

    fun analyzeParsed(
        request: ParseRequest,
        parse: ParseResult,
        commandAnalyses: Map<Int, CommandLineAnalysis>,
    ): DocumentAnalysis {
        val descriptor = request.descriptor
        require(parse.stamp == request.stamp && parse.descriptor == descriptor)

        var schemaViolations: List<SchemaViolation> = emptyList()
        var declarations: List<SymbolDeclaration> = emptyList()
        var references: List<SymbolReference> = emptyList()
        var semanticIssues: List<ParseIssue> = emptyList()
        var schemaDefinition: SchemaDefinition?
        var referencesComplete = false
        var optionalReferences: Set<TextRange> = emptySet()
        var registryUses: List<RegistryUse> = emptyList()
        var macroParameters: List<MacroSegment.Placeholder> = emptyList()

        if (parse is ParseResult.Parsed) {
            when (val document = parse.document) {
                is ParsedDocument.Json -> {
                    schemaDefinition = schemaRegistry.definitionFor(descriptor)
                    if (schemaDefinition != null) {
                        registryUses =
                            SourceInspections.registryUses(document.tree, schemaDefinition.schema)
                        schemaViolations = schemaValidator.validate(
                            definition = schemaDefinition,
                            tree = document.tree,
                            registry = schemaRegistry,
                            cancellation = request.cancellation,
                        )
                    }
                    val semantic = JsonSemanticExtractor.extract(
                        stamp = request.stamp,
                        descriptor = descriptor,
                        tree = document.tree,
                        schemaDefinition = schemaDefinition,
                        schemaRegistry = schemaRegistry,
                    )
                    declarations = semantic.declarations
                    references = semantic.references
                    semanticIssues = semantic.issues
                    referencesComplete = true
                    if (descriptor.kind == ResourceKind.PACK_METADATA) {
                        semanticIssues += SourceInspections.packIssues(
                            document.tree,
                            request.stamp.profile.dataPackFormat
                        )
                    } else if (descriptor.isTag) {
                        optionalReferences = SourceInspections.optionalTags(document.tree)
                    }
                }

                is ParsedDocument.McFunction -> {
                    val semantic = McFunctionSemanticExtractor.extract(
                        stamp = request.stamp,
                        descriptor = descriptor,
                        syntax = document.syntax,
                        analyses = commandAnalyses,
                        inferCommandReferences = inferCommandReferences,
                    )
                    declarations = semantic.declarations
                    references = semantic.references
                    val commands = document.syntax.commandLines
                    macroParameters = commands.flatMap { it.macro?.placeholders.orEmpty() }.filter {
                        it.valid
                    }
                    registryUses = commands.flatMap { line ->
                        SourceInspections.registryUses(line, commandAnalyses[line.lineNumber])
                    }
                    referencesComplete = commands.all {
                        it.isStaticallyAnalyzable &&
                                commandAnalyses[it.lineNumber] is CommandLineAnalysis.Parsed
                    }
                    semanticIssues = semantic.issues + commands.mapNotNull { line ->
                        SourceInspections.commandIssue(line, commandAnalyses[line.lineNumber])
                    }
                }

                ParsedDocument.PlainText -> Unit
            }
        }

        val issues = (parse.issues + semanticIssues)
                .sortedWith(
                    compareBy(
                        { it.range.start },
                        { it.range.end },
                        { it.code })
                )
        val status = statusOf(parse, issues, schemaViolations)
        val entry = if (parse is ParseResult.Failed || parse is ParseResult.Cancelled) {
            null
        } else {
            FileIndexEntry.of(
                path = descriptor.path,
                packId = descriptor.path.packId,
                stamp = request.stamp,
                descriptor = descriptor,
                declarations = declarations,
                references = references,
                issues = issues,
                schemaViolations = schemaViolations,
                referencesComplete = referencesComplete && status == FileAnalysisStatus.PARSED,
                optionalReferences = optionalReferences,
                registryUses = registryUses,
                macroParameters = macroParameters,
                lines = LineIndex.of(request.text),
                status = status,
            )
        }

        return DocumentAnalysis.create(
            stamp = request.stamp,
            descriptor = descriptor,
            parse = parse,
            schemaViolations = schemaViolations,
            declarations = declarations,
            references = references,
            issues = issues,
            status = status,
            fileEntry = entry,
        )
    }

    fun classify(path: WorkspacePath):
            ResourceFileDescriptor =
        classifier.classify(path)

    fun parse(request: ParseRequest): ParseResult {
        val descriptor = request.descriptor
        val parser = parsers.parserFor(descriptor)
        return if (parser == null) {
            ParseResult.Unsupported(
                stamp = request.stamp,
                descriptor = descriptor,
                reason = "no parser is registered for ${descriptor.language}",
            )
        } else {
            parseCache?.parse(parser, request) ?: parser.parse(request)
        }
    }

    private fun statusOf(
        parse: ParseResult,
        issues: List<ParseIssue>,
        schemaViolations: List<SchemaViolation>,
    ): FileAnalysisStatus =
        when (parse) {
            is ParseResult.Cancelled -> FileAnalysisStatus.CANCELLED
            is ParseResult.Failed -> FileAnalysisStatus.FAILED
            is ParseResult.Unsupported -> FileAnalysisStatus.UNSUPPORTED
            is ParseResult.Parsed -> when {
                issues.isNotEmpty() || schemaViolations.isNotEmpty() -> FileAnalysisStatus.PARTIAL
                else -> FileAnalysisStatus.PARSED
            }
        }

}
