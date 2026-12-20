package top.likoslupus.databench.presentation.editor

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.Selection
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.presentation.settings.EditorSettings

class EditorAnalysisTest {

    private val path =
        requireNotNull(WorkspacePath.parseFull("pack/data/demo/tags/function/tick.json"))
    private val profile = MinecraftVersionProfile.CURRENT_26_1_2

    @Test
    fun usageHintsBelongToTheResolvedDeclarationAndKeepTheFirstLineReferenceDistinct() {
        val caller = WorkspacePath.parseFull("pack/data/demo/function/caller.mcfunction")!!
        val text = "function demo:call\r\nfunction demo:call"
        val view = EditorDocumentSession(EditorDocument(text)).view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            caller,
        )
        val analyzer = DocumentAnalyzer()
        val stamp =
            AnalysisStamp.of(text, caller, view.documentId, view.documentVersion, 1, 1, profile)
        val argument = CommandArgumentAnalysis(
            "name",
            CommandArgumentKind.FUNCTION_OR_TAG,
            CommandArgumentRole.REFERENCE,
            TextRange(9, 18),
            "demo:call",
        )
        val command = CommandLineAnalysis.Parsed(listOf(argument), 18)
        val entry = analyzer.analyze(
            ParseRequest(stamp, analyzer.classify(caller), text),
            mapOf(0 to command, 1 to command)
        ).fileEntry!!

        fun macro(pack: String, body: String) =
            WorkspacePath.parseFull("$pack/data/demo/function/call.mcfunction")!!.let {
                val source = AnalysisStamp.of(body, it, null, 1, 1, 1, profile)
                analyzer.analyze(ParseRequest(source, analyzer.classify(it), body)).fileEntry!!
            }

        val low = macro("low", "\$say $(obsolete)")
        val high = macro("high", "\$say $(name) $(name)\n\$say $(count)")
        val snapshot = IndexSnapshot.of(1, 1, listOf(entry, low, high).associateBy { it.path })
        view.setAnalysis(entry, snapshot, emptyList())
        val ambiguous = view.state().analysis
        assertEquals(SemanticKind.AMBIGUOUS, ambiguous.spans.getValue(0).single().kind)
        assertTrue(ambiguous.macroHints.isEmpty())
        view.setAnalysis(entry, snapshot, emptyList(), listOf(low.packId, high.packId))
        val state = view.state().analysis
        assertTrue(state.usageHints.isEmpty())
        assertEquals(TextRange(9, 18), state.links.getValue(0).single().range)
        assertEquals(high.path.toString(), state.links.getValue(1).single().definitionPath)
        val body = "\$say $(name) $(name)\n\$say $(count)"
        val target = EditorDocumentSession(EditorDocument(body)).view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            high.path,
        )
        target.setAnalysis(high, snapshot, emptyList(), listOf(low.packId, high.packId))
        val analysis = target.state().analysis
        val hint = analysis.usages(0, EditorSettings()).single()
        assertEquals(2, hint.count)
        assertEquals(high.declarations.single().symbolId, hint.link.symbol)
        assertEquals(EditorNavigation.USAGES, hint.link.action)
        assertTrue(analysis.links.isEmpty())
        assertTrue(analysis.usages(0, EditorSettings(showCodeVision = false)).isEmpty())
        assertTrue(analysis.usages(0, EditorSettings(showInlayHints = false)).isEmpty())
        target.setAnalysis(high, snapshot, emptyList(), listOf(high.packId, low.packId))
        assertTrue(target.state().analysis.usageHints.isEmpty())
        assertEquals("$(name), $(count)  ·  → high", state.inlay(1, EditorSettings()))
        assertEquals("→ high", state.inlay(1, EditorSettings(showMacroHints = false)))
        assertNull(state.inlay(1, EditorSettings(showInlayHints = false)))
        view.insertText("#")
        assertTrue(view.state().analysis.links.isEmpty())
        assertTrue(view.state().analysis.macroHints.isEmpty())
    }

    @Test
    fun resolutionAndProblemRangesAreReplacedTogetherAndInvalidatedBySplitEdits() {
        val text = """{"values":["demo:a","demo:b"]}"""
        val document = EditorDocumentSession(EditorDocument(text))
        val editor = document.view(EditorGroupId.PRIMARY, EmptyClipboard, path)
        val split = document.view(EditorGroupId.SECONDARY, EmptyClipboard, path)
        val analyzer = DocumentAnalyzer()
        val stamp =
            AnalysisStamp.of(text, path, editor.documentId, editor.documentVersion, 1, 1, profile)
        val entry = requireNotNull(
            analyzer.analyze(
                ParseRequest(stamp, analyzer.classify(path), text)
            ).fileEntry
        )
        val first = IndexSnapshot.of(1, 1, mapOf(path to entry))
        val issues = Inspections.inspect(first)
        editor.setAnalysis(entry, first, issues)
        assertEquals(
            listOf(SemanticKind.UNRESOLVED, SemanticKind.UNRESOLVED),
            editor.state().analysis.spans.getValue(0).map { it.kind })
        assertEquals(issues, editor.state().analysis.diagnostics.getValue(0))
        assertTrue(editor.state().analysis.inlays.isEmpty())

        val target = requireNotNull(WorkspacePath.parseFull("pack/data/demo/function/a.mcfunction"))
        val targetStamp = AnalysisStamp.of("", target, null, 0, 1, 1, profile)
        val function = requireNotNull(
            analyzer.analyze(
                ParseRequest(targetStamp, analyzer.classify(target), "")
            ).fileEntry
        )
        val second = IndexSnapshot.of(2, 1, mapOf(path to entry, target to function))
        editor.setAnalysis(entry, second, Inspections.inspect(second))
        editor.setAnalysis(entry, first, issues)
        val state = editor.state().analysis
        assertTrue(state.inlays.isEmpty())
        assertEquals("demo:a", state.links.getValue(0).single().label)
        assertEquals(
            listOf(SemanticKind.FUNCTION, SemanticKind.UNRESOLVED),
            state.spans.getValue(0).map { it.kind })
        assertEquals(
            state.diagnostics.getValue(0).single().range,
            state.spans.getValue(0).last().range
        )

        split.insertText(" ")
        editor.setAnalysis(entry, second, Inspections.inspect(second))
        assertTrue(editor.state().analysis.spans.isEmpty())
        assertTrue(editor.state().analysis.diagnostics.isEmpty())
        assertTrue(editor.state().analysis.inlays.isEmpty())
    }

    @Test
    fun reversedRectanglesTypeAndUndoAsASingleEdit() {
        val source = "ab中\r\ncd😀"
        val editor = EditorDocumentSession(EditorDocument(source)).view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            path,
        )
        editor.selectRectangle(listOf(Selection(3, 2), Selection(9, 7)), reversed = true)
        assertEquals(2, editor.controller.selection.caret)
        editor.insertText("!")
        assertEquals("ab!\r\ncd!", editor.text)
        editor.controller.undo()
        assertEquals(source, editor.text)
        assertFalse(editor.controller.canUndo)
    }

}
