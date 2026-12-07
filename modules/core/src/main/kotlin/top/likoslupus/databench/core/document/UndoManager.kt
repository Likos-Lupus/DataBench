package top.likoslupus.databench.core.document

import java.util.*

class UndoManager(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {

    data class Entry(
        val edits: List<AppliedEdit>,
        val selectionBefore: Selection,
        val selectionAfter: Selection,
    )

    private val undoStack = ArrayDeque<Entry>()
    private val redoStack = ArrayDeque<Entry>()

    private var activeKey: String? = null
    private var activeBefore: Selection? = null
    private var activeAfter: Selection? = null
    private val activeEdits = mutableListOf<AppliedEdit>()

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
    }

    val canUndo: Boolean get() = undoStack.isNotEmpty() || activeEdits.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun begin(selectionBefore: Selection, mergeKey: String?) {
        if (activeBefore != null && activeKey == mergeKey) return
        commitActive()
        redoStack.clear()
        activeKey = mergeKey
        activeBefore = selectionBefore
        activeAfter = selectionBefore
        activeEdits.clear()
    }

    fun add(edit: AppliedEdit, selectionAfter: Selection) {
        checkNotNull(activeBefore) { "begin() must be called before add()" }
        activeEdits += edit
        activeAfter = selectionAfter
    }

    fun end(selectionAfter: Selection) {
        if (activeBefore == null) return
        activeAfter = selectionAfter
        commitActive()
    }

    fun record(
        edit: AppliedEdit,
        selectionBefore: Selection,
        selectionAfter: Selection
    ) {
        commitActive()
        push(Entry(listOf(edit), selectionBefore, selectionAfter))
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
        activeEdits.clear()
    }

    private fun commitActive() {
        val before = activeBefore
        if (before != null && activeEdits.isNotEmpty()) {
            push(
                Entry(
                    activeEdits.toList(),
                    before,
                    activeAfter ?: before
                )
            )
        }
        activeKey = null
        activeBefore = null
        activeAfter = null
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
