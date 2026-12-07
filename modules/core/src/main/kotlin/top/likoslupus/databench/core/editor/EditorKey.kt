package top.likoslupus.databench.core.editor

enum class EditorKey {

    LEFT,
    RIGHT,
    UP,
    DOWN,
    HOME,
    END,
    PAGE_UP,
    PAGE_DOWN,
    BACKSPACE,
    DELETE,
    ENTER,
    TAB,
    A,
    C,
    V,
    X,
    Y,
    Z,

}

data class KeyChord(
    val key: EditorKey,
    val ctrl: Boolean = false,
    val shift: Boolean = false,
    val alt: Boolean = false,
)
