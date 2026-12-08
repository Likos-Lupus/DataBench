package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.usecase.*
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettingsStore
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class WorkbenchViewModelTest {

    private val packId = PackId.parse("example")!!
    private val packRoot = WorkspacePath.packRoot(packId)
    private val stamp = FileStamp.Present(1, 2, "hash")
    private val file = WorkspacePath.parse(packId, "data/example/function/a.mcfunction")!!

    @Test
    fun refreshPublishesReadyWorkspace() {
        val viewModel = viewModel(FakeWorkspacePort())
        var observed: top.likoslupus.databench.presentation.state.WorkbenchUiState? = null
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
    fun uiScaleDefaultsToHalfAndCanBeChanged() {
        val viewModel = viewModel(FakeWorkspacePort())
        assertEquals(0.5f, viewModel.state.uiScale)

        viewModel.dispatch(WorkbenchIntent.SetUiScale(1.25f))

        assertEquals(1.25f, viewModel.state.uiScale)
        assertEquals(1.25f, viewModel.settings.uiScale)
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

        viewModel.dispatch(WorkbenchIntent.ShowToolWindow(ToolWindowId.OUTPUT))

        assertEquals(
            ToolWindowId.OUTPUT,
            store.saved.last().layout.zone(ToolWindowZone.BOTTOM_RIGHT).open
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

    private fun viewModel(
        port: WorkspacePort,
        store: WorkbenchSettingsStore? = null,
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
