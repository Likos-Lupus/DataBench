package top.likoslupus.databench.language.mcfunction

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import java.util.concurrent.CancellationException

class McFunctionFileParser(
    private val maxInputCharacters: Int = DEFAULT_MAX_INPUT_CHARACTERS,
    private val maxLines: Int = DEFAULT_MAX_LINES,
) : DocumentParser {

    override val languageId: LanguageId = LanguageId.MCFUNCTION

    override fun supports(descriptor: ResourceFileDescriptor): Boolean =
        descriptor.language == LanguageId.MCFUNCTION

    override fun parse(request: ParseRequest): ParseResult {
        if (!supports(request.descriptor)) {
            return ParseResult.Unsupported(
                request.stamp,
                request.descriptor,
                "not an mcfunction descriptor",
            )
        }
        if (request.text.length > maxInputCharacters) {
            return ParseResult.Unsupported(
                request.stamp,
                request.descriptor,
                "document exceeds the $maxInputCharacters character analysis limit",
            )
        }
        val lineIndex = LineIndex.of(request.text)
        if (lineIndex.lineCount > maxLines) {
            return ParseResult.Unsupported(
                request.stamp,
                request.descriptor,
                "document exceeds the $maxLines line analysis limit",
            )
        }

        return try {
            val issues = ArrayList<ParseIssue>()
            val lines = ArrayList<McFunctionLine>(lineIndex.lineCount)
            for (lineNumber in 0 until lineIndex.lineCount) {
                if (lineNumber % 512 == 0) request.cancellation.throwIfCancelled()
                lines += parseLine(request, lineIndex, lineNumber, issues)
            }
            val sorted = issues.sortedWith(
                compareBy<ParseIssue>({ it.range.start }, { it.range.end }, { it.code })
            )
            ParseResult.Parsed(
                stamp = request.stamp,
                descriptor = request.descriptor,
                document = ParsedDocument.McFunction(
                    McFunctionFileSyntax(
                        lines = lines,
                        issues = sorted,
                        sourceLength = request.text.length,
                    )
                ),
                issues = sorted,
            )
        } catch (_: CancellationException) {
            ParseResult.Cancelled(request.stamp, request.descriptor)
        } catch (exception: Exception) {
            ParseResult.Failed(
                request.stamp,
                request.descriptor,
                AnalysisFailure.from(exception),
            )
        }
    }

    private fun parseLine(
        request: ParseRequest,
        index: LineIndex,
        lineNumber: Int,
        issues: MutableList<ParseIssue>,
    ): McFunctionLine {
        val lineStart = index.lineStart(lineNumber)
        val contentEnd = index.lineContentEnd(lineNumber)
        val fullEnd = index.lineEndIncludingEol(lineNumber)
        val range = TextRange(lineStart, contentEnd)
        val fullRange = TextRange(lineStart, fullEnd)
        val text = request.text
        var first = lineStart
        while (first < contentEnd && text[first].isWhitespace()) first++
        val indentation = TextRange(lineStart, first)

        if (first >= contentEnd) {
            return BlankLine(lineNumber, range, fullRange, indentation)
        }

        when (text[first]) {
            '#' -> {
                return CommentLine(
                    lineNumber = lineNumber,
                    range = range,
                    fullRange = fullRange,
                    indentation = indentation,
                    comment = TextRange(first, contentEnd),
                )
            }

            '$' -> {
                val macro = parseMacro(
                    text = text,
                    markerOffset = first,
                    contentEnd = contentEnd,
                    lineNumber = lineNumber,
                    issues = issues,
                )
                val commandStart = first + 1
                val commandEnd = trimTrailingWhitespace(text, commandStart, contentEnd)
                return CommandLine(
                    lineNumber = lineNumber,
                    range = range,
                    fullRange = fullRange,
                    indentation = indentation,
                    commandRange = TextRange(commandStart, maxOf(commandStart, commandEnd)),
                    commandText = text.substring(commandStart, maxOf(commandStart, commandEnd)),
                    macro = macro,
                )
            }

            else -> {
                val commandEnd = trimTrailingWhitespace(text, first, contentEnd)
                return CommandLine(
                    lineNumber = lineNumber,
                    range = range,
                    fullRange = fullRange,
                    indentation = indentation,
                    commandRange = TextRange(first, maxOf(first, commandEnd)),
                    commandText = text.substring(first, maxOf(first, commandEnd)),
                    macro = null,
                )
            }
        }
    }

    private fun parseMacro(
        text: String,
        markerOffset: Int,
        contentEnd: Int,
        lineNumber: Int,
        issues: MutableList<ParseIssue>,
    ): MacroTemplate {
        val segments = ArrayList<MacroSegment>()
        var literalStart = markerOffset + 1
        var index = literalStart

        while (index < contentEnd) {
            if (text[index] == '$' && index + 1 < contentEnd && text[index + 1] == '(') {
                if (literalStart < index) {
                    segments += MacroSegment.Literal(TextRange(literalStart, index))
                }
                val placeholderStart = index
                var close = index + 2
                while (close < contentEnd && text[close] != ')') close++
                if (close == contentEnd) {
                    val name = text.substring(index + 2, contentEnd)
                    segments += MacroSegment.Placeholder(
                        range = TextRange(placeholderStart, contentEnd),
                        name = name,
                        closed = false,
                    )
                    issues += ParseIssue(
                        code = "mcfunction.macro.unterminated",
                        message = "Macro placeholder is not closed with ')'.",
                        range = TextRange(placeholderStart, contentEnd),
                        severity = IssueSeverity.ERROR,
                        category = IssueCategory.SYNTAX,
                        source = "mcfunction",
                        details = mapOf("line" to lineNumber.toString()),
                    )
                    index = contentEnd
                } else {
                    val name = text.substring(index + 2, close)
                    segments += MacroSegment.Placeholder(
                        range = TextRange(placeholderStart, close + 1),
                        name = name,
                        closed = true,
                    )
                    if (!isMacroParameterName(name)) {
                        issues += ParseIssue(
                            code = if (name.isEmpty()) {
                                "mcfunction.macro.empty-name"
                            } else {
                                "mcfunction.macro.invalid-name"
                            },
                            message = if (name.isEmpty()) {
                                "Macro placeholder has an empty name."
                            } else {
                                "Macro parameters can only contain letters, digits and underscores."
                            },
                            range = TextRange(placeholderStart, close + 1),
                            severity = IssueSeverity.ERROR,
                            category = IssueCategory.SYNTAX,
                            source = "mcfunction",
                            details = mapOf("line" to lineNumber.toString()),
                        )
                    }
                    index = close + 1
                }
                literalStart = index
            } else {
                index++
            }
        }

        if (literalStart < contentEnd) {
            segments += MacroSegment.Literal(TextRange(literalStart, contentEnd))
        }
        return MacroTemplate(
            marker = TextRange(markerOffset, markerOffset + 1),
            segments = segments,
        )
    }

    private fun trimTrailingWhitespace(
        text: String,
        start: Int,
        end: Int
    ): Int {
        var result = end
        while (result > start && text[result - 1].isWhitespace()) result--
        return result
    }

    companion object {

        const val DEFAULT_MAX_INPUT_CHARACTERS: Int = 8 * 1024 * 1024
        const val DEFAULT_MAX_LINES: Int = 200_000

    }

}
