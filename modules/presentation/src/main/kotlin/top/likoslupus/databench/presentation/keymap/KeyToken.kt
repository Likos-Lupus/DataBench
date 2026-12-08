package top.likoslupus.databench.presentation.keymap

enum class KeyToken(val label: String) {

    A("A"),
    B("B"),
    C("C"),
    D("D"),
    E("E"),
    F("F"),
    G("G"),
    H("H"),
    I("I"),
    J("J"),
    K("K"),
    L("L"),
    M("M"),
    N("N"),
    O("O"),
    P("P"),
    Q("Q"),
    R("R"),
    S("S"),
    T("T"),
    U("U"),
    V("V"),
    W("W"),
    X("X"),
    Y("Y"),
    Z("Z"),

    DIGIT_0("0"),
    DIGIT_1("1"),
    DIGIT_2("2"),
    DIGIT_3("3"),
    DIGIT_4("4"),
    DIGIT_5("5"),
    DIGIT_6("6"),
    DIGIT_7("7"),
    DIGIT_8("8"),
    DIGIT_9("9"),

    F1("F1"),
    F2("F2"),
    F3("F3"),
    F4("F4"),
    F5("F5"),
    F6("F6"),
    F7("F7"),
    F8("F8"),
    F9("F9"),
    F10("F10"),
    F11("F11"),
    F12("F12"),

    ESCAPE("Escape"),
    ENTER("Enter"),
    TAB("Tab"),
    SPACE("Space"),
    SHIFT("Shift"),
    LEFT("Left"),
    RIGHT("Right"),
    UP("Up"),
    DOWN("Down"),
    HOME("Home"),
    END("End"),
    PAGE_UP("PageUp"),
    PAGE_DOWN("PageDown"),
    DELETE("Delete"),
    BACKSPACE("Backspace"),
    INSERT("Insert"),
    MINUS("Minus"),
    EQUALS("Equals"),
    PERIOD("Period");

    companion object {

        private val byLabel: Map<String, KeyToken> =
            entries.associateBy { it.label.lowercase() } +
                    entries.associateBy { it.name.lowercase() }

        fun fromLabel(raw: String): KeyToken? =
            byLabel[raw.trim().lowercase()]

    }

}
