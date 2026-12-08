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
    val viewKey: String = "",
    options: EditorOptions = EditorOptions(),
) {

    var options: EditorOptions = options.normalized

    var selections: EditorSelectionSet = EditorSelectionSet.single(Selection(0, 0))
        private set

    val selection: Selection
        get() = selections.primarySelection

    var readOnly: Boolean = false

    var pageSize: Int = 10

    var indentationStrategy: IndentationStrategy = BracketIndentationStrategy

    /**
     * Returns true when [offset] sits inside a string or comment for the active language. The
     * presentation layer supplies this using the lexical layer; without it, auto-pair and smart
     * indentation stay conservative.
     */
    var typingGuard: ((Int) -> Boolean)? = null

    /**
     * Invoked after undo/redo with the originating view key. Each view ignores keys that do not
     * belong to it; the document session uses it to restore the origin view's selection.
     */
    var onRestoreSelection: ((String, EditorSelectionSet) -> Unit)? = null

    private var goalColumns = HashMap<CaretId, Int>()
    private var imeActive = false
    private var nextCaretId = 1L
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

    fun setSelections(set: EditorSelectionSet) {
        endTyping()
        selections = normalizeSelectionSet(set)
        goalColumns.clear()
    }

    fun setCaret(offset: Int) {
        endTyping()
        val text = document.snapshot().text
        val caret = normalizeCaretOffset(text, offset, lineIndex())
        selections = EditorSelectionSet.single(Selection(caret, caret))
        goalColumns.clear()
    }

    fun setSelection(anchor: Int, caret: Int) {
        endTyping()
        val text = document.snapshot().text
        val index = lineIndex()
        selections = EditorSelectionSet.single(
            Selection(
                normalizeCaretOffset(text, anchor, index),
                normalizeCaretOffset(text, caret, index),
            )
        )
        goalColumns.clear()
    }

    fun selectWordAt(offset: Int) {
        endTyping()
        val text = document.snapshot().text
        val range = TextBoundaries.wordRange(text, offset)
        selections = EditorSelectionSet.single(Selection(range.start, range.end))
        goalColumns.clear()
    }

    fun selectLineAt(offset: Int) {
        endTyping()
        val index = lineIndex()
        val line = index.lineOf(offset)
        selections = EditorSelectionSet.single(
            Selection(index.lineStart(line), index.lineEndIncludingEol(line))
        )
        goalColumns.clear()
    }

    fun selectAll() {
        endTyping()
        val length = document.snapshot().length
        selections = EditorSelectionSet.single(Selection(0, length))
        goalColumns.clear()
    }

    fun dispatch(command: EditorCommand): Boolean {
        if (readOnly && command.mutatesDocument)
            return false

        when (command) {
            is EditorCommand.MoveCaret -> {
                endTyping()
                moveCaret(command.motion, command.extend)
            }

            is EditorCommand.SmartHome -> {
                endTyping()
                smartHome(command.extend)
            }

            is EditorCommand.SmartEnd -> {
                endTyping()
                smartEnd(command.extend)
            }

            is EditorCommand.Delete -> {
                endTyping()
                delete(command.motion)
            }

            EditorCommand.DeleteLine -> {
                endTyping()
                deleteLine()
            }

            EditorCommand.DuplicateLineOrSelection -> {
                endTyping()
                duplicateLineOrSelection()
            }

            EditorCommand.JoinLines -> {
                endTyping()
                joinLines()
            }

            EditorCommand.IndentSelection -> {
                endTyping()
                indentLines()
            }

            EditorCommand.UnindentSelection -> {
                endTyping()
                unindentLines()
            }

            EditorCommand.Newline -> {
                endTyping()
                smartNewline()
            }

            EditorCommand.Tab -> {
                endTyping()
                if (selections.selections.any { !it.isEmpty }) {
                    indentLines()
                } else {
                    insertText(options.indentUnit, InsertKind.COMMAND)
                }
            }

            EditorCommand.AddCaretAbove ->
                return addCaret(-1)

            EditorCommand.AddCaretBelow ->
                return addCaret(1)

            EditorCommand.SelectNextOccurrence ->
                return selectNextOccurrence()

            EditorCommand.ClearSecondaryCarets ->
                return clearSecondaryCarets()

            EditorCommand.SelectAll ->
                selectAll()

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

            EditorCommand.Undo ->
                return undo()

            EditorCommand.Redo ->
                return redo()
        }
        return true
    }

    fun insertText(text: String, kind: InsertKind = InsertKind.TYPING) {
        if (readOnly || text.isEmpty())
            return

        val sanitized = TextBoundaries.sanitize(text)
        val replacement = if (kind == InsertKind.PASTE) {
            LineEndings.normalize(sanitized, preferredEol)
        } else {
            sanitized
        }
        if (replacement.isEmpty())
            return

        val before = selections
        val restrictedIme = kind == InsertKind.IME && imeActive
        val editable = if (restrictedIme) {
            listOf(selections.primary)
        } else {
            editableSelections()
        }
        val paired = kind == InsertKind.TYPING &&
                options.autoPair &&
                replacement.length == Character.charCount(replacement.codePointAt(0))

        val plans = ArrayList<PlannedEdit>()
        val unplanned = ArrayList<CaretSelection>()
        if (restrictedIme) {
            selections.selections.forEach {
                if (it.id != selections.primaryCaretId) unplanned += it
            }
        }

        editable.forEach { selection ->
            if (!paired) {
                plans += plannedReplacement(selection, replacement)
                return@forEach
            }

            val codePoint = replacement.codePointAt(0)
            val character = if (Character.isBmpCodePoint(codePoint)) codePoint.toChar() else '\u0000'
            val textNow = document.snapshot().text
            val range = selection.normalizedRange()
            val atCaret = range.start
            val next = if (range.isEmpty && atCaret < textNow.length) textNow[atCaret] else '\u0000'
            val previous = if (range.isEmpty && atCaret > 0) textNow[atCaret - 1] else '\u0000'

            when {
                range.isEmpty && isClosingPair(character) && next == character -> {
                    unplanned += CaretSelection(selection.id, atCaret + 1, atCaret + 1)
                }

                range.isEmpty && isOpeningPair(character) && canAutoPair(
                    character,
                    previous,
                    next,
                    atCaret,
                ) -> {
                    plans += PlannedEdit(
                        id = selection.id,
                        edit = TextEdit(range, replacement + pairingCloser(character)),
                        anchorAfter = atCaret + 1,
                        caretAfter = atCaret + 1,
                    )
                }

                else -> plans += plannedReplacement(selection, replacement)
            }
        }

        commitPlanned(plans, unplanned, before, kind)
    }

    fun beginImeCommit() {
        if (imeActive)
            return
        imeActive = true
        undoManager.begin(selections, IME_MERGE_KEY, viewKey)
    }

    fun endImeCommit() {
        if (!imeActive)
            return
        imeActive = false
        undoManager.end(selections)
    }

    fun undo(): Boolean {
        if (readOnly)
            return false

        endTyping()
        val entry = undoManager.undo()
            ?: return false
        document.applySequential(
            entry.edits.asReversed().map {
                it.inverse().let { inverse ->
                    TextEdit(inverse.range, inverse.insertedText)
                }
            }
        )
        lineIndexCache = null
        goalColumns.clear()
        val length = document.length
        selections = if (entry.originView == viewKey) {
            normalizeSelectionSet(entry.selectionBefore.clamp(length))
        } else {
            normalizeSelectionSet(selections.clamp(length))
        }
        entry.originView?.let { origin ->
            onRestoreSelection?.invoke(origin, entry.selectionBefore.clamp(length))
        }
        return true
    }

    fun redo(): Boolean {
        if (readOnly)
            return false
        endTyping()
        val entry = undoManager.redo()
            ?: return false
        document.applySequential(
            entry.edits.map { TextEdit(it.range, it.insertedText) }
        )
        lineIndexCache = null
        goalColumns.clear()
        val length = document.length
        selections = if (entry.originView == viewKey) {
            normalizeSelectionSet(entry.selectionAfter.clamp(length))
        } else {
            normalizeSelectionSet(selections.clamp(length))
        }
        entry.originView?.let { origin ->
            onRestoreSelection?.invoke(origin, entry.selectionAfter.clamp(length))
        }
        return true
    }

    fun reset(text: String) {
        document.reset(text)
        selections = EditorSelectionSet.single(Selection(0, 0))
        undoManager.clear()
        lineIndexCache = null
        goalColumns.clear()
        imeActive = false
    }

    fun resetSelections() {
        endTyping()
        selections = EditorSelectionSet.single(Selection(0, 0))
        goalColumns.clear()
        lineIndexCache = null
        imeActive = false
    }

    fun addCaretAt(offset: Int): Boolean {
        endTyping()
        val text = document.snapshot().text
        val index = lineIndex()
        val target = normalizeCaretOffset(text, offset, index)
        if (selections.selections.any { it.anchor == target && it.caret == target }) return false
        selections = selections.add(CaretSelection(newCaretId(), target, target))
        goalColumns.clear()
        return true
    }

    fun addCaretOnLine(line: Int, column: Int): Boolean {
        val index = lineIndex()
        if (line !in 0 until index.lineCount) return false
        return addCaretAt(index.offsetOf(line, column))
    }

    fun lineRangeForOffset(offset: Int): TextRange {
        val index = lineIndex()
        val line = index.lineOf(offset)
        return TextRange(index.lineStart(line), index.lineEndIncludingEol(line))
    }

    fun restoreSelectionForHistory(origin: String, set: EditorSelectionSet) {
        if (origin != viewKey)
            return
        selections = normalizeSelectionSet(set.clamp(document.length))
        goalColumns.clear()
    }

    /**
     * Called when another split view changed the shared document. Offsets are clamped and moved
     * out of surrogate interiors; duplicate carets are collapsed deterministically.
     */
    fun normalizeAfterExternalEdit() {
        selections = normalizeSelectionSet(selections.clamp(document.length))
        goalColumns.clear()
        lineIndexCache = null
    }

    /**
     * Applies one atomic bulk replacement (Replace All, formatting-like operations). The caret
     * collapses to the first edit and the whole batch is one undo transaction.
     */
    fun applyBulkEdits(edits: List<TextEdit>): Boolean {
        if (readOnly || edits.isEmpty())
            return false
        endTyping()
        val before = selections
        val sanitized = edits.map {
            TextEdit(
                range = it.range,
                text = LineEndings.normalize(TextBoundaries.sanitize(it.text), preferredEol),
            )
        }
        val applied = document.apply(sanitized)
        val first = sanitized.minOf { it.range.start }
        val caret = normalizeCaretOffset(document.snapshot().text, first, lineIndex())
        selections = EditorSelectionSet.single(Selection(caret, caret))
        undoManager.record(applied, before, selections, viewKey)
        lineIndexCache = null
        goalColumns.clear()
        return true
    }

    fun endTyping() {
        imeActive = false
        undoManager.end(selections)
    }

    private data class PlannedEdit(
        val id: CaretId,
        val edit: TextEdit,
        val anchorAfter: Int,
        val caretAfter: Int,
    )

    private fun plannedReplacement(
        selection: CaretSelection,
        replacement: String,
    ): PlannedEdit {
        val range = selection.normalizedRange()
        val target = range.start + replacement.length
        return PlannedEdit(
            id = selection.id,
            edit = TextEdit(range, replacement),
            anchorAfter = target,
            caretAfter = target,
        )
    }

    private fun commitPlanned(
        plans: List<PlannedEdit>,
        unplanned: List<CaretSelection>,
        before: EditorSelectionSet,
        kind: InsertKind,
        mapUnplannedAfterInsertions: Boolean = false,
    ) {
        if (plans.isEmpty() && unplanned.isEmpty())
            return

        val sortedPlans = plans.sortedWith(
            compareByDescending<PlannedEdit> { it.edit.range.start }
                    .thenByDescending { it.edit.range.end }
        )
        val applied = document.apply(sortedPlans.map { it.edit })
        val length = document.length
        lineIndexCache = null
        goalColumns.clear()

        val newSelections = ArrayList<CaretSelection>(sortedPlans.size + unplanned.size)
        sortedPlans.forEachIndexed { index, plan ->
            val shiftFromLower = sortedPlans.drop(index + 1).sumOf {
                it.edit.text.length - it.edit.range.length
            }
            val anchor = (plan.anchorAfter + shiftFromLower).coerceIn(0, length)
            val caret = (plan.caretAfter + shiftFromLower).coerceIn(0, length)
            newSelections += CaretSelection(plan.id, anchor, caret)
        }
        unplanned.forEach { selection ->
            val mapped = when {
                mapUnplannedAfterInsertions -> OffsetMapping.mapSelectionAfterInsertions(
                    selection,
                    applied
                )

                else -> OffsetMapping.mapSelection(selection, applied)
            }
            newSelections += mapped.clamp(length)
        }

        val primaryId = when {
            newSelections.any { it.id == before.primaryCaretId } -> before.primaryCaretId
            newSelections.isNotEmpty() -> newSelections.first().id
            else -> before.primaryCaretId
        }
        val after = normalizeSelectionSet(
            EditorSelectionSet(
                selections = newSelections.ifEmpty { listOf(before.primary) },
                primaryCaretId = primaryId,
            )
        )
        selections = after

        when (kind) {
            InsertKind.TYPING -> {
                undoManager.begin(before, TYPING_MERGE_KEY, viewKey)
                applied.forEach { undoManager.add(it, after) }
            }

            InsertKind.IME -> {
                undoManager.begin(before, IME_MERGE_KEY, viewKey)
                applied.forEach { undoManager.add(it, after) }
            }

            InsertKind.PASTE, InsertKind.COMMAND ->
                undoManager.record(applied, before, after, viewKey)
        }
    }

    private fun moveCaret(motion: CaretMotion, extend: Boolean) {
        val text = document.snapshot().text
        val index = lineIndex()
        val vertical = motion == CaretMotion.UP
                || motion == CaretMotion.DOWN
                || motion == CaretMotion.PAGE_UP
                || motion == CaretMotion.PAGE_DOWN

        if (!vertical)
            goalColumns.clear()

        when (motion) {
            CaretMotion.UP ->
                moveVertical(-1, extend, index)

            CaretMotion.DOWN ->
                moveVertical(1, extend, index)

            CaretMotion.PAGE_UP ->
                moveVertical(-pageSize.coerceAtLeast(1), extend, index)

            CaretMotion.PAGE_DOWN ->
                moveVertical(pageSize.coerceAtLeast(1), extend, index)

            else -> selections.selections.forEach { selection ->
                val target = when (motion) {
                    CaretMotion.LEFT -> previousCaretOffset(text, selection.caret, index)
                    CaretMotion.RIGHT -> nextCaretOffset(text, selection.caret, index)
                    CaretMotion.WORD_LEFT -> TextBoundaries.previousWord(text, selection.caret)
                    CaretMotion.WORD_RIGHT -> TextBoundaries.nextWord(text, selection.caret)
                    CaretMotion.LINE_START -> index.lineStart(index.lineOf(selection.caret))
                    CaretMotion.LINE_END -> index.lineContentEnd(index.lineOf(selection.caret))
                    CaretMotion.DOCUMENT_START -> 0
                    CaretMotion.DOCUMENT_END -> text.length
                }
                updateCaret(selection.id, target, extend)
            }
        }
    }

    private fun moveVertical(delta: Int, extend: Boolean, index: LineIndex) {
        selections.selections.forEach { selection ->
            val currentLine = index.lineOf(selection.caret)
            val targetLine = (currentLine + delta).coerceIn(0, index.lineCount - 1)
            val column = goalColumns.getOrPut(selection.id) {
                index.columnOf(selection.caret)
            }
            updateCaret(selection.id, index.offsetOf(targetLine, column), extend)
        }
    }

    private fun updateCaret(id: CaretId, target: Int, extend: Boolean) {
        val text = document.snapshot().text
        val safe = normalizeCaretOffset(text, target, lineIndex())
        selections = selections.copy(
            selections = selections.selections.map { selection ->
                if (selection.id != id) {
                    selection
                } else if (extend) {
                    selection.copy(caret = safe)
                } else {
                    CaretSelection(id, safe, safe)
                }
            }
        )
    }

    private fun smartHome(extend: Boolean) {
        val text = document.snapshot().text
        val index = lineIndex()
        selections.selections.forEach { selection ->
            val line = index.lineOf(selection.caret)
            val lineStart = index.lineStart(line)
            val contentEnd = index.lineContentEnd(line)
            var firstContent = lineStart
            while (firstContent < contentEnd && text[firstContent].isWhitespace()) firstContent++
            val target = if (selection.caret == firstContent) lineStart else firstContent
            updateCaret(selection.id, target, extend)
        }
        goalColumns.clear()
    }

    private fun smartEnd(extend: Boolean) {
        val index = lineIndex()
        selections.selections.forEach { selection ->
            val line = index.lineOf(selection.caret)
            updateCaret(selection.id, index.lineContentEnd(line), extend)
        }
        goalColumns.clear()
    }

    private fun delete(motion: DeleteMotion) {
        val text = document.snapshot().text
        val before = selections
        val plans = ArrayList<PlannedEdit>()
        val unplanned = ArrayList<CaretSelection>()

        editableSelections().forEach { selection ->
            val range = selection.normalizedRange()
            if (!range.isEmpty) {
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(range, ""),
                    anchorAfter = range.start,
                    caretAfter = range.start,
                )
                return@forEach
            }
            val caret = selection.caret
            val target = when (motion) {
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
            if (target.isEmpty) {
                unplanned += selection
            } else {
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(target, ""),
                    anchorAfter = target.start,
                    caretAfter = target.start,
                )
            }
        }

        if (plans.isEmpty()) {
            if (unplanned.isNotEmpty()) {
                selections = EditorSelectionSet(
                    selections = unplanned,
                    primaryCaretId = before.primaryCaretId
                            .takeIf { id -> unplanned.any { it.id == id } }
                        ?: unplanned.first().id,
                )
            }
            return
        }
        commitPlanned(plans, unplanned, before, InsertKind.COMMAND)
    }

    private fun smartNewline() {
        val text = document.snapshot().text
        val index = lineIndex()
        val before = selections
        val unit = options.indentUnit
        val plans = editableSelections().map { selection ->
            val range = selection.normalizedRange()
            val start = range.start
            val line = index.lineOf(start)
            val lineStart = index.lineStart(line)
            val contentEnd = index.lineContentEnd(line)
            val indentLimit = start.coerceIn(lineStart, contentEnd)
            var indentEnd = lineStart
            while (indentEnd < indentLimit && (text[indentEnd] == ' ' || text[indentEnd] == '\t')) {
                indentEnd++
            }
            val indent = text.substring(lineStart, indentEnd)
            val previous = if (start > 0) text[start - 1] else '\u0000'
            val next = if (start < text.length) text[start] else '\u0000'
            val guard = typingGuard?.invoke(start) == true

            val insertion: String
            val caretOffset: Int
            if (
                !guard &&
                (previous == '{' || previous == '[') &&
                next == matchingCloser(previous)
            ) {
                insertion = preferredEol + indent + unit + preferredEol + indent
                caretOffset = preferredEol.length + indent.length + unit.length
            } else if (
                !guard &&
                indentationStrategy.increasesIndentAfter(previous)
            ) {
                insertion = preferredEol + indent + unit
                caretOffset = insertion.length
            } else {
                insertion = preferredEol + indent
                caretOffset = insertion.length
            }
            PlannedEdit(
                id = selection.id,
                edit = TextEdit(range, insertion),
                anchorAfter = start + caretOffset,
                caretAfter = start + caretOffset,
            )
        }
        commitPlanned(plans, emptyList(), before, InsertKind.COMMAND)
    }

    private fun deleteLine() {
        val text = document.snapshot().text
        val index = lineIndex()
        val before = selections
        val ranges = LinkedHashMap<TextRange, CaretId>()
        editableSelections().forEach { selection ->
            val lines = touchedLines(index, selection)
            val first = lines.first
            val last = lines.last
            var start = index.lineStart(first)
            var end = index.lineEndIncludingEol(last)
            if (
                first == last &&
                last == index.lineCount - 1 &&
                index.lineCount > 1
            ) {
                start = index.lineContentEnd(last - 1)
                end = text.length
            }
            if (start >= end) return@forEach
            val range = TextRange(start, end)
            val existing = ranges[range]
            if (existing == null || selection.id == before.primaryCaretId) {
                ranges[range] = selection.id
            }
        }
        val plans = ranges.map { (range, id) ->
            PlannedEdit(
                id = id,
                edit = TextEdit(range, ""),
                anchorAfter = range.start,
                caretAfter = range.start,
            )
        }
        if (plans.isEmpty()) return
        commitPlanned(plans, emptyList(), before, InsertKind.COMMAND)
    }

    private fun duplicateLineOrSelection() {
        val text = document.snapshot().text
        val index = lineIndex()
        val before = selections
        val plans = ArrayList<PlannedEdit>()

        editableSelections().forEach { selection ->
            val range = selection.normalizedRange()
            if (!range.isEmpty) {
                val duplicate = text.substring(range.start, range.end)
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(TextRange.caret(range.end), duplicate),
                    anchorAfter = range.end,
                    caretAfter = range.end + duplicate.length,
                )
                return@forEach
            }

            val line = index.lineOf(selection.caret)
            val lineStart = index.lineStart(line)
            val contentEnd = index.lineContentEnd(line)
            val lineEnd = index.lineEndIncludingEol(line)
            val lineText = text.substring(lineStart, lineEnd)
            if (lineText.isEmpty()) {
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(TextRange.caret(lineStart), preferredEol),
                    anchorAfter = lineStart + preferredEol.length,
                    caretAfter = lineStart + preferredEol.length,
                )
                return@forEach
            }

            if (lineEnd == lineStart + lineText.length && lineEnd == text.length &&
                !lineText.endsWith('\n') && !lineText.endsWith('\r')
            ) {
                val insertion = preferredEol + lineText
                val column = selection.caret - lineStart
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(TextRange.caret(text.length), insertion),
                    anchorAfter = text.length + preferredEol.length + column,
                    caretAfter = text.length + preferredEol.length + column,
                )
            } else {
                val insertionPoint = lineEnd
                val column = selection.caret - lineStart
                plans += PlannedEdit(
                    id = selection.id,
                    edit = TextEdit(TextRange.caret(insertionPoint), lineText),
                    anchorAfter = insertionPoint + column,
                    caretAfter = insertionPoint + column,
                )
            }
        }
        val deduped = dedupe(plans)
        if (deduped.isEmpty()) return
        commitPlanned(deduped, emptyList(), before, InsertKind.COMMAND)
    }

    private fun joinLines() {
        val text = document.snapshot().text
        val index = lineIndex()
        val before = selections
        val plans = ArrayList<PlannedEdit>()

        editableSelections().forEach { selection ->
            val line = index.lineOf(selection.caret)
            if (line + 1 >= index.lineCount) return@forEach
            val contentEnd = index.lineContentEnd(line)
            val nextStart = index.lineStart(line + 1)
            val nextEnd = index.lineContentEnd(line + 1)
            var nextContent = nextStart
            while (nextContent < nextEnd && text[nextContent].isWhitespace()) nextContent++
            val left = if (contentEnd > index.lineStart(line)) text[contentEnd - 1] else ' '
            val right = if (nextContent < nextEnd) text[nextContent] else ' '
            val separator = if (isWord(left) && isWord(right)) " " else ""
            val range = TextRange(contentEnd, nextContent)
            plans += PlannedEdit(
                id = selection.id,
                edit = TextEdit(range, separator),
                anchorAfter = contentEnd + separator.length,
                caretAfter = contentEnd + separator.length,
            )
        }
        val deduped = dedupe(plans)
        if (deduped.isEmpty()) return
        commitPlanned(deduped, emptyList(), before, InsertKind.COMMAND)
    }

    private fun indentLines() {
        val index = lineIndex()
        val before = selections
        val lineStarts = editableSelections()
                .flatMap { linesTouched(index, it) }
                .distinct()
                .sorted()
        val unit = options.indentUnit
        val plans = lineStarts.map { line ->
            PlannedEdit(
                id = newCaretId(),
                edit = TextEdit(TextRange.caret(index.lineStart(line)), unit),
                anchorAfter = index.lineStart(line),
                caretAfter = index.lineStart(line),
            )
        }
        if (plans.isEmpty()) return
        val sorted = plans.sortedByDescending { it.edit.range.start }
        val applied = document.apply(sorted.map { it.edit })
        lineIndexCache = null
        goalColumns.clear()
        val mapped = before.mapOffsets { offset ->
            OffsetMapping.mapOffsetAfterInsertions(offset, applied)
        }
        selections = normalizeSelectionSet(mapped.clamp(document.length))
        undoManager.record(applied, before, selections, viewKey)
    }

    private fun unindentLines() {
        val text = document.snapshot().text
        val index = lineIndex()
        val before = selections
        val lineStarts = editableSelections()
                .flatMap { linesTouched(index, it) }
                .distinct()
                .sorted()
        val plans = lineStarts.mapNotNull { line ->
            val start = index.lineStart(line)
            val contentEnd = index.lineContentEnd(line)
            var end = start
            if (end < contentEnd && text[end] == '\t') {
                end++
            } else {
                var spaces = 0
                while (
                    end < contentEnd &&
                    spaces < options.normalized.tabWidth &&
                    text[end] == ' '
                ) {
                    end++
                    spaces++
                }
            }
            if (end == start) null else PlannedEdit(
                id = newCaretId(),
                edit = TextEdit(TextRange(start, end), ""),
                anchorAfter = start,
                caretAfter = start,
            )
        }
        if (plans.isEmpty()) return
        val sorted = plans.sortedByDescending { it.edit.range.start }
        val applied = document.apply(sorted.map { it.edit })
        lineIndexCache = null
        goalColumns.clear()
        val mapped = before.mapOffsets { offset ->
            OffsetMapping.mapOffset(offset, applied)
        }
        selections = normalizeSelectionSet(mapped.clamp(document.length))
        undoManager.record(applied, before, selections, viewKey)
    }

    private fun addCaret(delta: Int): Boolean {
        endTyping()
        val selection = selections.primary
        val index = lineIndex()
        val line = index.lineOf(selection.caret)
        val targetLine = line + delta
        if (targetLine !in 0 until index.lineCount) return false
        val column = index.columnOf(selection.caret)
        val text = document.snapshot().text
        val target = normalizeCaretOffset(text, index.offsetOf(targetLine, column), index)
        if (selections.selections.any { it.anchor == target && it.caret == target }) return false
        selections = selections.add(CaretSelection(newCaretId(), target, target))
        goalColumns.clear()
        return true
    }

    private fun selectNextOccurrence(): Boolean {
        endTyping()
        val text = document.snapshot().text
        val index = lineIndex()
        val primary = selections.primary
        val range = if (primary.isEmpty) {
            TextBoundaries.wordRange(text, primary.caret)
        } else {
            primary.normalizedRange()
        }
        if (range.isEmpty) return false
        val needle = text.substring(range.start, range.end)
        if (needle.isEmpty()) return false

        if (primary.isEmpty) {
            selections = selections.copy(
                selections = selections.selections.map {
                    if (it.id == selections.primaryCaretId) {
                        CaretSelection(it.id, range.start, range.end)
                    } else {
                        it
                    }
                }
            )
            goalColumns.clear()
            return true
        }

        val existing = selections.selections.map { it.normalizedRange() }
        var from = range.end
        var wrapped = false
        var attempts = 0
        while (attempts++ <= text.length) {
            val found = text.indexOf(needle, from)
            if (found < 0) {
                if (wrapped) return false
                wrapped = true
                from = 0
                continue
            }
            val candidate = TextRange(found, found + needle.length)
            val overlaps = existing.any { it.start < candidate.end && candidate.start < it.end }
            if (!overlaps) {
                val safeStart = normalizeCaretOffset(text, candidate.start, index)
                val safeEnd = normalizeCaretOffset(text, candidate.end, index)
                selections = selections.add(CaretSelection(newCaretId(), safeStart, safeEnd))
                goalColumns.clear()
                return true
            }
            from = candidate.end
            if (from <= found) from = found + 1
        }
        return false
    }

    private fun clearSecondaryCarets(): Boolean {
        if (selections.selections.size == 1) return false
        selections = selections.withoutSecondaryCarets()
        goalColumns.clear()
        return true
    }

    private fun copySelection() {
        val pieces = selections.selections
                .filter { !it.isEmpty }
                .sortedBy { it.start }
                .map { it.normalizedRange() }
        if (pieces.isEmpty()) return
        val text = document.snapshot().text
        clipboard.write(
            pieces.joinToString(preferredEol) { text.substring(it.start, it.end) }
        )
    }

    private fun cutSelection() {
        val nonEmpty = editableSelections().filter { !it.isEmpty }
        if (nonEmpty.isEmpty()) return
        val text = document.snapshot().text
        clipboard.write(
            nonEmpty.sortedBy { it.start }
                    .joinToString(preferredEol) { text.substring(it.start, it.end) }
        )
        val before = selections
        val plans = nonEmpty.map { selection ->
            val range = selection.normalizedRange()
            PlannedEdit(
                id = selection.id,
                edit = TextEdit(range, ""),
                anchorAfter = range.start,
                caretAfter = range.start,
            )
        }
        val empty = editableSelections().filter {
            it.isEmpty && nonEmpty.none { n ->
                n.id == it.id
            }
        }
        commitPlanned(plans, empty, before, InsertKind.COMMAND)
    }

    private fun paste() {
        val text = clipboard.read() ?: return
        if (text.isEmpty()) return
        insertText(text, InsertKind.PASTE)
    }

    private fun editableSelections(): List<CaretSelection> {
        val text = document.snapshot().text
        val index = lineIndex()
        val normalized = selections.selections.map {
            it.copy(
                anchor = normalizeCaretOffset(text, it.anchor, index),
                caret = normalizeCaretOffset(text, it.caret, index),
            )
        }.sortedWith(compareBy<CaretSelection> { it.start }.thenBy { it.end })

        val merged = ArrayList<CaretSelection>()
        normalized.forEach { selection ->
            val last = merged.lastOrNull()
            val overlaps = last != null && (
                    selection.start < last.end ||
                            (selection.start == last.start && selection.end == last.end)
                    )
            if (last == null || !overlaps) {
                merged += selection
            } else {
                val start = minOf(last.start, selection.start)
                val end = maxOf(last.end, selection.end)
                val id = if (
                    last.id == selections.primaryCaretId ||
                    selection.id == selections.primaryCaretId
                ) {
                    selections.primaryCaretId
                } else {
                    last.id
                }
                merged[merged.lastIndex] = CaretSelection(id, start, end)
            }
        }
        return merged
    }

    private fun linesTouched(index: LineIndex, selection: CaretSelection): List<Int> {
        val lines = touchedLines(index, selection)
        return (lines.first..lines.last).toList()
    }

    private fun touchedLines(index: LineIndex, selection: CaretSelection): IntRange {
        if (selection.isEmpty) {
            val line = index.lineOf(selection.caret)
            return line..line
        }
        var first = index.lineOf(selection.start)
        var last = index.lineOf(selection.end)
        if (
            last > first &&
            selection.end == index.lineStart(last)
        ) {
            last--
        }
        return first..last.coerceAtLeast(first)
    }

    private fun canAutoPair(
        character: Char,
        previous: Char,
        next: Char,
        offset: Int,
    ): Boolean {
        if (typingGuard?.invoke(offset) == true) return false
        if (character == '"' || character == '\'') {
            if (next == character) return false
            if (previous.isLetterOrDigit() && next.isLetterOrDigit()) return false
            return true
        }
        if (isWord(previous) && isWord(next)) return false
        return true
    }

    private fun pairingCloser(character: Char): Char? =
        when (character) {
            '(' -> ')'
            '[' -> ']'
            '{' -> '}'
            '"' -> '"'
            '\'' -> '\''
            else -> null
        }

    private fun isOpeningPair(character: Char): Boolean =
        character == '(' || character == '[' || character == '{' ||
                character == '"' || character == '\''

    private fun isClosingPair(character: Char): Boolean =
        character == ')' || character == ']' || character == '}' ||
                character == '"' || character == '\''

    private fun matchingCloser(character: Char): Char =
        when (character) {
            '{' -> '}'
            '[' -> ']'
            '(' -> ')'
            else -> '\u0000'
        }

    private fun isWord(character: Char): Boolean =
        character.isLetterOrDigit() || character == '_'

    private fun dedupe(plans: List<PlannedEdit>): List<PlannedEdit> {
        val byRange = LinkedHashMap<TextRange, PlannedEdit>()
        plans.forEach { plan ->
            val existing = byRange[plan.edit.range]
            if (existing == null || plan.id == selections.primaryCaretId) {
                byRange[plan.edit.range] = plan
            }
        }
        return byRange.values.toList()
    }

    private fun normalizeSelectionSet(set: EditorSelectionSet): EditorSelectionSet {
        val text = document.snapshot().text
        val index = lineIndex()
        val normalized = set.selections.map {
            it.copy(
                anchor = normalizeCaretOffset(text, it.anchor, index),
                caret = normalizeCaretOffset(text, it.caret, index),
            )
        }
        val seen = LinkedHashMap<Pair<Int, Int>, CaretSelection>()
        normalized.forEach { selection ->
            val key = selection.anchor to selection.caret
            val existing = seen[key]
            if (existing == null) {
                seen[key] = selection
            } else if (selection.id == set.primaryCaretId) {
                seen[key] = selection
            }
        }
        val values = seen.values.toList()
        val primaryId = set.primaryCaretId.takeIf { id -> values.any { it.id == id } }
            ?: values.first().id
        return EditorSelectionSet(values, primaryId)
    }

    private fun normalizeCaretOffset(
        text: String,
        offset: Int,
        index: LineIndex,
    ): Int = index.normalizeOffset(TextBoundaries.normalizeToCodePoint(text, offset))

    private fun newCaretId(): CaretId =
        CaretId(++nextCaretId)

    private fun previousCaretOffset(
        text: String,
        caret: Int,
        index: LineIndex,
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
        text: String,
        caret: Int,
        index: LineIndex,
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

    companion object {

        const val TAB_TEXT: String = "    "
        private const val TYPING_MERGE_KEY = "typing"
        private const val IME_MERGE_KEY = "ime"

    }

}
