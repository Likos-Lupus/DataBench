package top.likoslupus.databench.language.diagnostics

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp

enum class DiagnosticSeverity {

    ERROR,
    WARNING,
    INFO,

}

data class RelatedLocation(val path: WorkspacePath, val range: TextRange?, val message: String)

data class Diagnostic(
    val path: WorkspacePath,
    val range: TextRange?,
    val severity: DiagnosticSeverity,
    val code: String,
    val message: String,
    val source: String,
    val stamp: AnalysisStamp? = null,
    val related: List<RelatedLocation> = emptyList(),
    val details: Map<String, String> = emptyMap(),
    val quickFixIds: List<String> = emptyList(),
) {

    val documentVersion: Long? get() = stamp?.documentVersion

}

data class InspectionSettings(
    val disabled: Set<String> = emptySet(),
    val suppressed: Map<WorkspacePath, Set<String>> = emptyMap(),
    val severity: Map<String, DiagnosticSeverity> = emptyMap(),
) {

    fun apply(problem: Diagnostic): Diagnostic? {
        if (problem.code in disabled || problem.code in suppressed[problem.path].orEmpty())
            return null
        return severity[problem.code]?.let { problem.copy(severity = it) } ?: problem
    }

}
