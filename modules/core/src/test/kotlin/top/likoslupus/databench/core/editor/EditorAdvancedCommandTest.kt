package top.likoslupus.databench.core.editor

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.*

class EditorAdvancedCommandTest {

    private class MemoryClipboard(var text: String? = null) : Clipboard {

        override fun read(): String? = text

        override fun write(text: String) {
            this.text = text
        }

    }

    private fun controller(
        text: String = "",
        clipboard: MemoryClipboard = MemoryClipboard(),
        options: EditorOptions = EditorOptions(autoPair = false),
        undoManager: UndoManager = UndoManager(),
        viewKey: String = "",
    ): EditorController =
        EditorController(
            document = EditorDocument(text),
            clipboard = clipboard,
            undoManager = undoManager,
            viewKey = viewKey,
            options = options,
        )

    @Test
    fun batchEditsApplyDescendingAndPublishOneVersion() {
        val document = EditorDocument("abcdef")
        val version = document.version

        val applied = document.apply(
            listOf(
                TextEdit(TextRange(0, 1), "A"),
                TextEdit(TextRange(4, 6), "EF!"),
            )
        )

        assertEquals("AbcdEF!", document.snapshot().text)
        assertEquals(version + 1, document.version)
        assertEquals(2, applied.size)
        assertEquals(4, applied.first().range.start)
        assertEquals(0, applied.last().range.start)
    }

    @Test
    fun batchEditUndoIsOneEntryAndOneVersion() {
        val controller = controller("abc")
        val version = controller.document.version
        assertTrue(
            controller.applyBulkEdits(
                listOf(
                    TextEdit(TextRange(0, 1), "A"),
                    TextEdit(TextRange(2, 3), "C"),
                )
            )
        )
        assertEquals("AbC", controller.snapshot().text)
        assertEquals(version + 1, controller.document.version)

        assertTrue(controller.undo())
        assertEquals("abc", controller.snapshot().text)
        assertEquals(version + 2, controller.document.version)
        assertFalse(controller.canUndo)
    }

    @Test
    fun smartHomeTogglesBetweenContentAndLineStart() {
        val controller = controller("  abc")
        controller.setCaret(5)
        controller.dispatch(EditorCommand.SmartHome())
        assertEquals(2, controller.selection.caret)
        controller.dispatch(EditorCommand.SmartHome())
        assertEquals(0, controller.selection.caret)
        controller.dispatch(EditorCommand.SmartEnd())
        assertEquals(5, controller.selection.caret)
    }

    @Test
    fun deleteLineHandlesFirstMiddleLastAndOnlyLine() {
        val first = controller("a\nb\nc")
        first.setCaret(0)
        assertTrue(first.dispatch(EditorCommand.DeleteLine))
        assertEquals("b\nc", first.snapshot().text)

        val middle = controller("a\nb\nc")
        middle.setCaret(3)
        assertTrue(middle.dispatch(EditorCommand.DeleteLine))
        assertEquals("a\nc", middle.snapshot().text)

        val last = controller("a\nb\nc")
        last.setCaret(4)
        assertTrue(last.dispatch(EditorCommand.DeleteLine))
        assertEquals("a\nb", last.snapshot().text)

        val only = controller("abc")
        only.setCaret(1)
        assertTrue(only.dispatch(EditorCommand.DeleteLine))
        assertEquals("", only.snapshot().text)
    }

    @Test
    fun deleteLinePreservesCrlfAndUndoesAsOneTransaction() {
        val controller = controller("one\r\ntwo\r\nthree")
        controller.setCaret(6)
        assertTrue(controller.dispatch(EditorCommand.DeleteLine))
        assertEquals("one\r\nthree", controller.snapshot().text)
        assertTrue(controller.undo())
        assertEquals("one\r\ntwo\r\nthree", controller.snapshot().text)
    }

    @Test
    fun duplicateLineAtMiddleAndAtLastLine() {
        val middle = controller("a\nb\nc")
        middle.setCaret(3)
        assertTrue(middle.dispatch(EditorCommand.DuplicateLineOrSelection))
        assertEquals("a\nb\nb\nc", middle.snapshot().text)
        assertEquals(5, middle.selection.caret)

        val last = controller("abc")
        last.setCaret(1)
        assertTrue(last.dispatch(EditorCommand.DuplicateLineOrSelection))
        assertEquals("abc\nabc", last.snapshot().text)
        assertEquals(5, last.selection.caret)
    }

    @Test
    fun duplicateSelectionInsertsAfterSelection() {
        val controller = controller("abcdef")
        controller.setSelection(1, 3)
        assertTrue(controller.dispatch(EditorCommand.DuplicateLineOrSelection))
        assertEquals("abcbcdef", controller.snapshot().text)
        assertEquals(3, controller.selection.start)
        assertEquals(5, controller.selection.end)
    }

    @Test
    fun joinLinesAddsSeparatorOnlyWhenNeeded() {
        val words = controller("foo\n    bar")
        words.setCaret(0)
        assertTrue(words.dispatch(EditorCommand.JoinLines))
        assertEquals("foo bar", words.snapshot().text)
        assertEquals(4, words.selection.caret)

        val punctuation = controller("foo,\nbar")
        punctuation.setCaret(0)
        assertTrue(punctuation.dispatch(EditorCommand.JoinLines))
        assertEquals("foo,bar", punctuation.snapshot().text)
    }

