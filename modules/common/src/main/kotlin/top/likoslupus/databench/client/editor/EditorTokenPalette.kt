package top.likoslupus.databench.client.editor

import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.presentation.editor.SemanticKind

object EditorTokenPalette {

    fun color(kind: SemanticKind): Int =
        when (kind) {
            SemanticKind.FUNCTION -> ColorTokens.SYNTAX_COMMAND
            SemanticKind.TAG -> ColorTokens.SYNTAX_RESOURCE
            SemanticKind.OBJECTIVE -> ColorTokens.SYNTAX_NUMBER
            SemanticKind.RESOURCE -> ColorTokens.SYNTAX_SELECTOR
            SemanticKind.MACRO_PARAMETER -> ColorTokens.WARNING
            SemanticKind.AMBIGUOUS -> ColorTokens.SYNTAX_KEYWORD
            SemanticKind.UNRESOLVED -> ColorTokens.ERROR
        }

    fun color(severity: DiagnosticSeverity): Int =
        when (severity) {
            DiagnosticSeverity.ERROR -> ColorTokens.ERROR
            DiagnosticSeverity.WARNING -> ColorTokens.WARNING
            DiagnosticSeverity.INFO -> ColorTokens.INFO
        }

    fun color(kind: TokenKind): Int =
        when (kind) {
            TokenKind.DEFAULT -> ColorTokens.CODE
            TokenKind.COMMAND -> ColorTokens.SYNTAX_COMMAND
            TokenKind.KEYWORD -> ColorTokens.SYNTAX_KEYWORD
            TokenKind.STRING -> ColorTokens.SYNTAX_STRING
            TokenKind.ESCAPE_SEQUENCE -> ColorTokens.SYNTAX_ESCAPE
            TokenKind.NUMBER -> ColorTokens.SYNTAX_NUMBER
            TokenKind.BOOLEAN, TokenKind.NULL_LITERAL -> ColorTokens.SYNTAX_KEYWORD
            TokenKind.COMMENT -> ColorTokens.SYNTAX_COMMENT
            TokenKind.RESOURCE_LOCATION -> ColorTokens.SYNTAX_RESOURCE
            TokenKind.TAG -> ColorTokens.SYNTAX_NUMBER
            TokenKind.MACRO_PARAMETER -> ColorTokens.WARNING
            TokenKind.COORDINATE -> ColorTokens.SYNTAX_KEYWORD
            TokenKind.SELECTOR -> ColorTokens.SYNTAX_SELECTOR
            TokenKind.PROPERTY_NAME -> ColorTokens.SYNTAX_PROPERTY
            TokenKind.PUNCTUATION -> ColorTokens.SYNTAX_PUNCTUATION
            TokenKind.OPERATOR -> ColorTokens.SYNTAX_OPERATOR
            TokenKind.INVALID_OR_INCOMPLETE -> ColorTokens.ERROR
        }

}
