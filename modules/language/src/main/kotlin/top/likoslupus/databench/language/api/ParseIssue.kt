package top.likoslupus.databench.language.api

import top.likoslupus.databench.core.document.TextRange

enum class IssueSeverity {

    ERROR,
    WARNING,
    INFO,

}

enum class IssueCategory {

    SYNTAX,
    SCHEMA,
    SEMANTIC,
    INTERNAL,

}

/**
 * A recoverable problem found while analysing source text.
 *
 * Issues are data, not diagnostics: P8 will decide how to publish them. Codes are stable and
 * namespaced by the producer, for example `json.unterminated-string` or `schema.missing-required`.
 */
data class ParseIssue(
    val code: String,
    val message: String,
    val range: TextRange,
    val severity: IssueSeverity = IssueSeverity.ERROR,
    val category: IssueCategory = IssueCategory.SYNTAX,
    val relatedRange: TextRange? = null,
    val source: String = "databench",
    val details: Map<String, String> = emptyMap(),
) {

    init {
        require(code.isNotBlank()) { "issue code must not be blank" }
        require(message.isNotBlank()) { "issue message must not be blank" }
    }

}

data class AnalysisFailure(
    val message: String,
    val exceptionType: String,
) {

    companion object {

        fun from(throwable: Exception): AnalysisFailure =
            AnalysisFailure(
                message = throwable.message ?: throwable::class.java.simpleName,
                exceptionType = throwable::class.java.name,
            )

    }

}
