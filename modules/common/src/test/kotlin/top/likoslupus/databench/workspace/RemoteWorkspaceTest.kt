package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.application.language.*
import top.likoslupus.databench.application.remote.RemoteAudit
import top.likoslupus.databench.application.remote.RemoteWorkspacePort
import top.likoslupus.databench.application.remote.RemoteWorkspaceServer
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.protocol.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException

class RemoteWorkspaceTest {

    @TempDir
    lateinit var root: Path

    private val operator = UUID.randomUUID()
    private val pack = WorkspacePath.parseFull("test")!!
    private val file = WorkspacePath.parseFull("test/data/test/function/hello.mcfunction")!!
    private val audit = arrayListOf<RemoteAudit>()
    private val frames = arrayListOf<ByteArray>()
    private var access = RemoteCapability.entries.toSet()
    private val backend by lazy {
        Files.createDirectories(root.resolve("test"))
        LocalWorkspaceBackend(
            PathPolicy(root),
            { listOf(FileEntry(pack, "test", EntryKind.DIRECTORY, PackKind.DIRECTORY)) },
            root.resolve("backups"),
            "world",
            { it.run() },
        )
    }
    private val server by lazy {
        RemoteWorkspaceServer(
            backend,
            operator,
            { access },
            { audit += it },
            { CompletableFuture.completedFuture(true) })
    }

    private fun connect(): RemoteWorkspacePort {
        lateinit var client: RemoteWorkspacePort
        client = RemoteWorkspacePort { bytes ->
            frames += bytes
            server.receive(operator, bytes, client::receive)
        }
        assertEquals(access, client.connect().await())
        return client
    }

    @Test
    fun batchChecksStampsRetainsPerFileErrorsAndHonorsReadAccess() {
        val client = connect()
        client.create(file, "say first".toByteArray()).await()
        val stamp = client.read(file).await().stamp as FileStamp.Present
        val second = file.parent()!!.child("second.mcfunction")
        val missing = file.parent()!!.child("missing.mcfunction")
        client.create(second, "say changed".toByteArray()).await()
        access = setOf(RemoteCapability.READ)
        val targets = linkedMapOf(file to stamp, second to null, missing to null)
        val before = frames.size
        val batch = client.readBatch(targets).await()
        assertEquals(before + 1, frames.size)
        assertNull(batch.getValue(file).getOrThrow())
        val changed = requireNotNull(batch.getValue(second).getOrThrow())
        assertEquals("say changed", changed.text)
        assertTrue(changed.readOnly)
        assertTrue(batch.getValue(missing).isFailure)
        access = emptySet()
        assertThrows(ExecutionException::class.java) { client.readBatch(targets).await() }
        client.close()
        server.close()
    }

    private fun <T> CompletionStage<T>.await(): T =
        toCompletableFuture().get()

    @Test
    fun refreshBatchesRequestsAndReusesOnlyUnchangedContributions() {
        val folder = Files.createDirectories(root.resolve(file.parent().toString()))
        repeat(36) { Files.writeString(folder.resolve("f$it.mcfunction"), "say $it") }
        val client = connect()
        val index = ProjectIndex(1)
        val coordinator = LanguageAnalysisCoordinator(
            { it.run() }, AnalyzeDocument(DocumentAnalyzer()), UpdateIndexedDocument(index),
        )
        val refresh = RefreshProjectIndex(client, ScanProjectFiles(client), coordinator, index)
        val start = frames.size
        val first = refresh.invoke().await() as ProjectIndexRefreshResult.Completed
        assertEquals(36, first.indexedFiles)
        assertEquals(8, frames.size - start)
        Files.writeString(folder.resolve("f2.mcfunction"), "say changed")
        Files.delete(folder.resolve("f3.mcfunction"))
        val next = refresh.invoke().await() as ProjectIndexRefreshResult.Completed
        assertEquals(35, next.indexedFiles)
        val changed = file.parent()!!.child("f2.mcfunction")
        val kept = file.parent()!!.child("f1.mcfunction")
        assertSame(first.snapshot.files[kept], next.snapshot.files.getValue(kept))
        assertNotEquals(
            first.snapshot.files.getValue(changed).contentHash,
            next.snapshot.files.getValue(changed).contentHash
        )
        assertEquals(36, first.snapshot.files.size)
        client.close()
        server.close()
    }

