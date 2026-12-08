package top.likoslupus.databench.language.api

import top.likoslupus.databench.core.document.TextRange

data class TokenSpan(
    val range: TextRange,
    val kind: TokenKind,
)
