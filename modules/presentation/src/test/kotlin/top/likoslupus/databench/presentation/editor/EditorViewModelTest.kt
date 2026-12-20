package top.likoslupus.databench.presentation.editor

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.editor.DeleteMotion
import top.likoslupus.databench.core.editor.EditorCommand
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay

class EditorViewModelTest {

    private val packId = PackId.parse("example")!!
    private val jsonPath = WorkspacePath.parse(
        packId,
        "data/example/tags/function/test.json",
    )!!
    private val functionPath = WorkspacePath.parse(
        packId,
        "data/example/function/tick.mcfunction",
    )!!

    private fun view(
        text: String,
        path: WorkspacePath = functionPath,
        readOnly: Boolean = false,
    ): EditorViewModel {
        val session = EditorDocumentSession(
            document = EditorDocument(text),
            baselineText = text,
            readOnly = readOnly,
        )
        return session.view(EditorGroupId.PRIMARY, EmptyClipboard, path)
    }

    @Test
    fun highlightingFollowsShiftedLinesAndSurvivesHistoryChanges() {
        val editor = view("say abc\nfunction demo:target")
        val original = editor.tokensForLine(1)
        editor.insertText("🍐")
        val moved = editor.tokensForLine(1)
        assertEquals(original.map { it.range.start + 2 }, moved.map { it.range.start })
        assertEquals(
            "function",
            editor.text.substring(moved.first().range.start, moved.first().range.end)
        )
        editor.documentSession.document.replace(TextRange(10, 18), "#ignored")
        assertNotEquals(moved.first().kind, editor.tokensForLine(1).first().kind)
        editor.documentSession.reload("say abc\nfunction demo:target")
        assertEquals(original, editor.tokensForLine(1))
    }

    @Test
    fun languageIsDetectedFromPath() {
        assertEquals(LanguageId.MCFUNCTION, view("say hi").language)
        assertEquals(LanguageId.JSON, view("{}", jsonPath).language)
    }

    @Test
    fun editsProduceNewImmutableStateAndDirtyDocument() {
        val editor = view("abc")
        val before = editor.state()
        assertFalse(editor.isDirty)

        editor.apply(EditorIntent.SetCaret(3))
        editor.insertText("d")

        val after = editor.state()
        assertEquals("abcd", after.snapshot.text)
        assertTrue(after.documentVersion > before.documentVersion)
        assertEquals(4, after.selections.primary.caret)
        assertTrue(editor.isDirty)
    }

    @Test
    fun searchFindsCaseWholeWordAndNavigates() {
        val editor = view("foo Foo food foo")
        editor.openFind(replace = false)
        editor.apply(EditorIntent.UpdateSearchQuery("foo"))
        assertEquals(4, editor.search.matches.size)

        editor.apply(EditorIntent.ToggleCaseSensitive)
        assertEquals(3, editor.search.matches.size)

        editor.apply(EditorIntent.ToggleWholeWord)
        assertEquals(2, editor.search.matches.size)

        editor.apply(EditorIntent.FindNext)
        val expected = editor.search.matches[editor.search.activeIndex]
        assertEquals(expected, editor.controller.selection.normalizedRange())
    }

    @Test
    fun replaceCurrentAndReplaceAllAreSingleUndoTransactions() {
        val editor = view("foo foo foo")
        editor.openFind(replace = true)
        editor.apply(EditorIntent.UpdateSearchQuery("foo"))
        editor.apply(EditorIntent.UpdateReplacement("bar"))

        assertTrue(editor.apply(EditorIntent.ReplaceCurrent))
        assertEquals("bar foo foo", editor.snapshotText())
        editor.controller.undo()
        assertEquals("foo foo foo", editor.snapshotText())

        editor.apply(EditorIntent.UpdateSearchQuery("foo"))
        assertTrue(editor.apply(EditorIntent.ReplaceAll))
        assertEquals("bar bar bar", editor.snapshotText())
        editor.controller.undo()
        assertEquals("foo foo foo", editor.snapshotText())
        assertFalse(editor.controller.canUndo)
    }

    @Test
    fun findDecorationsAndBracketMatchingComeFromState() {
        val editor = view("{\"a\": 1}", jsonPath)
        editor.apply(EditorIntent.OpenFind)
        editor.apply(EditorIntent.UpdateSearchQuery("1"))
        editor.ensureDerived()
        editor.apply(EditorIntent.SetCaret(1))

        val decorations = editor.state().decorations
        assertTrue(decorations.any { it.kind == EditorDecorationKind.SEARCH_MATCH })
        assertTrue(decorations.any { it.kind == EditorDecorationKind.BRACKET_MATCH })
    }