    @Test
    fun indentAndUnindentWholeSelectedLines() {
        val controller = controller("a\nb", options = EditorOptions(tabWidth = 2))
        controller.selectAll()
        assertTrue(controller.dispatch(EditorCommand.IndentSelection))
        assertEquals("  a\n  b", controller.snapshot().text)
        assertEquals(2, controller.selection.start)
        assertEquals(7, controller.selection.end)

        assertTrue(controller.dispatch(EditorCommand.UnindentSelection))
        assertEquals("a\nb", controller.snapshot().text)
        assertEquals(0, controller.selection.start)
        assertEquals(3, controller.selection.end)
    }

    @Test
    fun tabUsesConfiguredIndentationMode() {
        val spaces = controller("", options = EditorOptions(tabWidth = 2))
        spaces.dispatch(EditorCommand.Tab)
        assertEquals("  ", spaces.snapshot().text)

        val tabs = controller("", options = EditorOptions(indentationMode = IndentationMode.TABS))
        tabs.dispatch(EditorCommand.Tab)
        assertEquals("\t", tabs.snapshot().text)
    }

    @Test
    fun smartNewlinePreservesIndentAndSplitsBrackets() {
        val plain = controller("  foo")
        plain.setCaret(5)
        plain.dispatch(EditorCommand.Newline)
        assertEquals("  foo\n  ", plain.snapshot().text)

        val brackets = controller("{}")
        brackets.setCaret(1)
        brackets.dispatch(EditorCommand.Newline)
        assertEquals("{\n    \n}", brackets.snapshot().text)
        assertEquals(6, brackets.selection.caret)

        val openOnly = controller("{")
        openOnly.setCaret(1)
        openOnly.dispatch(EditorCommand.Newline)
        assertEquals("{\n    ", openOnly.snapshot().text)
    }

    @Test
    fun autoPairAndSkipOverAreOneUndoTransaction() {
        val controller = controller(options = EditorOptions(autoPair = true))
        controller.insertText("(")
        assertEquals("()", controller.snapshot().text)
        assertEquals(1, controller.selection.caret)
        controller.insertText(")")
        assertEquals("()", controller.snapshot().text)
        assertEquals(2, controller.selection.caret)
        controller.endTyping()
        assertTrue(controller.canUndo)
        assertTrue(controller.undo())
        assertEquals("", controller.snapshot().text)
    }

    @Test
    fun autoPairDoesNotTriggerInsideStrings() {
        val controller = controller(options = EditorOptions(autoPair = true))
        controller.insertText("\"")
        assertEquals("\"\"", controller.snapshot().text)
        controller.setCaret(1)
        controller.insertText("\"")
        assertEquals("\"\"", controller.snapshot().text)
        assertEquals(2, controller.selection.caret)
    }

    @Test
    fun autoPairCanBeDisabled() {
        val controller = controller(options = EditorOptions(autoPair = false))
        controller.insertText("(")
        assertEquals("(", controller.snapshot().text)
    }

    @Test
    fun multiCaretTypingIsOneTransactionAndPreservesPrimary() {
        val controller = controller("abc")
        controller.setCaret(0)
        controller.addCaretAt(1)
        val primary = controller.selections.primaryCaretId

        controller.insertText("x")
        assertEquals("xaxbc", controller.snapshot().text)
        assertEquals(primary, controller.selections.primaryCaretId)
        assertEquals(2, controller.selections.selections.size)
        controller.endTyping()
        assertTrue(controller.undo())
        assertEquals("abc", controller.snapshot().text)
    }

    @Test
    fun overlappingSelectionsAreMergedBeforeEditing() {
        val controller = controller("abcdef")
        controller.setSelections(
            EditorSelectionSet(
                selections = listOf(
                    CaretSelection(CaretId(1), 0, 3),
                    CaretSelection(CaretId(2), 2, 5),
                ),
                primaryCaretId = CaretId(1),
            )
        )
        controller.insertText("X")
        assertEquals("Xf", controller.snapshot().text)
        assertEquals(1, controller.selections.selections.size)
    }

    @Test
    fun duplicateCaretsAtSameOffsetCollapse() {
        val controller = controller("ab")
        controller.setCaret(1)
        controller.addCaretAt(1)
        assertEquals(1, controller.selections.selections.size)
    }

    @Test
    fun addCaretAboveAndBelowStopsAtBoundaries() {
        val controller = controller("abc\ndef\nghi")
        controller.setCaret(5)
        assertTrue(controller.dispatch(EditorCommand.AddCaretBelow))
        assertEquals(2, controller.selections.selections.size)
        assertEquals(9, controller.selections.selections.last().caret)

        assertFalse(controller.dispatch(EditorCommand.AddCaretBelow))
        assertTrue(controller.dispatch(EditorCommand.AddCaretAbove))
        assertTrue(controller.dispatch(EditorCommand.ClearSecondaryCarets))
        assertEquals(1, controller.selections.selections.size)
    }

