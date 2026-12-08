package top.likoslupus.databench.presentation.keymap

data class KeyStroke(
    val key: KeyToken,
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
) {

    val displayName: String
        get() = buildString {
            if (ctrl) append("Ctrl+")
            if (alt) append("Alt+")
            if (shift) append("Shift+")
            append(key.label)
        }

}
