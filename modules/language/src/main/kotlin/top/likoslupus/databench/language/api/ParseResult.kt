package top.likoslupus.databench.language.api

import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.json.JsonDocumentParser
import top.likoslupus.databench.language.json.JsonSyntaxTree
import top.likoslupus.databench.language.mcfunction.McFunctionFileParser
import top.likoslupus.databench.language.mcfunction.McFunctionFileSyntax

data class ParseRequest(
    val stamp: AnalysisStamp,
    val descriptor: ResourceFileDescriptor,
    val text: String,
    val cancellation: CancellationToken = CancellationToken.NONE,
) {

    init {
        require(stamp.path == descriptor.path) {
            "analysis stamp and descriptor must describe the same path"
        }
    }

}

sealed interface ParsedDocument {

    val language: LanguageId

    data class Json(
        val tree: JsonSyntaxTree,
    ) : ParsedDocument {

        override val language: LanguageId = LanguageId.JSON

    }

    data class McFunction(
        val syntax: McFunctionFileSyntax,
    ) : ParsedDocument {

        override val language: LanguageId = LanguageId.MCFUNCTION

    }

    data object PlainText : ParsedDocument {

        override val language: LanguageId = LanguageId.PLAIN_TEXT

    }

}

sealed interface ParseResult {

    val stamp: AnalysisStamp
    val descriptor: ResourceFileDescriptor
    val issues: List<ParseIssue>

    data class Parsed(
        override val stamp: AnalysisStamp,
        override val descriptor: ResourceFileDescriptor,
        val document: ParsedDocument,
        override val issues: List<ParseIssue>,
    ) : ParseResult

    data class Unsupported(
        override val stamp: AnalysisStamp,
        override val descriptor: ResourceFileDescriptor,
        val reason: String,
        override val issues: List<ParseIssue> = emptyList(),
    ) : ParseResult

    data class Failed(
        override val stamp: AnalysisStamp,
        override val descriptor: ResourceFileDescriptor,
        val failure: AnalysisFailure,
        override val issues: List<ParseIssue> = emptyList(),
    ) : ParseResult

    data class Cancelled(
        override val stamp: AnalysisStamp,
        override val descriptor: ResourceFileDescriptor,
        override val issues: List<ParseIssue> = emptyList(),
    ) : ParseResult

}

interface DocumentParser {

    val languageId: LanguageId

    fun supports(descriptor: ResourceFileDescriptor): Boolean

    fun parse(request: ParseRequest): ParseResult

}

class ParserRegistry(
    parsers: List<DocumentParser> = emptyList(),
) {

    private val parsers: List<DocumentParser> = parsers.toList()

    fun parserFor(descriptor: ResourceFileDescriptor): DocumentParser? =
        parsers.firstOrNull { it.supports(descriptor) }

    fun plus(parser: DocumentParser): ParserRegistry =
        ParserRegistry(parsers + parser)

    fun all(): List<DocumentParser> =
        parsers

    fun languages(): Set<LanguageId> =
        parsers.map { it.languageId }.toSet()

    companion object {

        fun standard(): ParserRegistry =
            ParserRegistry(
                listOf(
                    JsonDocumentParser(),
                    McFunctionFileParser(),
                )
            )

    }

}
