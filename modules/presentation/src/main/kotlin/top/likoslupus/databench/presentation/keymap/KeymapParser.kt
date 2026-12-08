package top.likoslupus.databench.presentation.keymap

object KeymapParser {

    fun parse(raw: String): KeyGesture? {
        val trimmed = raw.trim()
        val words = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size == 2 && words[0].equals(words[1], ignoreCase = true)) {
            KeyToken.fromLabel(words[0])?.let { key ->
                return KeyGesture.DoubleTap(key)
            }
        }

        if (words.size == 2) {
            val first = parse(words[0]) as? KeyGesture.Chord
                ?: return null
            val second = parse(words[1]) as? KeyGesture.Chord
                ?: return null
            return if (first.stroke == second.stroke) {
                KeyGesture.DoubleChord(first.stroke)
            } else {
                null
            }
        }

        val parts = trimmed
                .split('+')
                .map { it.trim() }
                .filter { it.isNotEmpty() }

        if (parts.size == 2 && parts[0].equals(parts[1], ignoreCase = true)) {
            val key = KeyToken.fromLabel(parts[0])
                ?: return null
            return KeyGesture.DoubleTap(key)
        }

        if (parts.isEmpty())
            return null

        var ctrl = false
        var alt = false
        var shift = false
        var key: KeyToken? = null

        parts.forEach { part ->
            when (part.lowercase()) {
                "ctrl", "control" -> ctrl = true
                "alt" -> alt = true
                "shift" -> shift = true
                else -> {
                    if (key != null) return null
                    key = KeyToken.fromLabel(part) ?: return null
                }
            }
        }

        val token = key
            ?: return null
        return KeyGesture.Chord(KeyStroke(token, ctrl = ctrl, alt = alt, shift = shift))
    }

    fun format(gesture: KeyGesture): String =
        gesture.displayName

}