    @Test
    fun selectNextOccurrenceAddsAllNonOverlappingMatches() {
        val controller = controller("foo foo foo")
        controller.setCaret(0)
        assertTrue(controller.dispatch(EditorCommand.SelectNextOccurrence))
        assertEquals(1, controller.selections.selections.size)
        assertEquals(0, controller.selection.start)
        assertEquals(3, controller.selection.end)
        assertTrue(controller.dispatch(EditorCommand.SelectNextOccurrence))
        assertEquals(2, controller.selections.selections.size)
        assertTrue(controller.dispatch(EditorCommand.SelectNextOccurrence))
        assertEquals(3, controller.selections.selections.size)
        assertFalse(controller.dispatch(EditorCommand.SelectNextOccurrence))
        assertEquals(0, controller.selection.start)
        assertEquals(3, controller.selection.end)
    }

    @Test
    fun multiCaretClipboardCopyUsesDocumentOrder() {
        val clipboard = MemoryClipboard()
        val controller = controller("abcdef", clipboard)
        controller.setCaret(1)
        controller.addCaretAt(4)
        controller.setSelections(
            EditorSelectionSet(
                selections = listOf(
                    CaretSelection(CaretId(1), 4, 5),
                    CaretSelection(CaretId(2), 1, 2),
                ),
                primaryCaretId = CaretId(2),
            )
        )
        controller.dispatch(EditorCommand.Copy)
        assertEquals("b\ne", clipboard.text)
    }

    @Test
    fun readOnlyRejectsMutationsButAllowsNavigation() {
        val controller = controller("abc")
        controller.readOnly = true
        controller.insertText("x")
        assertEquals("abc", controller.snapshot().text)
        assertFalse(controller.dispatch(EditorCommand.Delete(DeleteMotion.BACKWARD)))
        assertTrue(controller.dispatch(EditorCommand.MoveCaret(CaretMotion.DOCUMENT_END)))
        assertEquals(3, controller.selection.caret)
    }

    @Test
    fun surrogateSafeMultiCaretDeletion() {
        val controller = controller("a😀b😀c")
        controller.setCaret(3)
        controller.addCaretAt(6)
        assertTrue(controller.dispatch(EditorCommand.Delete(DeleteMotion.BACKWARD)))
        assertEquals("abc", controller.snapshot().text)
    }

    @Test
    fun imeCompositionAffectsOnlyPrimaryCaretAndPreservesSecondary() {
        val controller = controller(options = EditorOptions(autoPair = false))
        controller.insertText("ab")
        controller.endTyping()
        controller.setCaret(0)
        controller.addCaretAt(2)
        val secondary = controller.selections.selections.first {
            it.id != controller.selections.primaryCaretId
        }

        controller.beginImeCommit()
        controller.insertText("中", InsertKind.IME)
        controller.endImeCommit()

        assertEquals("中ab", controller.snapshot().text)
        assertEquals(2, controller.selections.selections.size)
        assertEquals(
            secondary.id,
            controller.selections.selections.first { it.id != controller.selections.primaryCaretId }.id
        )
        assertTrue(controller.undo())
        assertEquals("ab", controller.snapshot().text)
    }

    @Test
    fun sharedUndoRestoresOriginViewSelectionOnly() {
        val document = EditorDocument("abc")
        val undo = UndoManager()
        val clipboard = MemoryClipboard()
        val primary = EditorController(document, clipboard, undoManager = undo, viewKey = "PRIMARY")
        val secondary = EditorController(
            document,
            clipboard,
            undoManager = undo,
            viewKey = "SECONDARY"
        )
        primary.onRestoreSelection = { origin, selections ->
            if (origin == secondary.viewKey) {
                secondary.restoreSelectionForHistory(origin, selections)
            }
        }
        secondary.onRestoreSelection = { origin, selections ->
            if (origin == primary.viewKey) {
                primary.restoreSelectionForHistory(origin, selections)
            }
        }

        primary.setCaret(1)
        primary.insertText("x")
        primary.endTyping()
        secondary.normalizeAfterExternalEdit()
        assertEquals("axbc", document.snapshot().text)

        secondary.setCaret(2)
        assertTrue(secondary.undo())
        assertEquals("abc", document.snapshot().text)
        assertEquals(1, primary.selection.caret)

        secondary.setCaret(0)
        secondary.insertText("y")
        secondary.endTyping()
        primary.setCaret(2)
        assertTrue(primary.undo())
        assertEquals("abc", document.snapshot().text)
        assertEquals(2, primary.selection.caret)
        assertEquals(0, secondary.selection.caret)
    }

    @Test
    fun cjkTextAndCrlfSurviveMultiCaretEditing() {
        val controller = controller("中文\r\n😀行")
        controller.setCaret(0)
        controller.addCaretAt(5)
        controller.insertText("好")
        assertEquals("好中文\r\n好😀行", controller.snapshot().text)
        controller.endTyping()
        assertTrue(controller.undo())
        assertEquals("中文\r\n😀行", controller.snapshot().text)
    }

}
