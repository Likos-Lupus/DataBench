package top.likoslupus.databench.core.editor

import top.likoslupus.databench.core.document.*

enum class InsertKind {

    TYPING,
    PASTE,
    IME,
    COMMAND,

}

class EditorController(
    val document: EditorDocument,
    private val clipboard: Clipboard,
    val keymap: Keymap = Keymap.default(),
    private val undoManager: UndoManager = UndoManager(),
) {

    var selection: Selection = Selection(0, 0)
        private set

    var pageSize: Int = 10

    private var goalColumn: Int? = null
    private var imeActive = false
    private var lineIndexCache: Pair<Long, LineIndex>? = null

    val preferredEol: String get() = document.preferredEol
    val canUndo: Boolean get() = undoManager.canUndo
    val canRedo: Boolean get() = undoManager.canRedo

    fun snapshot() = document.snapshot()

    fun lineIndex(): LineIndex {
        val snapshot = document.snapshot()
        lineIndexCache?.let {
            if (it.first == snapshot.version) return it.second
        }
        val index = LineIndex.of(snapshot.text)
        lineIndexCache = snapshot.version to index
        return index
    }

    fun setCaret(offset: Int) {
        endTyping()
        val text = document.snapshot().text
        val index = lineIndex()
        val caret = normalizeCaretOffset(text, offset, index)
        selection = Selection(caret, caret)
        goalColumn = null
    }

    fun setSelection(anchor: Int, caret: Int) {
        endTyping()
        val text = document.snapshot().text
        val index = lineIndex()
        val safeAnchor = normalizeCaretOffset(text, anchor, index)
        val safeCaret = normalizeCaretOffset(text, caret, index)
        selection = Selection(safeAnchor, safeCaret)
        goalColumn = null
    }

    fun selectWordAt(offset: Int) {
        endTyping()
        val text = document.snapshot().text
        val range = TextBoundaries.wordRange(text, offset)
        selection = Selection(range.start, range.end)
        goalColumn = null
    }

    fun selectLineAt(offset: Int) {
        endTyping()
        val index = lineIndex()
        val line = index.lineOf(offset)
        selection = Selection(
            index.lineStart(line), index.lineEndIncludingEol(line)
        )
        goalColumn = null
    }

    fun selectAll() {
        endTyping()
        val length = document.snapshot().length
        selection = Selection(0, length)
        goalColumn = null
    }

    fun dispatch(command: EditorCommand): Boolean {
        when (command) {
            is EditorCommand.MoveCaret -> {
                endTyping()
                moveCaret(command.motion, command.extend)
            }

            is EditorCommand.Delete -> {
                endTyping()
                delete(command.motion)
            }

            EditorCommand.Newline -> {
                endTyping()
                insertText(preferredEol, InsertKind.COMMAND)
            }

            EditorCommand.Tab -> {
                endTyping()
                insertText(TAB_TEXT, InsertKind.COMMAND)
            }

            EditorCommand.SelectAll -> selectAll()

            EditorCommand.Copy -> {
                endTyping()
                copySelection()
            }

            EditorCommand.Cut -> {
                endTyping()
                cutSelection()
            }

            EditorCommand.Paste -> {
                endTyping()
                paste()
            }

            EditorCommand.Undo -> return undo()

            EditorCommand.Redo -> return redo()
        }
        return true
    }

    fun insertText(text: String, kind: InsertKind = InsertKind.TYPING) {
        if (text.isEmpty()) return

        val sanitized = TextBoundaries.sanitize(text)
        val replacement = if (kind == InsertKind.PASTE) {
            LineEndings.normalize(sanitized, preferredEol)
        } else {
            sanitized
        }

        if (replacement.isEmpty()) return

        val range = selection.normalizedRange()
        val before = selection
        val edit = document.replace(range, replacement)
        val caret = range.start + replacement.length
        selection = Selection(caret, caret)
        lineIndexCache = null
        goalColumn = null

        when (kind) {
            InsertKind.TYPING -> {
                undoManager.begin(before, TYPING_MERGE_KEY)
                undoManager.add(edit, selection)
            }

            InsertKind.IME -> {
                undoManager.begin(before, IME_MERGE_KEY)
                undoManager.add(edit, selection)
            }

            InsertKind.PASTE, InsertKind.COMMAND -> {
                undoManager.record(edit, before, selection)
            }
        }
    }

    fun beginImeCommit() {
        if (imeActive) return
        imeActive = true
        undoManager.begin(selection, IME_MERGE_KEY)
    }

    fun endImeCommit() {
        if (!imeActive) return
        imeActive = false
        undoManager.end(selection)
    }

    fun undo(): Boolean {
        endTyping()
        val entry = undoManager.undo() ?: return false
        entry.edits.asReversed().forEach {
            val inverse = it.inverse()
            document.replace(inverse.range, inverse.insertedText)
        }
        selection = entry.selectionBefore.clamp(document.length)
        lineIndexCache = null
        goalColumn = null
        return true
    }

    fun redo(): Boolean {
        endTyping()
        val entry = undoManager.redo() ?: return false
        entry.edits.forEach {
            document.replace(it.range, it.insertedText)
        }
        selection = entry.selectionAfter.clamp(document.length)
        lineIndexCache = null
        goalColumn = null
        return true
    }

    fun reset(text: String) {
        document.reset(text)
        selection = Selection(0, 0)
        undoManager.clear()
        lineIndexCache = null
        goalColumn = null
        imeActive = false
    }

    private fun moveCaret(motion: CaretMotion, extend: Boolean) {
        val text = document.snapshot().text
        val index = lineIndex()
        val caret = selection.caret

        when (motion) {
            CaretMotion.LEFT -> {
                goalColumn = null
                updateCaret(previousCaretOffset(text, caret, index), extend)
            }

            CaretMotion.RIGHT -> {
                goalColumn = null
                updateCaret(nextCaretOffset(text, caret, index), extend)
            }

            CaretMotion.WORD_LEFT -> {
                goalColumn = null
                updateCaret(TextBoundaries.previousWord(text, caret), extend)
            }

            CaretMotion.WORD_RIGHT -> {
                goalColumn = null
                updateCaret(TextBoundaries.nextWord(text, caret), extend)
            }

            CaretMotion.UP -> moveVertical(
                -1, extend
            )

            CaretMotion.DOWN -> moveVertical(
                1, extend
            )

            CaretMotion.PAGE_UP -> moveVertical(
                -pageSize.coerceAtLeast(1), extend
            )

            CaretMotion.PAGE_DOWN -> moveVertical(
                pageSize.coerceAtLeast(1), extend
            )

            CaretMotion.LINE_START -> {
                goalColumn = null
                updateCaret(index.lineStart(index.lineOf(caret)), extend)
            }

            CaretMotion.LINE_END -> {
                goalColumn = null
                updateCaret(index.lineContentEnd(index.lineOf(caret)), extend)
            }

            CaretMotion.DOCUMENT_START -> {
                goalColumn = null
                updateCaret(0, extend)
            }

            CaretMotion.DOCUMENT_END -> {
                goalColumn = null
                updateCaret(text.length, extend)
            }
        }
    }

    private fun moveVertical(delta: Int, extend: Boolean) {
        val index = lineIndex()
        val currentLine = index.lineOf(selection.caret)
        val targetLine = (currentLine + delta).coerceIn(0, index.lineCount - 1)
        val column = goalColumn ?: index.columnOf(selection.caret)
        goalColumn = column
        updateCaret(index.offsetOf(targetLine, column), extend)
    }

    private fun updateCaret(target: Int, extend: Boolean) {
        val text = document.snapshot().text
        val caret = normalizeCaretOffset(text, target, lineIndex())
        selection = if (extend) {
            selection.copy(caret = caret)
        } else {
            Selection(caret, caret)
        }
    }

    private fun normalizeCaretOffset(
        text: String, offset: Int, index: LineIndex
    ): Int = index.normalizeOffset(TextBoundaries.normalizeToCodePoint(text, offset))

    private fun previousCaretOffset(
        text: String, caret: Int, index: LineIndex
    ): Int {
        val line = index.lineOf(caret)
        val lineStart = index.lineStart(line)
        val contentEnd = index.lineContentEnd(line)
        return when {
            caret > contentEnd -> contentEnd
            caret > lineStart -> TextBoundaries.previousCodePoint(text, caret)
            line > 0 -> index.lineContentEnd(line - 1)
            else -> 0
        }
    }

    private fun nextCaretOffset(
        text: String, caret: Int, index: LineIndex
    ): Int {
        val line = index.lineOf(caret)
        val contentEnd = index.lineContentEnd(line)
        return when {
            caret > contentEnd -> if (line + 1 < index.lineCount) index.lineStart(line + 1)
            else text.length

            caret < contentEnd -> TextBoundaries.nextCodePoint(text, caret)

            line + 1 < index.lineCount -> index.lineStart(line + 1)

            else -> text.length
        }
    }

    private fun delete(motion: DeleteMotion) {
        if (!selection.isEmpty) {
            replaceRange(selection.normalizedRange(), "")
            return
        }

        val text = document.snapshot().text
        val caret = selection.caret
        val range = when (motion) {
            DeleteMotion.BACKWARD -> TextRange(
                TextBoundaries.previousCodePoint(text, caret),
                caret,
            )

            DeleteMotion.FORWARD -> TextRange(
                caret,
                TextBoundaries.nextCodePoint(text, caret),
            )

            DeleteMotion.WORD_BACKWARD -> TextRange(
                TextBoundaries.previousWord(text, caret),
                caret,
            )

            DeleteMotion.WORD_FORWARD -> TextRange(
                caret,
                TextBoundaries.nextWord(text, caret),
            )
        }

        if (range.isEmpty) return
        replaceRange(range, "")
    }

    private fun replaceRange(range: TextRange, replacement: String) {
        val before = selection
        val edit = document.replace(range, replacement)
        val caret = range.start + replacement.length
        selection = Selection(caret, caret)
        lineIndexCache = null
        goalColumn = null
        undoManager.record(edit, before, selection)
    }

    private fun copySelection() {
        val range = selection.normalizedRange()
        if (range.isEmpty) return
        val text = document.snapshot().text
        clipboard.write(text.substring(range.start, range.end))
    }

    private fun cutSelection() {
        val range = selection.normalizedRange()
        if (range.isEmpty) return
        val text = document.snapshot().text
        clipboard.write(text.substring(range.start, range.end))
        replaceRange(range, "")
    }

    private fun paste() {
        val text = clipboard.read() ?: return
        if (text.isEmpty()) return
        insertText(text, InsertKind.PASTE)
    }

    private fun endTyping() {
        imeActive = false
        undoManager.end(selection)
    }

    companion object {

        const val TAB_TEXT: String = "    "
        private const val TYPING_MERGE_KEY = "typing"
        private const val IME_MERGE_KEY = "ime"

    }

}