    @Test
    fun olderServerFallsBackToSingleReadsAfterFirstUnsupportedBatch() {
        val local = root.resolve(file.toString())
        Files.createDirectories(local.parent)
        Files.writeString(local, "say first")
        var batchAttempts = 0
        val assembler = FrameCodec.Assembler()
        lateinit var client: RemoteWorkspacePort
        client = RemoteWorkspacePort { bytes ->
            val transfer = requireNotNull(assembler.receive(bytes))
            if (WorkspaceCodec.request(transfer.payload).operation == Operation.READ_BATCH) {
                batchAttempts++
                val error = WorkspaceCodec.response(RemoteResponse.Failure(RemoteError.UNSUPPORTED))
                FrameCodec.frames(transfer.id, transfer.session, error).forEach(client::receive)
            } else {
                server.receive(operator, bytes, client::receive)
            }
        }
        repeat(2) {
            val result = client.readBatch(mapOf(file to null)).await()
            assertEquals("say first", result.getValue(file).getOrThrow()?.text)
        }
        assertEquals(1, batchAttempts)
        client.close()
        server.close()
    }

    @Test
    fun multiFrameUnicodeWriteReadConflictMoveDeleteReloadAndAudit() {
        val client = connect()
        assertEquals(pack, client.listRoot().await().single().path)
        val content = "say 你好 🐈\r\n".repeat(6_000)
        val created = client.create(file, content.toByteArray()).await() as WriteResult.Success
        assertTrue(frames.size > 3)
        assertEquals(content, client.read(file).await().text)
        assertEquals(file, client.list(file.parent()!!).await().single().path)
        val updated = client.write(file, "say updated".toByteArray(), created.stamp)
                .await() as WriteResult.Success
        val stale = client.write(file, "lost".toByteArray(), created.stamp).await()
        assertEquals(WriteResult.Conflict(updated.stamp), stale)
        val moved = file.parent()!!.child("other.mcfunction")
        val renamed = client.rename(file, moved, updated.stamp).await() as WriteResult.Success
        assertEquals("say updated", client.read(moved).await().text)
        assertTrue(client.delete(moved, renamed.stamp).await() is WriteResult.Success)
        assertTrue(client.reload().await())
        assertTrue(audit.all { it.operator == operator })
        assertTrue(audit.any { it.operation == Operation.RELOAD && it.result == "OK" })
        assertTrue(audit.any { it.operation == Operation.WRITE && it.result == "CONFLICT" })
        val restored = BackupManager(root.resolve("backups")).latestBackup("world", moved)
        assertEquals("say updated", Files.readString(requireNotNull(restored)))
        client.close()
        server.close()
    }

    @Test
    fun handshakeVersionSessionIdentityReplayAndRevocation() {
        fun call(frame: ByteArray): Transfer {
            val assembler = FrameCodec.Assembler()
            var reply: Transfer? = null
            server.receive(operator, frame) { reply = assembler.receive(it) }
            return requireNotNull(reply)
        }

        val unsupported = RemoteRequest(Operation.HELLO, minimumVersion = 2, maximumVersion = 3)
        val frame = FrameCodec.frames(1, 0, WorkspaceCodec.request(unsupported)).single()
        server.receive(UUID.randomUUID(), frame) { fail<Unit>("Wrong player received a reply") }
        assertEquals(
            RemoteResponse.Failure(RemoteError.UNSUPPORTED),
            WorkspaceCodec.response(call(frame).payload)
        )
        val hello = call(
            FrameCodec.frames(2, 0, WorkspaceCodec.request(RemoteRequest(Operation.HELLO)))
                    .single()
        )
        val request = WorkspaceCodec.request(RemoteRequest(Operation.CREATE, file, text = "hello"))
        val invalid = call(FrameCodec.frames(3, 0, request).single())
        assertEquals(
            RemoteResponse.Failure(RemoteError.SESSION),
            WorkspaceCodec.response(invalid.payload)
        )
        val create = FrameCodec.frames(3, hello.session, request).single()
        access = setOf(RemoteCapability.READ)
        assertEquals(
            RemoteResponse.Failure(RemoteError.PERMISSION),
            WorkspaceCodec.response(call(create).payload)
        )
        access = RemoteCapability.entries.toSet()
        assertEquals(
            RemoteResponse.Failure(RemoteError.REPLAY),
            WorkspaceCodec.response(call(create).payload)
        )
        assertFalse(Files.exists(root.resolve(file.toString())))
    }

    @Test
    fun readOnlyServerRefusesSymlinksAndDisconnectFailsPendingRequests() {
        val outside = root.resolve("secret")
        Files.writeString(outside, "outside")
        val link = root.resolve(file.toString())
        Files.createDirectories(link.parent)
        Files.createSymbolicLink(link, outside)
        access = setOf(RemoteCapability.READ)
        val client = connect()
        assertTrue(client.listRoot().await().single().readOnly)
        val error = assertThrows(ExecutionException::class.java) { client.read(file).await() }
        assertTrue((error.cause as WorkspaceException).error is WorkspaceError.PathRejected)
        assertTrue(client.create(file, byteArrayOf()).await() is WriteResult.Failure)
        assertEquals("outside", Files.readString(outside))
        val unresponsive = RemoteWorkspacePort {}
        val read = unresponsive.read(file)
        unresponsive.close()
        assertThrows(ExecutionException::class.java) { read.await() }
    }

}
