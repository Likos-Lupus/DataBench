package top.likoslupus.databench.language.mcfunction

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.ParseIssue

data class MacroTemplate(
    val marker: TextRange,
    val segments: List<MacroSegment>,
) {

    val placeholders: List<MacroSegment.Placeholder>
        get() = segments.filterIsInstance<MacroSegment.Placeholder>()

    val complete: Boolean
        get() = placeholders.all { it.closed }

    val dynamic: Boolean
        get() = placeholders.isNotEmpty()

}

sealed interface MacroSegment {

    val range: TextRange

    data class Literal(
        override val range: TextRange,
    ) : MacroSegment

    data class Placeholder(
        override val range: TextRange,
        val name: String,
        val closed: Boolean,
    ) : MacroSegment {

        val valid: Boolean get() = closed && isMacroParameterName(name)

    }

}

fun isMacroParameterName(name: String): Boolean =
    name.isNotEmpty() && name.all { it == '_' || it.isLetterOrDigit() }

sealed interface McFunctionLine {

    val lineNumber: Int
    val range: TextRange
    val fullRange: TextRange
    val indentation: TextRange

}

data class BlankLine(
    override val lineNumber: Int,
    override val range: TextRange,
    override val fullRange: TextRange,
    override val indentation: TextRange,
) : McFunctionLine

data class CommentLine(
    override val lineNumber: Int,
    override val range: TextRange,
    override val fullRange: TextRange,
    override val indentation: TextRange,
    val comment: TextRange,
) : McFunctionLine

data class CommandLine(
    override val lineNumber: Int,
    override val range: TextRange,
    override val fullRange: TextRange,
    override val indentation: TextRange,
    val commandRange: TextRange,
    val commandText: String,
    val macro: MacroTemplate?,
) : McFunctionLine {

    val isStaticallyAnalyzable: Boolean
        get() = macro == null || !macro.dynamic

}

data class McFunctionFileSyntax(
    val lines: List<McFunctionLine>,
    val issues: List<ParseIssue>,
    val sourceLength: Int,
) {

    val commandLines: List<CommandLine>
        get() = lines.filterIsInstance<CommandLine>()

    fun lineAt(offset: Int): McFunctionLine? =
        lines.firstOrNull { offset in it.fullRange.start..it.fullRange.end }

    fun commandLinesByNumber(): Map<Int, CommandLine> =
        commandLines.associateBy { it.lineNumber }

}
