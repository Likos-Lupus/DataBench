package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.runtime.*
import top.likoslupus.databench.application.usecase.*
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.editor.InsertKind
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.completion.CompletionItem
import top.likoslupus.databench.language.completion.CompletionKind
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.plugin.DataBenchPlugin
import top.likoslupus.databench.presentation.plugin.PluginExtensions
import top.likoslupus.databench.presentation.plugin.PluginInfo
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettingsStore
import top.likoslupus.databench.presentation.state.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class WorkbenchViewModelTest {

    private val packId = PackId.parse("example")!!
    private val packRoot = WorkspacePath.packRoot(packId)
    private val stamp = FileStamp.Present(1, 2, "hash")
    private val file = WorkspacePath.parse(packId, "data/example/function/a.mcfunction")!!

    @Test
    fun commandNavigationIgnoresArgumentsDynamicNamesAndStaleClicksEvenBeforeIndexing() {
        val text = listOf(
            "minecraft:execute as @a run return run tp @s 0 0 0",
            "\$function demo:work {id:'$(arg)'}",
            "say execute run give @s diamond",
            "# function demo:work",
            "other:give @s stone",
            "\$say$(suffix) private",
            "unknown",
            "execute as @a run \\",
            "    give @s stone",
            "say \\",
            "    give @s gold",
        ).joinToString("\r\n")
        val port = FakeWorkspacePort()
        port.readQueue[file] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(file, text, stamp, false)
                )
            )
        )
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = model.activeEditor!!
        val commands = (0..10).flatMap(editor::commandLinks)
        assertEquals(
            listOf("execute", "return", "tp", "function", "say", "execute", "give", "say"),
            commands.map { it.name })
        assertEquals(
            "give",
            editor.commandAt(text.indexOf("give @s stone", text.indexOf("unknown")))?.name
        )
        assertNull(editor.commandAt(text.indexOf("give @s gold")))
        assertNull(editor.commandAt(text.indexOf("demo:work")))
        val tp = commands[2]
        assertEquals("https://minecraft.wiki/w/Commands/teleport", tp.uri("en_us").toString())
        assertEquals("https://zh.minecraft.wiki/w/命令/teleport", tp.uri("zh_cn").toString())
        editor.controller.setCaret(text.indexOf("tp") + 1)
        model.performAction(ActionIds.NAVIGATION_GO_TO_DEFINITION)
        assertEquals(
            tp,
            model.pollEffects().filterIsInstance<WorkbenchEffect.OpenCommandWiki>().single().link
        )
        model.navigateEditor(commands[0])
        assertEquals(
            commands[0],
            model.pollEffects().filterIsInstance<WorkbenchEffect.OpenCommandWiki>().single().link
        )
        editor.insertText("x")
        model.navigateEditor(tp)
        assertTrue(model.pollEffects().none { it is WorkbenchEffect.OpenCommandWiki })
    }

    @Test
    fun clickingAnEditorLinkUsesItsOwnRangeEvenWhenTheCaretIsOnAnotherReference() {
        val port = FakeWorkspacePort()
        val path = WorkspacePath.parse(packId, "data/example/tags/function/entries.json")!!
        val text = "{\n\"values\":[\n\"example:a\",\n\"example:missing\"]}"
        val snapshot = inspectionIndex(mapOf(path to text, file to "one"))
        port.readQueue[path] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(path, text, stamp, false)
                )
            )
        )
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.dispatch(WorkbenchIntent.OpenFile(path))
        val editor = model.activeEditor!!
        editor.controller.setCaret(text.indexOf("missing"))
        val link = editor.state().analysis.links.getValue(2).single()
        model.navigateEditor(link.usages())
        val popup = model.pollEffects().filterIsInstance<WorkbenchEffect.ShowLocations>().single()
        assertEquals(link.range, popup.results.single().range)
        assertTrue(model.state.searchResults.results.isEmpty())
        requireNotNull(popup.findAll).invoke()
        assertEquals(link.range, model.state.searchResults.results.single().range)
        assertEquals(path, model.activeEditor?.path)
        model.navigateEditor(link)
        assertEquals(file, model.activeEditor?.path)
        assertEquals(0, model.activeEditor?.controller?.selection?.caret)
        model.dispatch(WorkbenchIntent.OpenFile(path))
        editor.insertText("x")
        model.navigateEditor(link)
        assertEquals(path, model.activeEditor?.path)
    }

    @Test
    fun declarationHintListsOnlySemanticMatchesAndNavigatesToTheSelectedPosition() {
        val path = WorkspacePath.parse(packId, "data/example/tags/function/entries.json")!!
        val tag = """{"values":["example:a","example:a"]}"""
        val body = "say example:a"
        val port = FakeWorkspacePort()
        for ((p, text) in mapOf(file to body, path to tag)) {
            port.readQueue[p] = ArrayDeque(
                listOf(
                    CompletableFuture.completedFuture(
                        FileContent(p, text, stamp, false)
                    )
                )
            )
        }
        val snapshot = inspectionIndex(mapOf(path to tag, file to body))
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = model.activeEditor!!
        val hint = editor.state().analysis.usageHints.getValue(0).single()
        assertEquals(2, hint.count)
        editor.controller.setCaret(5)
        model.performAction(ActionIds.NAVIGATION_GO_TO_DEFINITION)
        assertEquals(5, editor.controller.selection.caret)
        model.navigateEditor(hint.link)
        val popup = model.pollEffects().filterIsInstance<WorkbenchEffect.ShowLocations>().single()
        assertEquals(2, popup.results.size)
        assertEquals(listOf("entries.json:1:13", "entries.json:1:25"), popup.results.map {
            it.title
        })
        model.executeSearchResult(popup.results.last())
        assertEquals(path, model.activeEditor?.path)
        assertEquals(tag.lastIndexOf("example:a"), model.activeEditor!!.controller.selection.start)
        model.performAction(ActionIds.NAVIGATION_GO_TO_DEFINITION)
        assertEquals(file, model.activeEditor?.path)
        model.performAction(ActionIds.NAVIGATION_GO_TO_DEFINITION)
        assertEquals(
            "say",
            model.pollEffects()
                    .filterIsInstance<WorkbenchEffect.OpenCommandWiki>()
                    .single().link.name,
        )
        model.performAction(ActionIds.NAVIGATION_SHOW_USAGES)
        val reopened =
            model.pollEffects().filterIsInstance<WorkbenchEffect.ShowLocations>().single()
        assertEquals(popup.results.map { it.range }, reopened.results.map { it.range })
        assertEquals(tag, reopened.results.first().subtitle)
    }

    @Test
    fun ambiguousDefinitionShowsPackChoicesWithoutOverwritingFindResults() {
        val path = WorkspacePath.parse(packId, "data/example/tags/function/events.json")!!
        val second = WorkspacePath.parseFull("other/data/example/function/a.mcfunction")!!
        val tag = """{"values":["example:a"]}"""
        val port = FakeWorkspacePort()
        port.readQueue[path] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(path, tag, stamp, false)
                )
            )
        )
        val snapshot = inspectionIndex(mapOf(path to tag, file to "one", second to "two"))
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.dispatch(WorkbenchIntent.OpenFile(path))
        model.navigateEditor(model.activeEditor!!.state().analysis.links.getValue(0).single())
        val popup = model.pollEffects().filterIsInstance<WorkbenchEffect.ShowLocations>().single()
        assertEquals(setOf(file, second), popup.results.map { it.path }.toSet())
        assertEquals(path, model.activeEditor?.path)
        assertNull(popup.findAll)
        assertTrue(model.state.searchResults.results.isEmpty())
    }

    @Test
    fun breadcrumbsStayAvailableOutsideStructureAndRejectStaleClickTargets() {
        val port = FakeWorkspacePort()
        val text = "# section\r\n\$execute as @a run say $(person)"
        port.readQueue[file] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(file, text, stamp, false)
                )
            )
        )
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        val work = ArrayDeque<Runnable>()
        model.intelligence.services = LanguageServices(
            { work.addLast(it) },
            ProjectIndex(1)::snapshot,
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.dispatch(WorkbenchIntent.HideToolWindow(ToolWindowId.STRUCTURE))
        val editor = model.activeEditor!!
        editor.controller.setCaret(text.indexOf("person"))
        model.updateStructure()
        while (work.isNotEmpty()) work.removeFirst().run()
        val chain = model.editorBreadcrumbs()
        assertEquals(listOf("# section", "execute", "say", "$(person)"), chain.map { it.label })
        model.openEditorBreadcrumb(chain[1])
        val selection = editor.controller.selection
        assertEquals("execute", text.substring(selection.start, selection.end))
        assertEquals(listOf("# section", "execute"), model.editorBreadcrumbs().map { it.label })
        assertTrue(work.isEmpty())
        editor.insertText("return")
        assertTrue(model.editorBreadcrumbs().isEmpty())
        val after = editor.controller.selection
        model.openEditorBreadcrumb(chain.last())
        assertEquals(after, editor.controller.selection)
        model.updateStructure()
        editor.insertText(" run")
        while (work.isNotEmpty()) work.removeFirst().run()
        assertTrue(model.editorBreadcrumbs().isEmpty())
        model.dispatch(WorkbenchIntent.SetNavigationBar(NavigationBarPosition.HIDDEN))
        model.updateStructure()
        assertTrue(work.isEmpty())
    }

    @Test
    fun expandingLoadsNewChildrenAndRestoresAlreadyLoadedBranches() {
        val port = object : WorkspacePort by FakeWorkspacePort() {
            override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> {
                val child = WorkspacePath(packId, file.relative.take(path.relative.size + 1))
                val kind = if (child == file) EntryKind.FILE else EntryKind.DIRECTORY
                val entry = FileEntry(child, child.fileName!!, kind)
                return CompletableFuture.completedFuture(listOf(entry))
            }
        }
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.ExpandAll)
        assertEquals(file, model.state.project.rows.last().path)
        model.dispatch(WorkbenchIntent.SelectPath(file))
        model.dispatch(WorkbenchIntent.CollapseAll)
        assertEquals(packRoot, model.state.project.rows.last().path)
        assertEquals(packRoot, model.state.project.selectedPath)
        model.dispatch(WorkbenchIntent.ExpandAll)
        assertEquals(file, model.state.project.rows.last().path)
    }

    @Test
    fun collapseCancelsQueuedExpansionAndIgnoresLateDirectoryResponses() {
        val requests = mutableListOf<CompletableFuture<List<FileEntry>>>()
        val port = object : WorkspacePort by FakeWorkspacePort() {
            override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> =
                CompletableFuture<List<FileEntry>>().also { requests += it }
        }
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.ExpandAll)
        assertEquals(1, requests.size)
        requests.single().complete((0..10).map {
            FileEntry(packRoot.child("p$it"), "p$it", EntryKind.DIRECTORY)
        })
        assertEquals(3, requests.size)
        model.dispatch(WorkbenchIntent.CollapseAll)
        requests.drop(1).forEach { it.complete(emptyList()) }
        assertEquals(3, requests.size)
        assertEquals(packRoot, model.state.project.rows.last().path)
        assertFalse(model.state.project.rows.last().expanded)
    }

    @Test
    fun refreshPublishesReadyWorkspace() {
        val viewModel = viewModel(FakeWorkspacePort())
        var observed: WorkbenchUiState? = null
        viewModel.addObserver { observed = it }

        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)

        assertInstanceOf(
            WorkspaceUiState.Ready::class.java,
            viewModel.state.workspace
        )
        assertNotNull(observed)
        assertSame(viewModel.state, observed)
        assertEquals(
            1,
            viewModel.state.project.rows.count { it.path == packRoot }
        )
        assertTrue(viewModel.state.actions.canCreateFile)
    }

    @Test
    fun openEditAndSaveAllClearsDirtyState() {
        val port = FakeWorkspacePort()
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = viewModel.activeEditor
        assertNotNull(editor)

        editor!!.controller.insertText("changed")
        viewModel.syncEditorState()
        assertTrue(viewModel.state.tabs.single().dirty)

        viewModel.dispatch(WorkbenchIntent.SaveAll)

        assertEquals(1, port.writes.size)
        assertFalse(viewModel.state.tabs.single().dirty)
    }

    @Test
    fun conflictLeavesDocumentDirty() {
        val port = FakeWorkspacePort()
        port.writeResults[file] = WriteResult.Conflict(
            FileStamp.Present(
                8,
                8,
                "external"
            )
        )
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        viewModel.activeEditor!!.controller.insertText("changed")
        viewModel.syncEditorState()

        viewModel.dispatch(WorkbenchIntent.SaveAll)

        assertTrue(viewModel.state.tabs.single().dirty)
        val effects = viewModel.pollEffects()
        assertTrue(effects.any {
            it is WorkbenchEffect.ShowMessage
                    && it.message.text.key == "error.databench.conflict"
        })
    }

    @Test
    fun closeDirtyDocumentAsksOnceThenDiscards() {
        val viewModel = viewModel(FakeWorkspacePort())
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        viewModel.pollEffects()
        val id = viewModel.state.tabs.single().documentId
        viewModel.activeEditor!!.controller.insertText("changed")
        viewModel.syncEditorState()

        viewModel.dispatch(WorkbenchIntent.CloseDocument(id))

        val first = viewModel.pollEffects()
        assertEquals(1, first.size)
        val request = assertInstanceOf(
            WorkbenchEffect.RequestConfirmation::class.java,
            first.single(),
        ).request
        assertEquals(ConfirmationKind.CLOSE_DOCUMENT, request.kind)
        assertTrue(viewModel.pollEffects().isEmpty())
        assertEquals(1, viewModel.state.tabs.size)

        viewModel.dispatch(WorkbenchIntent.ConfirmCloseDocument(id))
        assertTrue(viewModel.state.tabs.isEmpty())
    }

    @Test
    fun saveBeforeClosingAnInactiveTabLeavesOtherDirtyBuffersOpen() {
        val port = FakeWorkspacePort()
        val saved = CompletableFuture<WriteResult>()
        port.pendingWrites[file] = saved
        val model = viewModel(port)
        val other = WorkspacePath.parse(packId, "data/example/function/other.mcfunction")!!
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val target = model.activeEditor!!
        target.controller.insertText("first")
        model.dispatch(WorkbenchIntent.OpenFile(other))
        val remaining = model.activeEditor!!
        remaining.controller.insertText("second")
        model.syncEditorState()
        model.dispatch(WorkbenchIntent.CloseDocument(target.documentId))
        val request = model.pollEffects()
                .filterIsInstance<WorkbenchEffect.RequestConfirmation>()
                .single().request
        var closes = 0

        model.saveBeforeClose(request) { closes++ }
        assertEquals(0, closes)
        assertEquals(2, model.state.tabs.size)
        saved.complete(WriteResult.Success(stamp))

        assertEquals(1, closes)
        assertEquals(listOf(file), port.writes)
        assertEquals(other, model.state.tabs.single().path)
        assertTrue(model.state.tabs.single().dirty)
        assertSame(remaining, model.activeEditor)
        assertEquals("secondone", remaining.text)
    }

    @Test
    fun conflictDuringSaveBeforeClosePreservesTheTabBufferAndUndoHistory() {
        val port = FakeWorkspacePort()
        val saved = CompletableFuture<WriteResult>()
        port.pendingWrites[file] = saved
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = model.activeEditor!!
        editor.controller.insertText("draft")
        model.syncEditorState()
        model.dispatch(WorkbenchIntent.CloseDocument(editor.documentId))
        val request = model.pollEffects()
                .filterIsInstance<WorkbenchEffect.RequestConfirmation>()
                .single().request
        var closed = false

        model.saveBeforeClose(request) { closed = true }
        saved.complete(WriteResult.Conflict(FileStamp.Present(8, 8, "external")))

        assertFalse(closed)
        assertFalse(model.state.busy)
        assertTrue(model.state.tabs.single().dirty)
        assertSame(editor, model.activeEditor)
        assertEquals("draftone", editor.text)
        assertTrue(
            model.pollEffects().filterIsInstance<WorkbenchEffect.ShowMessage>()
                    .any { it.message.text.key == "error.databench.conflict" })
        model.performAction(ActionIds.EDITOR_UNDO)
        assertEquals("one", editor.text)
    }

    @Test
    fun revertDirtyDocumentAsksThenReloads() {
        val port = FakeWorkspacePort()
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        viewModel.pollEffects()
        val id = viewModel.state.tabs.single().documentId
        viewModel.activeEditor!!.controller.insertText("changed")
        viewModel.syncEditorState()

        viewModel.dispatch(WorkbenchIntent.RevertDocument(id))
        val request = assertInstanceOf(
            WorkbenchEffect.RequestConfirmation::class.java,
            viewModel.pollEffects().single(),
        ).request
        assertEquals(ConfirmationKind.REVERT_DOCUMENT, request.kind)

        viewModel.dispatch(WorkbenchIntent.ConfirmRevertDocument(id))

        assertEquals("one", viewModel.activeEditor!!.text)
        assertFalse(viewModel.state.tabs.single().dirty)
    }

    @Test
    fun invalidatedWorkspaceDropsLateOpenResult() {
        val port = FakeWorkspacePort()
        val pending = CompletableFuture<FileContent>()
        port.readQueue[file] = ArrayDeque(listOf(pending))
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))

        viewModel.invalidate()
        pending.complete(FileContent(file, "late", stamp, false))

        assertTrue(viewModel.state.tabs.isEmpty())
        assertInstanceOf(
            WorkspaceUiState.Invalidated::class.java,
            viewModel.state.workspace
        )
    }

    @Test
    fun revertDoesNotOverwriteEditsMadeWhileReading() {
        val port = FakeWorkspacePort()
        val pending = CompletableFuture<FileContent>()
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val id = viewModel.state.tabs.single().documentId
        val editor = viewModel.activeEditor!!
        editor.controller.insertText("first")
        viewModel.syncEditorState()
        port.readQueue[file] = ArrayDeque(listOf(pending))

        viewModel.dispatch(WorkbenchIntent.RevertDocument(id))
        viewModel.pollEffects()
        viewModel.dispatch(WorkbenchIntent.ConfirmRevertDocument(id))
        editor.controller.insertText(" second")
        viewModel.syncEditorState()
        pending.complete(
            FileContent(
                file,
                "one",
                stamp,
                false
            )
        )

        assertEquals("first secondone", editor.text)
        assertTrue(viewModel.state.tabs.single().dirty)
    }

    @Test
    fun readOnlyDocumentRejectsEditsBelowTheWidget() {
        val port = FakeWorkspacePort().apply { zip = true }
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = viewModel.activeEditor!!

        editor.controller.insertText("changed")
        viewModel.syncEditorState()

        assertEquals("one", editor.text)
        assertFalse(viewModel.state.tabs.single().dirty)
        assertTrue(editor.controller.readOnly)
    }

    @Test
    fun readOnlyDocumentIsSkippedBySaveAllWithMessage() {
        val port = FakeWorkspacePort()
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = viewModel.activeEditor!!
        editor.controller.insertText("changed")
        viewModel.syncEditorState()

        val document = viewModel.documents.values.single()
        document.readOnly = true
        document.session.readOnly = true
        editor.controller.readOnly = true

        viewModel.dispatch(WorkbenchIntent.SaveAll)

        assertTrue(port.writes.isEmpty())
        assertTrue(viewModel.state.tabs.single().dirty)
        assertTrue(viewModel.pollEffects().any {
            it is WorkbenchEffect.ShowMessage && it.message.text.key == "message.databench.save.read_only"
        })
    }

    @Test
    fun uiScaleDefaultsToGuiScaleAndCanBeChanged() {
        val viewModel = viewModel(FakeWorkspacePort())
        assertEquals(1f, viewModel.state.uiScale)

        viewModel.dispatch(WorkbenchIntent.SetUiScale(1.25f))

        assertEquals(1.25f, viewModel.state.uiScale)
        assertEquals(1.25f, viewModel.settings.uiScale)
        viewModel.dispatch(WorkbenchIntent.SetUiScale(Float.NaN))
        assertEquals(1.25f, viewModel.state.uiScale)
        viewModel.performAction(ActionIds.ZOOM_RESET)
        assertEquals(1f, viewModel.settings.uiScale)
        viewModel.performAction(ActionIds.ZOOM_OUT)
        assertEquals(0.9f, viewModel.state.uiScale)
        viewModel.performAction(ActionIds.ZOOM_IN)
        assertEquals(1f, viewModel.state.uiScale)
    }

    @Test
    fun findActionOpensTheInlineFindState() {
        val viewModel = viewModel(FakeWorkspacePort())
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.EDITOR_FIND))

        assertTrue(viewModel.activeEditor!!.search.visible)
        assertFalse(viewModel.activeEditor!!.search.replaceVisible)
    }

    @Test
    fun editorActionMutatesThroughTheViewModelAndUndoesAsOneTransaction() {
        val viewModel = viewModel(FakeWorkspacePort())
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = viewModel.activeEditor!!
        editor.controller.setCaret(0)

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.EDITOR_DUPLICATE))
        assertTrue(editor.text.startsWith("one"))

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.EDITOR_UNDO))
        assertEquals("one", editor.text)
    }

    @Test
    fun readOnlyDocumentDisablesMutatingEditorActions() {
        val viewModel = viewModel(FakeWorkspacePort().apply { zip = true })
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))

        val state = viewModel.state.actionStates[ActionIds.EDITOR_DELETE_LINE]

        assertNotNull(state)
        assertFalse(state!!.enabled)
    }

    @Test
    fun saveAllActionUsesTheRegisteredActionPath() {
        val port = FakeWorkspacePort()
        val viewModel = viewModel(port)
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        viewModel.activeEditor!!.controller.insertText("changed")
        viewModel.syncEditorState()

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.FILE_SAVE_ALL))

        assertEquals(1, port.writes.size)
        assertFalse(viewModel.state.tabs.single().dirty)
    }

    @Test
    fun toolWindowActionTogglesVisibility() {
        val viewModel = viewModel(FakeWorkspacePort())
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)

        assertEquals(
            ToolWindowId.PROBLEMS,
            viewModel.state.layout.zone(ToolWindowZone.BOTTOM_LEFT).open
        )

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.TOOLWINDOW_PROBLEMS))
        assertNull(viewModel.state.layout.zone(ToolWindowZone.BOTTOM_LEFT).open)

        viewModel.dispatch(WorkbenchIntent.PerformAction(ActionIds.TOOLWINDOW_PROBLEMS))
        assertEquals(
            ToolWindowId.PROBLEMS,
            viewModel.state.layout.zone(ToolWindowZone.BOTTOM_LEFT).open
        )
    }

    @Test
    fun layoutChangesArePersisted() {
        val store = RecordingSettingsStore()
        val viewModel = viewModel(FakeWorkspacePort(), store)

        viewModel.dispatch(WorkbenchIntent.ShowToolWindow(ToolWindowId.RUN))

        assertEquals(
            ToolWindowId.RUN,
            store.saved.last().layout.zone(ToolWindowZone.BOTTOM_LEFT).open
        )
    }

    @Test
    fun splitEditorSharesDocumentButNotCaret() {
        val viewModel = viewModel(FakeWorkspacePort())
        viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
        viewModel.dispatch(WorkbenchIntent.OpenFile(file))
        val primary = viewModel.activeEditor!!
        primary.controller.setCaret(0)

        viewModel.dispatch(WorkbenchIntent.SplitRight(viewModel.state.tabs.single().documentId))

        val secondary = viewModel.activeEditor!!
        assertNotSame(primary, secondary)
        primary.controller.setCaret(1)
        secondary.controller.setCaret(3)
        assertEquals(1, primary.controller.selection.caret)
        assertEquals(3, secondary.controller.selection.caret)

        primary.controller.insertText("x")
        assertTrue(secondary.text.contains("x"))
        assertTrue(viewModel.state.editorSplitEnabled)
        assertEquals(2, viewModel.state.editorGroups.count { it.tabs.isNotEmpty() })
    }

    @Test
    fun restoresConfirmedDraftAsOneUndoableEditWithoutWritingTheFile() {
        val port = FakeWorkspacePort()
        val store = MemoryRecovery()
        val draft = RecoveryDraft(FileStamp.Present(9, 5, "old"), "say 你好\r\nsay ok\n")
        store.drafts[file] = draft
        val model = viewModel(port, recovery = store)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val review = model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single()
        assertTrue(review.danger)
        assertEquals("one", model.activeEditor!!.text)
        requireNotNull(review.apply).invoke()
        assertEquals(draft.text, model.activeEditor!!.text)
        assertTrue(model.state.tabs.single().dirty)
        assertTrue(port.writes.isEmpty())
        assertTrue(model.activeEditor!!.controller.undo())
        model.syncEditorState()
        assertEquals("one", model.activeEditor!!.text)
        assertTrue(store.drafts.isEmpty())
    }

    @Test
    fun staleReviewCannotReplaceLaterEditsAndClosingTheWorldCapturesTheLastKeystroke() {
        val store = MemoryRecovery()
        store.drafts[file] = RecoveryDraft(stamp, "draft")
        val model = viewModel(FakeWorkspacePort(), recovery = store)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val review = model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single()
        assertFalse(review.danger)
        model.activeEditor!!.controller.insertText("new ")
        requireNotNull(review.apply).invoke()
        assertEquals("new one", model.activeEditor!!.text)
        model.invalidate()
        assertEquals("new one", store.drafts[file]?.text)
        assertTrue(store.closed)
    }

    @Test
    fun keepsFailedSavesAndClearsDraftAfterSaveRevertOrConfirmedDiscard() {
        val port = FakeWorkspacePort()
        val store = MemoryRecovery()
        val model = viewModel(port, recovery = store)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val editor = model.activeEditor!!
        fun edit() {
            editor.controller.insertText("x")
            model.syncEditorState()
            assertEquals(editor.text, store.drafts[file]?.text)
        }
        edit()
        port.writeResults[file] = WriteResult.Conflict(stamp)
        model.dispatch(WorkbenchIntent.SaveAll)
        assertEquals(editor.text, store.drafts[file]?.text)
        port.writeResults.clear()
        model.dispatch(WorkbenchIntent.SaveAll)
        assertTrue(store.drafts.isEmpty())
        edit()
        model.dispatch(WorkbenchIntent.ConfirmRevertDocument(editor.documentId))
        assertTrue(store.drafts.isEmpty())
        edit()
        model.dispatch(WorkbenchIntent.CloseDocument(editor.documentId))
        assertFalse(store.drafts.isEmpty())
        model.dispatch(WorkbenchIntent.ConfirmCloseDocument(editor.documentId))
        assertTrue(store.drafts.isEmpty())
    }

    private class MemoryRecovery : DocumentRecovery {

        val drafts = mutableMapOf<WorkspacePath, RecoveryDraft>()
        var closed = false

        override fun read(path: WorkspacePath): CompletionStage<RecoveryDraft?> =
            CompletableFuture.completedFuture(drafts[path])

        override fun update(path: WorkspacePath, draft: RecoveryDraft?): CompletionStage<Unit> {
            check(!closed)
            if (draft == null) drafts.remove(path) else drafts[path] = draft
            return CompletableFuture.completedFuture(Unit)
        }

        override fun close() {
            closed = true
        }

    }

    @Test
    fun navigatingBackAndForwardPreservesTheSplitSelectionAndReopensClosedResults() {
        val model = viewModel(FakeWorkspacePort())
        val other = WorkspacePath.parse(packId, "data/example/function/b.mcfunction")!!
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.performAction(ActionIds.EDITOR_SPLIT_RIGHT)
        val source = model.activeEditor!!
        source.setSelection(3, 1)
        val selection = source.controller.selections
        model.executeSearchResult(
            SearchResult(SearchResultKind.SYMBOLS, "b", path = other, range = TextRange(0, 2))
        )
        val target = model.activeEditor!!
        assertEquals(other, target.path)
        assertEquals(TextRange(0, 2), target.controller.selection.normalizedRange())

        model.performAction(ActionIds.NAVIGATION_BACK)
        assertSame(source, model.activeEditor)
        assertEquals(selection, source.controller.selections)
        model.dispatch(WorkbenchIntent.CloseDocument(target.documentId))
        model.dispatch(WorkbenchIntent.ActivateGroup(EditorGroupId.PRIMARY))
        model.pollEffects()
        model.performAction(ActionIds.NAVIGATION_FORWARD)
        val restored = model.activeEditor!!
        assertEquals(other, restored.path)
        assertEquals(EditorGroupId.SECONDARY, restored.group)
        assertEquals(TextRange(0, 2), restored.controller.selection.normalizedRange())
        assertTrue(model.pollEffects().contains(WorkbenchEffect.FocusDocument(restored.documentId)))
        model.performAction(ActionIds.NAVIGATION_BACK)
        assertEquals(EditorGroupId.PRIMARY, model.state.activeGroup)
        model.executeSearchResult(
            SearchResult(SearchResultKind.SYMBOLS, "a", path = file, range = TextRange.caret(2))
        )
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_FORWARD).enabled)
        model.performAction(ActionIds.NAVIGATION_BACK)
        assertEquals(0, model.activeEditor!!.controller.selection.caret)
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_BACK).enabled)
    }

    @Test
    fun supersededAndStaleSearchTargetsDoNotMoveTheCaretOrCreateHistory() {
        val port = FakeWorkspacePort()
        val model = viewModel(port)
        val other = WorkspacePath.parse(packId, "data/example/function/b.mcfunction")!!
        val first = CompletableFuture<FileContent>()
        port.readQueue[other] = ArrayDeque(listOf(first))
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val result = SearchResult(
            SearchResultKind.SYMBOLS,
            "b",
            path = other,
            range = TextRange(1, 3),
            contentHash = AnalysisStamp.contentHash("one"),
        )
        model.executeSearchResult(result)
        model.dispatch(WorkbenchIntent.OpenFile(other))
        first.complete(FileContent(other, "one", stamp, false))
        assertEquals(0, model.activeEditor!!.controller.selection.caret)
        model.activeEditor!!.insertText("x")
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.executeSearchResult(result)
        assertEquals(file, model.activeEditor!!.path)
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_BACK).enabled)
        assertTrue(
            model.pollEffects().filterIsInstance<WorkbenchEffect.ShowMessage>()
                    .any { it.message.text.key == "message.databench.stale" })
    }

    @Test
    fun backRejectsAChangedClosedFileWithoutLosingTheCurrentViewOrEarlierHistory() {
        val port = FakeWorkspacePort()
        val model = viewModel(port)
        val other = WorkspacePath.parse(packId, "data/example/function/b.mcfunction")!!
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.executeSearchResult(
            SearchResult(SearchResultKind.SYMBOLS, "b", path = other, range = TextRange.caret(1))
        )
        val closed = model.activeEditor!!.documentId
        model.executeSearchResult(
            SearchResult(SearchResultKind.SYMBOLS, "a", path = file, range = TextRange.caret(2))
        )
        model.dispatch(WorkbenchIntent.CloseDocument(closed))
        val current = model.activeEditor!!
        val read = CompletableFuture<FileContent>()
        port.readQueue[other] = ArrayDeque(listOf(read))
        model.performAction(ActionIds.NAVIGATION_BACK)
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_BACK).enabled)
        read.complete(FileContent(other, "changed", stamp, false))
        assertSame(current, model.activeEditor)
        assertEquals(2, current.controller.selection.caret)
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_FORWARD).enabled)
        model.performAction(ActionIds.NAVIGATION_BACK)
        assertEquals(0, current.controller.selection.caret)
        model.invalidate()
        assertFalse(model.state.actionStates.getValue(ActionIds.NAVIGATION_FORWARD).enabled)
    }

    @Test
    fun slowerReadsDoNotStealTheActiveTabOrOpenDuplicates() {
        val port = FakeWorkspacePort()
        val model = viewModel(port)
        val first = CompletableFuture<FileContent>()
        port.readQueue[file] = ArrayDeque(listOf(first))
        val other = WorkspacePath.parse(packId, "data/example/function/b.mcfunction")!!
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.dispatch(WorkbenchIntent.OpenFile(other))
        first.complete(FileContent(file, "late", stamp, false))

        assertEquals(other, model.activeEditor?.path)
        assertEquals(2, model.state.tabs.size)
        assertFalse(model.state.busy)
        model.performAction(ActionIds.PREVIOUS_TAB)
        assertEquals("late", model.activeEditor?.text)
    }

    @Test
    fun closingOneViewRetainsTheOtherViewsUnsavedBufferAndUndoHistory() {
        val model = viewModel(FakeWorkspacePort())
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.performAction(ActionIds.EDITOR_SPLIT_RIGHT)
        model.activeEditor!!.controller.insertText("x")
        model.syncEditorState()
        model.performAction(ActionIds.TAB_CLOSE)

        assertTrue(model.state.tabs.single().dirty)
        assertFalse(model.state.editorSplitEnabled)
        assertEquals("xone", model.activeEditor?.text)
        assertTrue(model.pollEffects().none { it is WorkbenchEffect.RequestConfirmation })
        model.performAction(ActionIds.EDITOR_UNDO)
        assertEquals("one", model.activeEditor?.text)
    }

    @Test
    fun actionTargetsFollowFocusAndRuntimeReviewsRejectLaterChanges() {
        val server = TestRuntime()
        val model = viewModel(FakeWorkspacePort())
        model.runtime.connect(server)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.dispatch(WorkbenchIntent.SelectPath(packRoot))
        assertFalse(model.state.actionStates.getValue(ActionIds.DATAPACK_RUN_FUNCTION).enabled)
        model.focusEditor(EditorGroupId.PRIMARY)
        model.performAction(ActionIds.FILE_RENAME)
        assertEquals(
            file,
            model.pollEffects().filterIsInstance<WorkbenchEffect.OpenPathInput>().single().path
        )
        model.performAction(ActionIds.DATAPACK_RUN_FUNCTION)
        val review = model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single()
        assertEquals(listOf(file.toString()), review.lines)
        model.activeEditor!!.controller.insertText("more")
        review.apply!!.invoke()
        assertEquals(0, server.runs)
        model.performAction(ActionIds.EDITOR_UNDO)
        model.performAction(ActionIds.DATAPACK_RUN_FUNCTION)
        model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single().apply!!.invoke()
        assertEquals(1, server.runs)
    }

    @Test
    fun editingAnotherTabWhileSavingRequiresANewReviewBeforeRunning() {
        val port = FakeWorkspacePort()
        val saved = CompletableFuture<WriteResult>()
        port.pendingWrites[file] = saved
        val server = TestRuntime()
        val model = viewModel(port)
        model.runtime.connect(server)
        val target = WorkspacePath.parse(packId, "data/example/function/other.mcfunction")!!
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.activeEditor!!.controller.insertText("first")
        model.dispatch(WorkbenchIntent.OpenFile(target))
        model.syncEditorState()
        fun confirmRun() {
            model.performAction(ActionIds.DATAPACK_RUN_FUNCTION)
            model.pollEffects().filterIsInstance<WorkbenchEffect.Choose>().single().items.first()
                    .invoke()
            model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single().apply!!.invoke()
        }

        confirmRun()
        assertTrue(model.state.busy)
        assertEquals(0, server.runs)
        model.activeEditor!!.controller.insertText("late")
        saved.complete(WriteResult.Success(stamp))

        assertFalse(model.state.busy)
        assertEquals(0, server.runs)
        assertEquals(listOf(file), port.writes)
        assertEquals(target, model.state.tabs.single { it.dirty }.path)
        assertEquals("lateone", model.activeEditor!!.text)
        assertTrue(
            model.pollEffects().filterIsInstance<WorkbenchEffect.ShowMessage>()
                    .any { it.message.text.key == "message.databench.stale" })

        confirmRun()
        assertEquals(listOf(file, target), port.writes)
        assertTrue(model.state.tabs.none { it.dirty })
        assertEquals(1, server.runs)
    }

    @Test
    fun conflictingSavePreventsReload() {
        val port = FakeWorkspacePort()
        port.writeResults[file] = WriteResult.Conflict(stamp)
        val model = viewModel(port)
        val server = TestRuntime()
        model.runtime.connect(server)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.activeEditor!!.controller.insertText("new")
        model.performAction(ActionIds.DATAPACK_RELOAD)
        model.pollEffects().filterIsInstance<WorkbenchEffect.Choose>().single().items.first()
                .invoke()
        val review = model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single()
        assertTrue(file.toString() in review.lines)
        review.apply!!.invoke()
        assertEquals(0, server.reloads)
        assertTrue(model.state.tabs.single().dirty)
    }

    @Test
    fun validationAndReloadKeepSeparateResultsAndReportLocationPrecision() {
        val model = viewModel(FakeWorkspacePort())
        val server = TestRuntime()
        model.runtime.connect(server)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val field = Diagnostic(
            file,
            TextRange(0, 2),
            DiagnosticSeverity.ERROR,
            "runtime.codec",
            "Invalid value",
            "Codec",
            details = mapOf("location" to "field"),
        )
        val fileOnly = field.copy(
            range = null,
            severity = DiagnosticSeverity.WARNING,
            message = "Missing key",
            details = mapOf("location" to "file only"),
        )
        server.validation =
            ValidationResult(false, listOf("Raw codec message"), listOf(field, fileOnly), 4, 2)
        model.performAction(ActionIds.DATAPACK_VALIDATE)
        val validation = checkNotNull(model.state.run.lastValidation)
        assertFalse(validation.success)
        assertEquals(listOf("example"), validation.label.args)
        assertEquals(listOf("4", "2", "1", "1"), validation.detail?.args)
        val exact = model.state.problems.items.single { it.range != null }
        assertEquals(field.range, exact.range)
        val approximate = model.state.problems.items.single { it.range == null }
        assertEquals("message.databench.runtime_location_file", approximate.message.key)
        assertEquals(listOf(fileOnly.message), approximate.message.args)

        fun reload() {
            model.performAction(ActionIds.DATAPACK_RELOAD)
            model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single().apply!!.invoke()
        }

        val inferred = field.copy(
            code = "runtime.reload",
            source = "Reload",
            details = mapOf("location" to "inferred from resource ID"),
        )
        server.reloadResult = ReloadResult(false, listOf("Raw reload error"), listOf(inferred))
        reload()
        val failure = checkNotNull(model.state.run.lastReload)
        assertFalse(failure.success)
        assertEquals("Raw reload error", failure.detail?.key)
        val problem = model.state.problems.items.single()
        assertEquals("message.databench.runtime_location_inferred", problem.message.key)
        assertEquals(file, problem.path)
        assertNull(problem.range)

        model.performAction(ActionIds.DATAPACK_RUN_FUNCTION)
        model.pollEffects().filterIsInstance<WorkbenchEffect.Review>().single().apply!!.invoke()
        assertEquals(1, server.runs)
        assertEquals(validation, model.state.run.lastValidation)
        assertEquals(failure, model.state.run.lastReload)
        val output = model.state.notifications.entries.filter { it.category == "Runtime" }.map {
            it.detail
        }
        assertTrue("Raw codec message" in output)
        assertTrue("Raw reload error" in output)

        server.packs = listOf(RuntimePack("file/example", "example", true, 2, true))
        server.reloadResult = ReloadResult(true, listOf("Reloaded"))
        reload()
        assertTrue(model.state.run.lastReload?.success == true)
        assertEquals(server.packs, model.state.run.packs)
        assertEquals(validation, model.state.run.lastValidation)
    }

    @Test
    fun validatingSavedFilesOmitsStaleRangesFromDirtyEditors() {
        val model = viewModel(FakeWorkspacePort())
        val server = TestRuntime()
        model.runtime.connect(server)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.activeEditor!!.controller.insertText("draft")
        val exact = Diagnostic(
            file,
            TextRange(0, 2),
            DiagnosticSeverity.ERROR,
            "runtime.codec",
            "Invalid value",
            "Codec",
            details = mapOf("location" to "field"),
        )
        server.validation = ValidationResult(false, listOf("Raw"), listOf(exact), 1, 1)
        model.performAction(ActionIds.DATAPACK_VALIDATE)
        val choices = model.pollEffects().filterIsInstance<WorkbenchEffect.Choose>().single()
        choices.items.single { it.label.key == "action.databench.validate_saved" }.invoke()
        val problem = model.state.problems.items.single()
        assertEquals("message.databench.runtime_location_unsaved", problem.message.key)
        assertNull(problem.range)
        assertTrue(model.state.tabs.single().dirty)
    }

    @Test
    fun completionDiscardsLateResponsesAndCommitsInOneUndoStep() {
        val model = viewModel(FakeWorkspacePort())
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val result = CompletableFuture<List<CompletionItem>>()
        model.intelligence.services = LanguageServices(
            { it.run() },
            ProjectIndex(1)::snapshot,
            { null },
            {},
            { result },
        )
        val view = model.activeEditor!!
        model.intelligence.tick(true, 0)
        model.intelligence.complete(false)
        view.controller.setCaret(2)
        result.complete(
            listOf(
                CompletionItem("say", "say ", TextRange(0, 3), CompletionKind.COMMAND)
            )
        )
        assertTrue(model.intelligence.items.isEmpty())
        view.controller.setCaret(0)
        model.intelligence.complete(false)
        val index = model.intelligence.items.indexOfFirst { it.insertText == "say " }
        assertTrue(model.intelligence.commit(index))
        assertEquals("say ", view.text)
        assertEquals(4, view.controller.selection.caret)
        model.performAction(ActionIds.EDITOR_UNDO)
        assertEquals("one", view.text)
    }

    @Test
    fun semanticSelectionContractsToTheOriginalCaretAndFormattingUndoesAtomically() {
        val port = FakeWorkspacePort()
        val path = WorkspacePath.parse(packId, "data/example/tags/function/entries.json")!!
        val text = """{"values":["example:one"]}"""
        port.readQueue[path] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(path, text, stamp, false)
                )
            )
        )
        val model = viewModel(port)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.intelligence.services = LanguageServices(
            { it.run() },
            ProjectIndex(1)::snapshot,
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.dispatch(WorkbenchIntent.OpenFile(path))
        val view = model.activeEditor!!
        view.controller.setCaret(text.indexOf("one") + 1)
        val caret = view.controller.selection
        model.performAction(ActionIds.EXTEND_SELECTION)
        val word = view.controller.selection
        assertFalse(word.isEmpty)
        model.performAction(ActionIds.EXTEND_SELECTION)
        assertTrue(
            view.controller.selection.normalizedRange().length > word.normalizedRange().length
        )
        model.performAction(ActionIds.SHRINK_SELECTION)
        assertEquals(word, view.controller.selection)
        model.performAction(ActionIds.SHRINK_SELECTION)
        assertEquals(caret, view.controller.selection)
        model.performAction(ActionIds.EDITOR_REFORMAT)
        assertTrue(view.text.lines().size > 1)
        model.performAction(ActionIds.EDITOR_UNDO)
        assertEquals(text, view.text)
    }

    @Test
    fun snippetInsertionIsUndoableAndTabFollowsRenamedFields() {
        val model = viewModel(FakeWorkspacePort())
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val tools = model.intelligence
        tools.services = LanguageServices(
            { it.run() },
            ProjectIndex(1)::snapshot,
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        tools.snippets = {
            listOf(
                checkNotNull(
                    LiveSnippet.parse("one", "execute as \${1:@a} run \${2:say hi}$0")
                )
            )
        }
        val view = model.activeEditor!!
        view.setCaret(3)
        tools.tick(true, 0)
        fun insert() {
            tools.complete(false)
            assertTrue(tools.commit(tools.items.indexOfFirst { it.provider == "user-templates" }))
        }

        fun selected() =
            view.controller.selection.let { view.text.substring(it.start, it.end) }
        insert()
        assertEquals("execute as @a run say hi", view.text)
        assertEquals("@a", selected())
        model.performAction(ActionIds.EDITOR_UNDO)
        assertEquals("one", view.text)
        assertFalse(tools.moveSnippet(view, false))
        view.setCaret(3)
        insert()
        view.controller.beginImeCommit()
        tools.tick(false, 450)
        view.insertText("@e[type=cow]", InsertKind.IME)
        view.controller.endImeCommit()
        tools.tick(true, 500)
        tools.tick(true, 2000)
        assertTrue(tools.items.isEmpty())
        assertTrue(tools.moveSnippet(view, false))
        assertEquals("say hi", selected())
        assertTrue(tools.moveSnippet(view, true))
        assertEquals("@e[type=cow]", selected())
        assertTrue(tools.moveSnippet(view, false))
        assertTrue(tools.moveSnippet(view, false))
        assertEquals(view.text.length, view.controller.selection.caret)
        assertFalse(tools.moveSnippet(view, false))
    }

    @Test
    fun problemsFollowTheEditorWhileProjectInspectionGroupsOnlyErrorsAndNavigatesAcrossFiles() {
        val second = checkNotNull(WorkspacePath.parse(packId, "data/example/function/b.mcfunction"))
        val text = "# header\r\none"
        val port = FakeWorkspacePort()
        port.readQueue[second] = ArrayDeque(
            listOf(
                CompletableFuture.completedFuture(
                    FileContent(second, text, stamp, false)
                )
            )
        )
        val plugin = TestInspectionPlugin()
        val model = viewModel(port, plugins = listOf(plugin))
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val snapshot = inspectionIndex(mapOf(file to "one", second to text))
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.intelligence.tick(false, 0)
        val inspections = model.intelligence.inspections
        val current = model.state.problems
        assertEquals(2, current.fileCount)
        assertEquals(1, current.warningCount)
        assertTrue(current.items.all { it.path == file })
        assertEquals(InspectionPhase.IDLE, current.inspection.phase)

        inspections.command(ProblemsCommand.PROJECT_ERRORS)
        val project = model.state.problems
        assertEquals(2, plugin.runs)
        assertEquals(InspectionPhase.COMPLETE, project.inspection.phase)
        assertEquals(listOf(file, second), project.items.map { it.path })
        assertTrue(project.items.all { it.severity == ProblemSeverity.ERROR })
        assertEquals(2, project.items.last().line)
        assertEquals(2, project.items.last().column)
        inspections.toggle(second)
        model.dispatch(WorkbenchIntent.PreviousProblem)
        assertEquals(second, model.activeEditor?.path)
        assertEquals(text.length - 2, model.activeEditor?.controller?.selection?.start)
        assertFalse(second in model.state.problems.collapsed)
        inspections.command(ProblemsCommand.FILE)
        assertTrue(model.state.problems.items.all { it.path == second })
        model.dispatch(WorkbenchIntent.OpenProblem(project.items.first().id))
        assertEquals(second, model.activeEditor?.path)
        inspections.command(ProblemsCommand.PROJECT_ERRORS)
        inspections.command(ProblemsCommand.REFRESH)
        assertEquals(3, plugin.runs)
        model.dispatch(WorkbenchIntent.NextProblem)
        assertEquals(file, model.activeEditor?.path)
        model.configurePlugins(setOf(plugin.info.id))
        model.intelligence.tick(false, 1)
        assertEquals(0, model.state.problems.projectCount)
        assertEquals(0, model.state.problems.fileCount)
    }

    @Test
    fun editingHidesOutdatedFileAndProjectResultsUntilTheNewVersionIsIndexed() {
        val model = viewModel(FakeWorkspacePort(), plugins = listOf(TestInspectionPlugin()))
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val view = checkNotNull(model.activeEditor)
        var snapshot = inspectionIndex(mapOf(file to "one"))
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        val inspections = model.intelligence.inspections
        model.intelligence.tick(false, 0)
        inspections.command(ProblemsCommand.PROJECT_ERRORS)
        assertEquals(1, model.state.problems.projectCount)
        view.controller.insertText("x")
        model.syncEditorState()
        assertEquals(0, model.state.problems.fileCount)
        assertTrue(model.state.problems.items.isEmpty())
        model.intelligence.tick(false, 1)
        assertTrue(model.state.problems.inspection.running)
        inspections.command(ProblemsCommand.FILE)
        inspections.command(ProblemsCommand.REFRESH)
        assertTrue(model.state.problems.analyzingFile)
        assertTrue(model.state.problems.items.isEmpty())

        val classifier = DataPackFileClassifier()
        val stamp = AnalysisStamp.of(
            view.text,
            file,
            view.documentId,
            view.documentVersion,
            1,
            null,
            classifier.profile,
        )
        val current = DocumentAnalyzer(classifier).analyze(
            ParseRequest(stamp, classifier.classify(file), view.text)
        )
        snapshot = IndexSnapshot.of(2, 1, mapOf(file to checkNotNull(current.fileEntry)))
        model.intelligence.tick(false, 2)
        assertFalse(model.state.problems.analyzingFile)
        assertEquals(2, model.state.problems.fileCount)
        assertEquals(1, model.state.problems.projectCount)
        assertTrue(model.state.problems.items.all { it.range == TextRange(2, 4) })
    }

    @Test
    fun disablingPluginsClearsOnlyTheirOwnQueriesAndConsoleHistory() {
        val model = viewModel(FakeWorkspacePort())
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        val snapshot = inspectionIndex(mapOf(file to "# TODO fix"))
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        model.intelligence.tick(false, 0)
        model.performAction(ActionIds.CONSOLE)
        assertTrue(model.state.layout.isVisible(ToolWindowId.CONSOLE))
        model.dispatch(
            WorkbenchIntent.MoveToolWindow(ToolWindowId.CONSOLE, ToolWindowZone.RIGHT_TOP)
        )
        model.console.receive("Hello")
        model.performAction(ActionIds.FIND_TODOS)
        assertTrue(model.state.layout.isVisible(ToolWindowId.SEARCH_RESULTS))
        model.configurePlugins(setOf("databench.console"))
        assertTrue(model.console.entries.isEmpty())
        assertFalse(model.state.layout.isAssigned(ToolWindowId.CONSOLE))
        assertFalse(model.state.toolWindows.any { it.id == ToolWindowId.CONSOLE })
        assertFalse(ActionIds.CONSOLE in model.state.actionStates)
        assertTrue(model.state.layout.isVisible(ToolWindowId.SEARCH_RESULTS))
        model.configurePlugins(setOf("databench.tasks"))
        assertFalse(model.state.layout.isVisible(ToolWindowId.SEARCH_RESULTS))
        assertTrue(ActionIds.CONSOLE in model.state.actionStates)
        assertEquals(ToolWindowZone.RIGHT_TOP, model.state.layout.zoneOf(ToolWindowId.CONSOLE))
        assertFalse(model.state.layout.isVisible(ToolWindowId.CONSOLE))
        assertFalse(ActionIds.FIND_TODOS in model.state.actionStates)
    }

    @Test
    fun disabledInspectionsCannotReportACleanProjectAndReenablingRefreshesThePanel() {
        val model = viewModel(FakeWorkspacePort(), plugins = listOf(TestInspectionPlugin()))
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        val snapshot = inspectionIndex(mapOf(file to "one"))
        model.intelligence.services = LanguageServices(
            { it.run() },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        val inspections = model.intelligence.inspections
        model.configurePlugins(setOf("databench.inspections", "test.inspection"))
        inspections.command(ProblemsCommand.PROJECT_ERRORS)
        assertEquals(InspectionPhase.UNAVAILABLE, model.state.problems.inspection.phase)
        model.configurePlugins(setOf("databench.inspections"))
        model.intelligence.tick(false, 1)
        assertEquals(InspectionPhase.COMPLETE, model.state.problems.inspection.phase)
        assertEquals(1, model.state.problems.projectCount)
    }

    @Test
    fun cancelledAndSupersededInspectionsCannotRestoreStaleDiagnostics() {
        val plugin = TestInspectionPlugin()
        val model = viewModel(FakeWorkspacePort(), plugins = listOf(plugin))
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val queued = ArrayDeque<Runnable>()
        var snapshot = inspectionIndex(mapOf(file to "one"))
        model.intelligence.services = LanguageServices(
            { queued.addLast(it) },
            { snapshot },
            { null },
            {},
            { CompletableFuture.completedFuture(emptyList()) },
        )
        val inspections = model.intelligence.inspections
        inspections.command(ProblemsCommand.PROJECT_ERRORS)
        assertTrue(model.state.problems.inspection.running)
        inspections.command(ProblemsCommand.CANCEL)
        queued.removeFirst().run()
        assertEquals(InspectionPhase.CANCELLED, model.state.problems.inspection.phase)
        assertTrue(model.state.problems.items.isEmpty())
        inspections.command(ProblemsCommand.REFRESH)
        snapshot = IndexSnapshot.of(2, 1, emptyMap(), IndexStatus.INDEXING)
        queued.removeFirst().run()
        assertEquals(InspectionPhase.WAITING, model.state.problems.inspection.phase)
        assertTrue(model.state.problems.items.isEmpty())
        snapshot = IndexSnapshot.of(3, 1, emptyMap(), IndexStatus.PARTIAL)
        model.intelligence.tick(false, 0)
        while (queued.isNotEmpty()) queued.removeFirst().run()
        assertEquals(InspectionPhase.PARTIAL, model.state.problems.inspection.phase)
        assertTrue(model.state.problems.items.isEmpty())
    }

    private fun inspectionIndex(files: Map<WorkspacePath, String>): IndexSnapshot {
        val classifier = DataPackFileClassifier()
        val analyzer = DocumentAnalyzer(classifier)
        return IndexSnapshot.of(
            1,
            1,
            files.mapValues { (path, text) ->
                val stamp = AnalysisStamp.of(text, path, null, 0, 1, null, classifier.profile)
                checkNotNull(
                    analyzer.analyze(
                        ParseRequest(stamp, classifier.classify(path), text)
                    ).fileEntry
                )
            },
        )
    }

    private class TestInspectionPlugin : DataBenchPlugin {

        override val info = PluginInfo(
            "test.inspection",
            UiText.literal("Test"),
            UiText.literal("Diagnostics"),
            "1",
        )
        var runs = 0

        override fun register(extensions: PluginExtensions) {
            extensions.inspection { snapshot, _, _ ->
                runs++
                snapshot.files.map { (path, entry) ->
                    val end = checkNotNull(entry.lines).length
                    val error = Diagnostic(
                        path,
                        TextRange(end - 2, end),
                        DiagnosticSeverity.ERROR,
                        "example.error",
                        "Error",
                        "Test",
                        entry.stamp,
                    )
                    listOf(
                        error,
                        error.copy(severity = DiagnosticSeverity.WARNING, code = "example.warning")
                    )
                }.flatten()
            }
        }

    }

    private class TestRuntime : MinecraftRuntimePort {

        var runs = 0
        var reloads = 0
        var packs = emptyList<RuntimePack>()
        var validation = ValidationResult(true, emptyList())
        var reloadResult = ReloadResult(true, emptyList())

        override fun context() =
            CompletableFuture.completedFuture(
                RuntimeContextSnapshot(1, 1, "26.1.2", packs, true, true)
            )

        override fun validate(pack: PackId?) =
            CompletableFuture.completedFuture(validation)

        override fun reload(): CompletionStage<ReloadResult> {
            reloads++
            return CompletableFuture.completedFuture(reloadResult)
        }

        override fun runFunction(path: WorkspacePath): CompletionStage<FunctionExecutionResult> {
            runs++
            return CompletableFuture.completedFuture(
                FunctionExecutionResult(true, listOf(path.toString()))
            )
        }

    }

    private fun viewModel(
        port: WorkspacePort,
        store: WorkbenchSettingsStore? = null,
        recovery: DocumentRecovery? = null,
        plugins: List<DataBenchPlugin> = emptyList(),
    ): WorkbenchViewModel {
        val openDocument = OpenDocument(port)
        return WorkbenchViewModel(
            generation = 1,
            clientExecutor = { it.run() },
            clipboard = EmptyClipboard,
            useCases = WorkbenchUseCases(
                refreshWorkspace = RefreshWorkspace(ListDataPacks(port), port),
                listDirectory = ListDirectory(port),
                openDocument = openDocument,
                revertDocument = RevertDocument(openDocument),
                saveAllDocuments = SaveAllDocuments(SaveDocument(port)),
                createFile = CreateFile(port),
                createDataPack = CreateDataPack(port),
                renameFile = RenameFile(port),
                deleteFile = DeleteFile(port),
            ),
            settingsStore = store,
            recovery = recovery,
            installedPlugins = plugins,
        )
    }

    private class RecordingSettingsStore : WorkbenchSettingsStore {

        val saved = ArrayList<WorkbenchSettings>()

        override fun load(): WorkbenchSettings =
            WorkbenchSettings()

        override fun save(settings: WorkbenchSettings) {
            saved += settings
        }

    }

    private class FakeWorkspacePort : WorkspacePort {

        var zip: Boolean = false
        val writes = ArrayList<WorkspacePath>()
        val writeResults = HashMap<WorkspacePath, WriteResult>()
        val pendingWrites = HashMap<WorkspacePath, CompletableFuture<WriteResult>>()
        val readQueue = HashMap<WorkspacePath, ArrayDeque<CompletableFuture<FileContent>>>()

        private val rootEntry = FileEntry(
            path = WorkspacePath.packRoot(PackId.parse("example")!!),
            name = "example",
            kind = EntryKind.DIRECTORY,
            packKind = if (zip) PackKind.ZIP else PackKind.DIRECTORY,
            readOnly = zip,
        )

        override fun listRoot(): CompletionStage<List<FileEntry>> =
            CompletableFuture.completedFuture(listOf(rootEntry))

        override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> =
            CompletableFuture.completedFuture(emptyList())

        override fun read(path: WorkspacePath): CompletionStage<FileContent> {
            val queue = readQueue[path]
            if (!queue.isNullOrEmpty()) {
                return queue.removeFirst()
            }
            return CompletableFuture.completedFuture(
                FileContent(
                    path = path,
                    text = "one",
                    stamp = FileStamp.Present(1, 2, "hash"),
                    readOnly = zip,
                )
            )
        }

        override fun write(
            path: WorkspacePath,
            content: ByteArray,
            expected: FileStamp,
        ): CompletionStage<WriteResult> {
            writes += path
            pendingWrites.remove(path)?.let { return it }
            return CompletableFuture.completedFuture(
                writeResults[path]
                    ?: WriteResult.Success(
                        FileStamp.Present(
                            1,
                            2,
                            "hash"
                        )
                    )
            )
        }

        override fun create(
            path: WorkspacePath,
            content: ByteArray,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(
                    FileStamp.Present(
                        1,
                        2,
                        "hash"
                    )
                )
            )

        override fun createPack(
            packId: PackId,
            metadata: ByteArray,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(
                    FileStamp.Present(
                        1,
                        2,
                        "hash"
                    )
                )
            )

        override fun delete(
            path: WorkspacePath,
            expected: FileStamp,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(WriteResult.Success(FileStamp.Absent))

        override fun rename(
            source: WorkspacePath,
            target: WorkspacePath,
            expected: FileStamp,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(
                    FileStamp.Present(
                        1,
                        2,
                        "hash"
                    )
                )
            )

        override fun close() =
            Unit

    }

}
