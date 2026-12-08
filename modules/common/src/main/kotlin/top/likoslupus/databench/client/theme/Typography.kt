package top.likoslupus.databench.client.theme

enum class TextRole {

    UI_BODY,
    UI_CAPTION,
    UI_TITLE,
    CODE,

}

object Typography {

    fun lineHeight(role: TextRole, fontLineHeight: Int): Int =
        when (role) {
            TextRole.UI_TITLE -> fontLineHeight + 4
            TextRole.UI_BODY -> fontLineHeight + 2
            TextRole.UI_CAPTION -> fontLineHeight
            TextRole.CODE -> fontLineHeight + TypographyTokens.EDITOR_LINE_PADDING
        }

}
