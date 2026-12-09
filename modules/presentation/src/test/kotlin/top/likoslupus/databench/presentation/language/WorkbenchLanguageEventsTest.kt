package top.likoslupus.databench.presentation.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.usecase.CreateDataPack
import top.likoslupus.databench.application.usecase.CreateFile
import top.likoslupus.databench.application.usecase.DeleteFile
import top.likoslupus.databench.application.usecase.ListDataPacks
import top.likoslupus.databench.application.usecase.ListDirectory
import top.likoslupus.databench.application.usecase.OpenDocument
import top.likoslupus.databench.application.usecase.RefreshWorkspace
import top.likoslupus.databench.application.usecase.RenameFile
import top.likoslupus.databench.application.usecase.RevertDocument
import top.likoslupus.databench.application.usecase.SaveAllDocuments
import top.likoslupus.databench.application.usecase.SaveDocument
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.model.EntryKind
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.PackKind
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.core.workspace.model.WriteResult
import top.likoslupus.databench.presentation.workbench.WorkbenchEffect
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchUseCases
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class RecordingLanguageEvents : LanguageAnalysisEvents {

    val changed = ArrayList<LanguageDocumentState>()
    val closed = ArrayList<DocumentId>()
    val created = ArrayList<WorkspacePath>()
    val removed = ArrayList<WorkspacePath>()
    var invalidations: Int = 0

    override fun documentChanged(document: LanguageDocumentState) {
        changed += document
    }

    override fun documentClosed(
        documentId: DocumentId,
        path: WorkspacePath,
        wasDirty: Boolean,
    ) {
        closed += documentId
    }

    override fun projectFileChanged(path: WorkspacePath) {
        created += path
    }

    override fun projectFileRemoved(path: WorkspacePath) {
        removed += path
    }

    override fun projectFileRenamed(
        source: WorkspacePath,
        target: WorkspacePath,
    ) {
        removed += source
        created += target
    }

    override fun workspaceInvalidated() {
        invalidations++
    }

}

class WorkbenchLanguageEventsTest {

    private val packId = PackId.parse("example")!!
    private val file = WorkspacePath.parse(packId, "data/example/function/a.mcfunction")!!

    @Test
    fun openingAndSavingPublishChangedDocumentSnapshots() {
        val events = RecordingLanguageEvents()
        val model = viewModel(events)

        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val opened = events.changed.last()
        assertEquals(file, opened.path)
        assertEquals(0, opened.version)

        model.activeEditor!!.controller.insertText("changed")
        model.dispatch(WorkbenchIntent.SaveAll)
        val saved = events.changed.last()
        assertTrue(saved.version > opened.version)
        assertTrue(saved.text.contains("changed"))
    }

    @Test
    fun closingADocumentPublishesADocumentClosedEvent() {
        val events = RecordingLanguageEvents()
        val model = viewModel(events)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        val id = model.state.tabs.single().documentId

        model.dispatch(WorkbenchIntent.CloseDocument(id))

        assertEquals(listOf(id), events.closed)
    }

    @Test
    fun workspaceInvalidationPublishesOneInvalidation() {
        val events = RecordingLanguageEvents()
        val model = viewModel(events)

        model.invalidate()
        model.invalidate()

        assertEquals(1, events.invalidations)
    }

    @Test
    fun deletePublishesProjectFileRemoved() {
        val events = RecordingLanguageEvents()
        val model = viewModel(events)
        model.dispatch(WorkbenchIntent.RefreshWorkspace)
        model.dispatch(WorkbenchIntent.OpenFile(file))
        model.pollEffects()
        model.dispatch(WorkbenchIntent.DeleteFile(file))
        model.dispatch(WorkbenchIntent.ConfirmDeleteFile(file))

        assertTrue(events.removed.contains(file))
    }

    private fun viewModel(events: RecordingLanguageEvents): WorkbenchViewModel {
        val port = TestPort()
        val openDocument = OpenDocument(port)
        val model = WorkbenchViewModel(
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
        )
        model.languageEvents = events
        return model
    }

    private class TestPort : WorkspacePort {

        private val packId = PackId.parse("example")!!

        private val rootEntry = FileEntry(
            path = WorkspacePath.packRoot(packId),
            name = "example",
            kind = EntryKind.DIRECTORY,
            packKind = PackKind.DIRECTORY,
        )

        override fun listRoot(): CompletionStage<List<FileEntry>> =
            CompletableFuture.completedFuture(listOf(rootEntry))

        override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> =
            CompletableFuture.completedFuture(emptyList())

        override fun read(path: WorkspacePath): CompletionStage<FileContent> =
            CompletableFuture.completedFuture(
                FileContent(
                    path = path,
                    text = "one",
                    stamp = FileStamp.Present(1, 2, "hash"),
                    readOnly = false,
                )
            )

        override fun write(
            path: WorkspacePath,
            content: ByteArray,
            expected: FileStamp,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(FileStamp.Present(content.size.toLong(), 3, "next"))
            )

        override fun create(
            path: WorkspacePath,
            content: ByteArray,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(FileStamp.Present(content.size.toLong(), 3, "next"))
            )

        override fun createPack(
            packId: PackId,
            metadata: ByteArray,
        ): CompletionStage<WriteResult> =
            CompletableFuture.completedFuture(
                WriteResult.Success(FileStamp.Present(metadata.size.toLong(), 3, "next"))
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
                WriteResult.Success(FileStamp.Present(1, 3, "next"))
            )

        override fun close() = Unit

    }

}
