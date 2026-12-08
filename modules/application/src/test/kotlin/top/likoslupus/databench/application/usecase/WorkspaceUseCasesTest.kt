package top.likoslupus.databench.application.usecase

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.workspace.DocumentSaveResult
import top.likoslupus.databench.application.workspace.DocumentToSave
import top.likoslupus.databench.application.workspace.FileOperationResult
import top.likoslupus.databench.application.workspace.OpenDocumentResult
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.*
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class WorkspaceUseCasesTest {

    private val packId = PackId.parse("example")!!
    private val stamp = FileStamp.Present(1, 2, "hash")
    private val packRoot = WorkspacePath.packRoot(packId)

    @Test
    fun savesDirtyWritableDocumentsInStableOrder() {
        val port = FakeWorkspacePort()
        val useCase = SaveAllDocuments(SaveDocument(port))
        val a = path("data/example/function/a.mcfunction")
        val b = path("data/example/function/b.mcfunction")
        val readOnly = path("data/example/function/c.mcfunction")

        val result = useCase.invoke(
            listOf(
                document("b", b, dirty = true),
                document("a", a, dirty = true),
                document("c", readOnly, dirty = true, readOnly = true),
                document("d", path("data/example/function/d.mcfunction"), dirty = false),
            )
        ).toCompletableFuture().get()

        assertEquals(listOf(a, b), port.writes.map { it.first })
        assertEquals(2, result.savedCount)
        assertEquals(1, result.skippedReadOnlyCount)
        assertEquals(0, result.failedCount)
        assertTrue(result.allSucceeded)
        assertEquals(3, result.outcomes.size)
    }

    @Test
    fun conflictLeavesOutcomeFailedAndDoesNotReportSuccess() {
        val port = FakeWorkspacePort().apply {
            writeResults[path("data/example/function/a.mcfunction")] =
                WriteResult.Conflict(FileStamp.Present(9, 9, "current"))
        }
        val useCase = SaveAllDocuments(SaveDocument(port))
        val result = useCase.invoke(
            listOf(
                document(
                    "a",
                    path("data/example/function/a.mcfunction"),
                    dirty = true
                )
            )
        ).toCompletableFuture().get()

        assertEquals(1, result.failedCount)
        assertFalse(result.allSucceeded)
        assertInstanceOf(
            DocumentSaveResult.Conflict::class.java,
            result.outcomes.single().result
        )
    }

    @Test
    fun readOnlySaveDoesNotWrite() {
        val port = FakeWorkspacePort()
        val path = path("data/example/function/a.mcfunction")
        val result = SaveDocument(port)
                .invoke(path, "text", stamp, readOnly = true)
                .toCompletableFuture()
                .get()

        assertInstanceOf(
            DocumentSaveResult.ReadOnly::class.java,
            result
        )
        assertTrue(port.writes.isEmpty())
    }

    @Test
    fun createPackMcmetaUsesModernFormat() {
        val port = FakeWorkspacePort()
        val result = CreateFile(port)
                .invoke(packId, "pack.mcmeta")
                .toCompletableFuture()
                .get()

        assertInstanceOf(
            FileOperationResult.Created::class.java,
            result
        )
        val created = String(
            port.created.single().second,
            StandardCharsets.UTF_8
        ).filterNot { it.isWhitespace() }
        assertTrue(created.contains("\"min_format\":[101,1]"))
        assertTrue(created.contains("\"max_format\":[101,1]"))
        assertFalse(created.contains("\"pack_format\""))
    }

    @Test
    fun createsNestedFunctionFile() {
        val port = FakeWorkspacePort()
        val result = CreateFile(port)
                .invoke(packId, "data/example/function/new.mcfunction")
                .toCompletableFuture()
                .get()

        val created = assertInstanceOf(FileOperationResult.Created::class.java, result)
        assertEquals(path("data/example/function/new.mcfunction"), created.path)
        assertEquals(1, port.created.size)
    }

    @Test
    fun invalidCreatePathDoesNotReachPort() {
        val port = FakeWorkspacePort()
        val result = CreateFile(port)
                .invoke(packId, "README.txt")
                .toCompletableFuture()
                .get()

        val failure = assertInstanceOf(
            FileOperationResult.Failure::class.java,
            result
        )
        assertNotNull(failure.error)
        assertTrue(port.created.isEmpty())
    }

    @Test
    fun openWorkspaceReturnsRootPacks() {
        val port = FakeWorkspacePort()
        val result = OpenWorkspace(ListDataPacks(port))
                .invoke()
                .toCompletableFuture()
                .get()
        assertEquals(
            listOf(packRoot),
            result.entries.map { it.path }
        )
    }

    @Test
    fun renameAndDeleteUseExpectedStamps() {
        val port = FakeWorkspacePort()
        val source = path("data/example/function/a.mcfunction")
        val renamed = RenameFile(port)
                .invoke(source, "data/example/function/b.mcfunction")
                .toCompletableFuture()
                .get()
        assertInstanceOf(
            FileOperationResult.Renamed::class.java,
            renamed
        )
        assertEquals(1, port.renames)

        val deleted = DeleteFile(port)
                .invoke(source)
                .toCompletableFuture()
                .get()
        assertInstanceOf(
            FileOperationResult.Deleted::class.java,
            deleted
        )
        assertEquals(1, port.deletes)
    }

    @Test
    fun openDocumentRejectsNonTextFilesBeforeReading() {
        val port = FakeWorkspacePort()
        val result = OpenDocument(port)
                .invoke(path("data/example/function/image.png"))
                .toCompletableFuture()
                .get()

        assertInstanceOf(
            OpenDocumentResult.Failed::class.java,
            result
        )
        assertTrue(port.reads.isEmpty())
    }

    @Test
    fun createDataPackWritesModernMetadata() {
        val port = FakeWorkspacePort()
        val result = CreateDataPack(port)
                .invoke("new_pack", "Example")
                .toCompletableFuture()
                .get()

        assertInstanceOf(FileOperationResult.Created::class.java, result)
        assertEquals(1, port.createdPacks.size)
        val metadata = String(port.createdPacks.single().second, StandardCharsets.UTF_8)
        val compact = metadata.replace(Regex("\\s+"), " ")
        assertTrue(compact.contains("\"min_format\": [ 101, 1 ]"))
        assertTrue(compact.contains("\"max_format\": [ 101, 1 ]"))
        assertTrue(metadata.contains("\"description\": \"Example\""))
    }

    @Test
    fun createDataPackRejectsInvalidNames() {
        val port = FakeWorkspacePort()
        val result = CreateDataPack(port)
                .invoke("Bad Name", "")
                .toCompletableFuture()
                .get()

        assertInstanceOf(FileOperationResult.Failure::class.java, result)
        assertTrue(port.createdPacks.isEmpty())
    }

    @Test
    fun refreshReturnsRootLoadedDirectoriesAndErrors() {
        val port = FakeWorkspacePort()
        val data = path("data")
        val functions = path("data/example/function")
        port.directoryEntries[data] = emptyList()
        port.listErrors[functions] = WorkspaceError.Io("boom")
        val useCase = RefreshWorkspace(ListDataPacks(port), port)

        val result = useCase
                .invoke(setOf(data, functions))
                .toCompletableFuture()
                .get()

        assertEquals(
            listOf(packRoot),
            result.root.map { it.path }
        )
        assertTrue(result.directories.containsKey(data))
        assertTrue(result.errors.containsKey(functions))
        assertNull(result.rootError)
    }

    private fun document(
        id: String,
        path: WorkspacePath,
        dirty: Boolean,
        readOnly: Boolean = false,
    ): DocumentToSave =
        DocumentToSave(
            documentId = DocumentId(id),
            path = path,
            text = "text",
            stamp = stamp,
            readOnly = readOnly,
            dirty = dirty,
        )

    private fun path(relative: String): WorkspacePath =
        WorkspacePath.parse(packId, relative)!!

    private class FakeWorkspacePort : WorkspacePort {

        val writes = ArrayList<Pair<WorkspacePath, ByteArray>>()
        val created = ArrayList<Pair<WorkspacePath, ByteArray>>()
        val createdPacks = ArrayList<Pair<PackId, ByteArray>>()
        val reads = ArrayList<WorkspacePath>()
        val directoryEntries = HashMap<WorkspacePath, List<FileEntry>>()
        val listErrors = HashMap<WorkspacePath, WorkspaceError>()
        val writeResults = HashMap<WorkspacePath, WriteResult>()
        var renames = 0
        var deletes = 0

        private val rootEntry = FileEntry(
            path = WorkspacePath.packRoot(PackId.parse("example")!!),
            name = "example",
            kind = EntryKind.DIRECTORY,
            packKind = PackKind.DIRECTORY,
        )

        override fun listRoot(): CompletionStage<List<FileEntry>> =
            CompletableFuture.completedFuture(listOf(rootEntry))

        override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> =
            listErrors[path].let {
                when {
                    it != null -> CompletableFuture.failedFuture(WorkspaceException(it))
                    else -> CompletableFuture.completedFuture(directoryEntries[path].orEmpty())
                }
            }

        override fun read(path: WorkspacePath): CompletionStage<FileContent> {
            reads += path
            return CompletableFuture.completedFuture(
                FileContent(
                    path,
                    "text",
                    FileStamp.Present(1, 2, "hash"),
                    false
                )
            )
        }

        override fun write(
            path: WorkspacePath,
            content: ByteArray,
            expected: FileStamp,
        ): CompletionStage<WriteResult> {
            writes += path to content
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
        ): CompletionStage<WriteResult> {
            created += path to content
            return CompletableFuture.completedFuture(
                WriteResult.Success(
                    FileStamp.Present(
                        1,
                        2,
                        "hash"
                    )
                )
            )
        }

        override fun createPack(
            packId: PackId,
            metadata: ByteArray,
        ): CompletionStage<WriteResult> {
            createdPacks += packId to metadata
            return CompletableFuture.completedFuture(
                WriteResult.Success(FileStamp.Present(1, 2, "hash"))
            )
        }

        override fun delete(
            path: WorkspacePath,
            expected: FileStamp,
        ): CompletionStage<WriteResult> {
            deletes++
            return CompletableFuture.completedFuture(WriteResult.Success(FileStamp.Absent))
        }

        override fun rename(
            source: WorkspacePath,
            target: WorkspacePath,
            expected: FileStamp,
        ): CompletionStage<WriteResult> {
            renames++
            return CompletableFuture.completedFuture(
                WriteResult.Success(FileStamp.Present(1, 2, "hash"))
            )
        }

        override fun close() =
            Unit

    }

}