    @Test
    fun foldingRegionsAreDerivedAndCollapsedPerView() {
        val editor = view("{\n  \"a\": [\n    1\n  ]\n}", jsonPath)
        editor.ensureDerived()
        val regions = editor.state().folding.regions
        assertTrue(regions.isNotEmpty())

        val outer = regions.first()
        assertTrue(editor.apply(EditorIntent.ToggleFold(outer.id)))
        assertTrue(outer.id in editor.state().folding.collapsed)
        assertTrue(editor.apply(EditorIntent.ToggleFold(outer.id)))
        assertFalse(outer.id in editor.state().folding.collapsed)

        assertTrue(editor.collapseAll())
        assertTrue(editor.state().folding.collapsed.isNotEmpty())
        assertTrue(editor.expandAll())
        assertTrue(editor.state().folding.collapsed.isEmpty())
    }

    @Test
    fun splitViewsShareDocumentAndUndoButNotSelection() {
        val session = EditorDocumentSession(EditorDocument("abc"), "abc")
        val primary = session.view(EditorGroupId.PRIMARY, EmptyClipboard, functionPath)
        val secondary = session.view(EditorGroupId.SECONDARY, EmptyClipboard, functionPath)

        primary.apply(EditorIntent.SetCaret(1))
        primary.insertText("x")
        primary.apply(EditorIntent.Command(EditorCommand.Undo))
        assertEquals("abc", secondary.text)

        secondary.apply(EditorIntent.SetCaret(3))
        primary.apply(EditorIntent.SetCaret(2))
        primary.insertText("y")
        assertEquals("abyc", secondary.text)
        assertEquals(3, secondary.controller.selection.caret)

        secondary.apply(EditorIntent.Command(EditorCommand.Undo))
        assertEquals("abc", primary.text)
        assertEquals(2, primary.controller.selection.caret)
    }

    @Test
    fun closingOneViewKeepsSharedUndoHistoryForTheOther() {
        val session = EditorDocumentSession(EditorDocument("abc"), "abc")
        val primary = session.view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            functionPath
        )
        val secondary = session.view(
            EditorGroupId.SECONDARY,
            EmptyClipboard,
            functionPath
        )
        primary.insertText("x")
        primary.controller.endTyping()

        session.closeView(EditorGroupId.SECONDARY)

        assertTrue(primary.controller.canUndo)
        assertTrue(primary.controller.undo())
        assertEquals("abc", primary.text)
    }

    @Test
    fun readOnlyStateIsEnforcedByTheViewModelAndController() {
        val editor = view("abc", readOnly = true)
        editor.apply(EditorIntent.SetCaret(3))
        editor.insertText("d")
        editor.apply(EditorIntent.Command(EditorCommand.Delete(DeleteMotion.BACKWARD)))

        assertEquals("abc", editor.text)
        assertTrue(editor.state().readOnly)
        editor.apply(EditorIntent.OpenFind)
        assertEquals("abc", editor.text)
    }

    @Test
    fun settingsApplyToOpenState() {
        val editor = view("a\nb")
        editor.setSettings(
            EditorSettings(
                tabWidth = 2,
                showLineNumbers = false,
                whitespace = WhitespaceDisplay.ALL,
            )
        )
        val state = editor.state()
        assertEquals(2, state.settings.tabWidth)
        assertFalse(state.settings.showLineNumbers)
        assertEquals(WhitespaceDisplay.ALL, state.settings.whitespace)
        assertEquals("  ", editor.controller.options.indentUnit)
    }

    @Test
    fun staleSearchResultsAreRecomputedAfterMutation() {
        val editor = view("foo foo")
        editor.openFind(replace = false)
        editor.apply(EditorIntent.UpdateSearchQuery("foo"))
        assertEquals(2, editor.search.matches.size)

        editor.apply(EditorIntent.SetCaret(0))
        editor.insertText("x")
        assertEquals("xfoo foo", editor.text)
        assertEquals(2, editor.search.matches.size)
    }

    @Test
    fun findBarCloseRemovesTransientMatches() {
        val editor = view("foo")
        editor.openFind(replace = false)
        editor.apply(EditorIntent.UpdateSearchQuery("foo"))
        assertTrue(editor.state().search.visible)
        assertTrue(editor.state().decorations.isNotEmpty())

        editor.apply(EditorIntent.CloseFind)
        val state = editor.state()
        assertFalse(state.search.visible)
        assertTrue(state.decorations.isEmpty())
    }

    private fun EditorViewModel.snapshotText(): String =
        text

    @Test
    fun visibleDecorationsIncludeMatchesStartingAboveTheViewportAndActiveOverlays() {
        val match = TextRange(12, 50)
        val markers = EditorDecorations(
            listOf(TextRange(0, 3), match, TextRange(60, 66)),
            listOf(EditorDecoration(EditorDecorationKind.ACTIVE_SEARCH_MATCH, match)),
        )
        val visible = mutableListOf<EditorDecorationKind>()
        markers.forRange(18, 60) { _, kind -> visible += kind }
        assertEquals(
            listOf(EditorDecorationKind.SEARCH_MATCH, EditorDecorationKind.ACTIVE_SEARCH_MATCH),
            visible,
        )
    }

}
