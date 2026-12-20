package top.likoslupus.databench.paper

import io.papermc.paper.event.server.ServerResourcesReloadedEvent.Cause
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.messaging.StandardMessenger
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.application.remote.RemoteAudit
import top.likoslupus.databench.application.remote.RemoteWorkspacePort
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.protocol.*
import top.likoslupus.databench.workspace.LocalWorkspaceBackend
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage
import java.util.concurrent.TimeUnit

class PaperSessionTest {

    @TempDir
    lateinit var level: Path

    private val operator = UUID.randomUUID()
    private val grants = mutableSetOf("databench.read", "databench.write", "databench.reload")
    private val path =
        requireNotNull(WorkspacePath.parseFull("demo/data/demo/function/start.mcfunction"))
    private val audit = mutableListOf<RemoteAudit>()
    private var connected = true
    private var now = 0L
    private var reloads = 0
    private val reload = PaperReload({ reloads++ }, { now })

    @Test
    fun transfersChunkedFilesWithinPaperMessageLimitsAndChecksRightsAfterHandshake() {
        val messenger = StandardMessenger()
        val plugin = Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(Plugin::class.java)
        ) { owner, method, args ->
            when (method.name) {
                "hashCode" -> System.identityHashCode(owner)
                "equals" -> owner === args[0]
                "isEnabled" -> true
                else -> error(method.name)
            }
        } as Plugin
        messenger.registerOutgoingPluginChannel(plugin, WorkspaceProtocol.CHANNEL)
        var framesSent = 0
        lateinit var session: PaperSession
        val client = RemoteWorkspacePort { session.receive(operator, it) }
        session = session { frame ->
            StandardMessenger.validatePluginMessage(
                messenger,
                plugin,
                WorkspaceProtocol.CHANNEL,
                frame,
            )
            framesSent++
            client.receive(frame)
        }
        fun <T> await(stage: CompletionStage<T>): T {
            repeat(20) {
                if (!stage.toCompletableFuture().isDone) assertTrue(session.flush())
            }
            return stage.toCompletableFuture().get(1, TimeUnit.SECONDS)
        }
        assertEquals(RemoteCapability.entries.toSet(), await(client.connect()))
        val body = "say 你好\n".repeat(85_000)
        assertInstanceOf(
            WriteResult.Success::class.java,
            await(client.create(path, body.toByteArray()))
        )
        val before = framesSent
        val file = await(client.read(path))
        assertEquals(body, file.text)
        assertTrue(framesSent - before > 32)
        grants.remove("databench.write")
        val result =
            await(client.write(path, "bad".toByteArray(), file.stamp)) as WriteResult.Failure
        assertTrue(result.error is WorkspaceError.PermissionDenied)
        assertEquals(body, Files.readString(level.resolve("datapacks").resolve(path.toString())))
        assertEquals("PERMISSION", audit.last().result)
        grants.remove("databench.reload")
        assertThrows(CompletionException::class.java) {
            val denied = client.reload()
            session.flush()
            denied.toCompletableFuture().join()
        }
        assertEquals(0, reloads)
        session.close()
        client.close()
    }

    @Test
    fun rejectsDifferentPlayerAndSuppressesPendingContentOnRevocationOrDisconnect() {
        val replies = mutableListOf<ByteArray>()
        val session = session(replies::add)
        val hello =
            FrameCodec.frames(1, 0, WorkspaceCodec.request(RemoteRequest(Operation.HELLO))).single()
        session.receive(UUID.randomUUID(), hello)
        session.flush()
        assertTrue(replies.isEmpty())
        grants.remove("databench.read")
        session.receive(operator, hello)
        session.flush()
        val denied = requireNotNull(FrameCodec.Assembler().receive(replies.single()))
        assertEquals(
            RemoteResponse.Failure(RemoteError.PERMISSION),
            WorkspaceCodec.response(denied.payload)
        )
        replies.clear()
        grants.add("databench.read")
        session.receive(operator, hello)
        session.flush()
        val accepted = requireNotNull(FrameCodec.Assembler().receive(replies.single()))
        assertTrue(WorkspaceCodec.response(accepted.payload) is RemoteResponse.Accepted)
        replies.clear()
        val request = WorkspaceCodec.request(RemoteRequest(Operation.ROOT))
        session.receive(operator, FrameCodec.frames(2, accepted.session, request).single())
        grants.remove("databench.read")
        session.flush()
        assertTrue(replies.isEmpty())
        grants.add("databench.read")
        session.receive(operator, FrameCodec.frames(3, accepted.session, request).single())
        connected = false
        assertFalse(session.flush())
        session.close()
        connected = true
        assertFalse(session.flush())
        assertTrue(replies.isEmpty())
    }

    @Test
    fun waitsForPluginResourceReloadAndBoundsRequestLifetime() {
        val pending = reload.request().toCompletableFuture()
        reload.reloaded(Cause.COMMAND)
        assertFalse(pending.isDone)
        assertFalse(reload.request().toCompletableFuture().join())
        assertEquals(1, reloads)
        reload.reloaded(Cause.PLUGIN)
        assertTrue(pending.join())
        assertFalse(reload.request().toCompletableFuture().join())
        now += 6_000_000_000L
        val timeout = reload.request().toCompletableFuture()
        now += 21_000_000_000L
        reload.tick()
        assertFalse(timeout.join())
        val stopped = reload.request().toCompletableFuture()
        reload.close()
        assertFalse(stopped.join())
    }

    private fun session(send: (ByteArray) -> Unit): PaperSession {
        Files.writeString(
            Files.createDirectories(level.resolve("datapacks/demo"))
                    .resolve("pack.mcmeta"), "{}"
        )
        val catalog = PaperPackCatalog(level)
        val backend = LocalWorkspaceBackend(
            catalog.policy,
            catalog,
            level.resolve("backups"),
            "test",
            Runnable::run,
        )
        return PaperSession(
            operator,
            backend,
            { connected },
            grants::contains,
            send,
            audit::add,
            reload::request,
        )
    }

}
