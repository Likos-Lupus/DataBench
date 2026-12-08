package top.likoslupus.databench.presentation.keymap

sealed interface KeyGesture {

    val displayName: String

    data class Chord(
        val stroke: KeyStroke,
    ) : KeyGesture {

        override val displayName: String
            get() = stroke.displayName

    }

    data class DoubleTap(
        val key: KeyToken,
    ) : KeyGesture {

        override val displayName: String
            get() = "${key.label} ${key.label}"

    }

    data class DoubleChord(
        val stroke: KeyStroke,
    ) : KeyGesture {

        override val displayName: String
            get() = "${stroke.displayName} ${stroke.displayName}"

    }

}
