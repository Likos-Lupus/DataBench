package top.likoslupus.databench.core.document

import java.util.*

class UndoManager(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    data class Entry(
        val edits: List<AppliedEdit>,
        val selectionBefore: EditorSelectionSet,
        val selectionAfter: EditorSelectionSet,
        val originView: String? = null,
    )

    private val undoStack = ArrayDeque<Entry>()
    private val redoStack = ArrayDeque<Entry>()

    private var activeKey: String? = null
    private var activeBefore: EditorSelectionSet? = null
    private var activeAfter: EditorSelectionSet? = null
    private var activeOrigin: String? = null
    private val activeEdits = mutableListOf<AppliedEdit>()

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty() || activeEdits.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun begin(
        selectionBefore: EditorSelectionSet,
        mergeKey: String?,
        originView: String? = null,
    ) {
        if (activeBefore != null && activeKey == mergeKey && activeOrigin == originView) return
        commitActive()
        redoStack.clear()
        activeKey = mergeKey
        activeBefore = selectionBefore
        activeAfter = selectionBefore
        activeOrigin = originView
        activeEdits.clear()
    }

    fun add(edit: AppliedEdit, selectionAfter: EditorSelectionSet) {
        checkNotNull(activeBefore) { "begin() must be called before add()" }
        activeEdits += edit
        activeAfter = selectionAfter
    }

    fun end(selectionAfter: EditorSelectionSet) {
        if (activeBefore == null) return
        activeAfter = selectionAfter
        commitActive()
    }

    fun record(
        edit: AppliedEdit,
        selectionBefore: EditorSelectionSet,
        selectionAfter: EditorSelectionSet,
        originView: String? = null,
    ) {
        record(listOf(edit), selectionBefore, selectionAfter, originView)
    }

    fun record(
        edits: List<AppliedEdit>,
        selectionBefore: EditorSelectionSet,
        selectionAfter: EditorSelectionSet,
        originView: String? = null,
    ) {
        commitActive()
        redoStack.clear()
        if (edits.isEmpty()) return
        push(Entry(edits.toList(), selectionBefore, selectionAfter, originView))
    }

    fun undo(): Entry? {
        commitActive()
        val entry = undoStack.pollLast()
            ?: return null

        redoStack.addLast(entry)
        return entry
    }

    fun redo(): Entry? {
        commitActive()
        val entry = redoStack.pollLast()
            ?: return null

        undoStack.addLast(entry)
        return entry
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        activeKey = null
        activeBefore = null
        activeAfter = null
        activeOrigin = null
        activeEdits.clear()
    }

    private fun commitActive() {
        val before = activeBefore
        if (before != null && activeEdits.isNotEmpty()) {
            push(
                Entry(
                    edits = activeEdits.toList(),
                    selectionBefore = before,
                    selectionAfter = activeAfter ?: before,
                    originView = activeOrigin,
                )
            )
        }
        activeKey = null
        activeBefore = null
        activeAfter = null
        activeOrigin = null
        activeEdits.clear()
    }

    private fun push(entry: Entry) {
        undoStack.addLast(entry)
        while (undoStack.size > maxEntries) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    companion object {

        const val DEFAULT_MAX_ENTRIES: Int = 512

    }

}
