package top.likoslupus.databench.core.editor

class Keymap(
    private val bindings: Map<KeyChord, EditorCommand>,
) {

    fun commandFor(
        key: EditorKey,
        ctrl: Boolean,
        shift: Boolean,
        alt: Boolean
    ): EditorCommand? =
        bindings[KeyChord(key, ctrl = ctrl, shift = shift, alt = alt)]

    companion object {

        fun default(): Keymap {
            val bindings = LinkedHashMap<KeyChord, EditorCommand>()

            fun bind(
                key: EditorKey,
                ctrl: Boolean = false,
                shift: Boolean = false,
                command: EditorCommand,
            ) {
                bindings[KeyChord(key, ctrl = ctrl, shift = shift)] = command
            }

            fun move(key: EditorKey, motion: CaretMotion, ctrl: Boolean = false) {
                bind(
                    key,
                    ctrl = ctrl,
                    command = EditorCommand.MoveCaret(motion)
                )
                bind(
                    key,
                    ctrl = ctrl,
                    shift = true,
                    command = EditorCommand.MoveCaret(motion, extend = true)
                )
            }

            move(EditorKey.LEFT, CaretMotion.LEFT)
            move(EditorKey.LEFT, CaretMotion.WORD_LEFT, ctrl = true)
            move(EditorKey.RIGHT, CaretMotion.RIGHT)
            move(EditorKey.RIGHT, CaretMotion.WORD_RIGHT, ctrl = true)
            move(EditorKey.UP, CaretMotion.UP)
            move(EditorKey.DOWN, CaretMotion.DOWN)
            move(EditorKey.HOME, CaretMotion.DOCUMENT_START, ctrl = true)
            move(EditorKey.END, CaretMotion.DOCUMENT_END, ctrl = true)
            move(EditorKey.PAGE_UP, CaretMotion.PAGE_UP)
            move(EditorKey.PAGE_DOWN, CaretMotion.PAGE_DOWN)

            bind(EditorKey.HOME, command = EditorCommand.SmartHome())
            bind(EditorKey.HOME, shift = true, command = EditorCommand.SmartHome(extend = true))
            bind(EditorKey.END, command = EditorCommand.SmartEnd())
            bind(EditorKey.END, shift = true, command = EditorCommand.SmartEnd(extend = true))

            bind(
                EditorKey.BACKSPACE,
                command = EditorCommand.Delete(DeleteMotion.BACKWARD)
            )
            bind(
                EditorKey.BACKSPACE,
                ctrl = true,
                command = EditorCommand.Delete(DeleteMotion.WORD_BACKWARD)
            )
            bind(
                EditorKey.DELETE,
                command = EditorCommand.Delete(DeleteMotion.FORWARD)
            )
            bind(
                EditorKey.DELETE,
                ctrl = true,
                command = EditorCommand.Delete(DeleteMotion.WORD_FORWARD)
            )
            bind(
                EditorKey.ENTER,
                command = EditorCommand.Newline
            )
            bind(
                EditorKey.TAB,
                command = EditorCommand.Tab
            )
            bind(
                EditorKey.TAB,
                shift = true,
                command = EditorCommand.UnindentSelection
            )

            bind(
                EditorKey.A,
                ctrl = true,
                command = EditorCommand.SelectAll
            )
            bind(
                EditorKey.C,
                ctrl = true,
                command = EditorCommand.Copy
            )
            bind(
                EditorKey.X,
                ctrl = true,
                command = EditorCommand.Cut
            )
            bind(
                EditorKey.V,
                ctrl = true,
                command = EditorCommand.Paste
            )
            bind(
                EditorKey.Z,
                ctrl = true,
                command = EditorCommand.Undo
            )
            bind(
                EditorKey.Z,
                ctrl = true,
                shift = true,
                command = EditorCommand.Redo
            )

            return Keymap(bindings)
        }

    }

}
