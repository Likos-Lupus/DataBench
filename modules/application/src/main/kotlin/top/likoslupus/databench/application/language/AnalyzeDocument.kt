package top.likoslupus.databench.application.language

import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalysis
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexRejection
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis

class AnalyzeDocument(
    private val analyzer: DocumentAnalyzer,
) {

    fun parse(request: ParseRequest): ParseResult =
        analyzer.parse(request)

    fun invoke(
        request: ParseRequest,
        commandAnalyses: Map<Int, CommandLineAnalysis> = emptyMap(),
    ): DocumentAnalysis =
        analyzer.analyze(request, commandAnalyses)

    internal fun finish(
        request: ParseRequest,
        parse: ParseResult,
        commandAnalyses: Map<Int, CommandLineAnalysis>,
    ) =
        analyzer.analyzeParsed(request, parse, commandAnalyses)

    fun classify(path: WorkspacePath) =
        analyzer.classify(path)

}

class UpdateIndexedDocument(
    private val index: ProjectIndex,
) {

    fun invoke(
        analysis: DocumentAnalysis,
        expectedStamp: AnalysisStamp? = null,
    ): IndexUpdateResult {
        if (expectedStamp != null && !analysis.stamp.matches(expectedStamp)) {
            return IndexUpdateResult.Rejected(
                IndexRejection.STALE_DOCUMENT,
                "analysis stamp does not match the current document stamp",
            )
        }
        val entry: FileIndexEntry = analysis.fileEntry
            ?: return IndexUpdateResult.Rejected(
                IndexRejection.NO_CONTRIBUTION,
                "analysis produced no indexable file contribution",
            )
        return index.update(entry)
    }

    fun remove(
        path: WorkspacePath,
        workspaceGeneration: Long? = null,
    ): IndexUpdateResult =
        index.remove(path, workspaceGeneration)

}
