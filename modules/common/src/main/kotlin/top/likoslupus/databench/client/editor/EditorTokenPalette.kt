package top.likoslupus.databench.client.editor

import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.language.api.TokenKind

/**
 * Maps lexical token kinds to the DataBench dark editor palette. Lexers never carry colors.
 */
object EditorTokenPalette {

    fun color(kind: TokenKind): Int =
        when (kind) {
            TokenKind.DEFAULT -> ColorTokens.TEXT_PRIMARY
            TokenKind.COMMAND -> ColorTokens.SYNTAX_COMMAND
            TokenKind.KEYWORD -> ColorTokens.SYNTAX_KEYWORD
            TokenKind.STRING -> ColorTokens.SYNTAX_STRING
            TokenKind.ESCAPE_SEQUENCE -> ColorTokens.SYNTAX_ESCAPE
            TokenKind.NUMBER -> ColorTokens.SYNTAX_NUMBER
            TokenKind.BOOLEAN, TokenKind.NULL_LITERAL -> ColorTokens.SYNTAX_KEYWORD
            TokenKind.COMMENT -> ColorTokens.SYNTAX_COMMENT
            TokenKind.RESOURCE_LOCATION -> ColorTokens.SYNTAX_RESOURCE
            TokenKind.SELECTOR -> ColorTokens.SYNTAX_SELECTOR
            TokenKind.PROPERTY_NAME -> ColorTokens.SYNTAX_PROPERTY
            TokenKind.PUNCTUATION -> ColorTokens.SYNTAX_PUNCTUATION
            TokenKind.OPERATOR -> ColorTokens.SYNTAX_OPERATOR
            TokenKind.INVALID_OR_INCOMPLETE -> ColorTokens.ERROR
        }

}
