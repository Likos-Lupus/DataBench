package top.likoslupus.databench.language.api

enum class TokenKind {

    DEFAULT,
    COMMAND,
    KEYWORD,
    STRING,
    ESCAPE_SEQUENCE,
    NUMBER,
    BOOLEAN,
    NULL_LITERAL,
    COMMENT,
    RESOURCE_LOCATION,
    SELECTOR,
    PROPERTY_NAME,
    PUNCTUATION,
    OPERATOR,
    INVALID_OR_INCOMPLETE,

}
