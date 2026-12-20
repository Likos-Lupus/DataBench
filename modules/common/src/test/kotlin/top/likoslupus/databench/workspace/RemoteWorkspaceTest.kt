package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.application.remote.RemoteAudit
import top.likoslupus.databench.application.remote.RemoteWorkspacePort
import top.likoslupus.databench.application.remote.RemoteWorkspaceServer
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.*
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

    private fun <T> CompletionStage<T>.await(): T =
        toCompletableFuture().get()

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
