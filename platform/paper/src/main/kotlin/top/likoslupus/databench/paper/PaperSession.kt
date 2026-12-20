package top.likoslupus.databench.paper

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.remote.RemoteAudit
import top.likoslupus.databench.application.remote.RemoteWorkspaceServer
import top.likoslupus.databench.protocol.RemoteCapability
import top.likoslupus.databench.protocol.WorkspaceProtocol
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CompletionStage

internal class PaperSession(
    operator: UUID,
    port: WorkspacePort,
    private val connected: () -> Boolean,
    private val allowed: (String) -> Boolean,
    private val send: (ByteArray) -> Unit,
    audit: (RemoteAudit) -> Unit,
    reload: () -> CompletionStage<Boolean>,
) : AutoCloseable {

    private data class Reply(val frame: ByteArray, val requiresRead: Boolean)

    private val outgoing = ArrayBlockingQueue<Reply>(1024)
    private var granted = emptySet<RemoteCapability>()
    private val server = RemoteWorkspaceServer(port, operator, { granted }, audit, reload)

    @Volatile
    private var closed = false

    private fun permissions(): Set<RemoteCapability> =
        buildSet {
            if (allowed("databench.read")) {
                add(RemoteCapability.READ)
                if (allowed("databench.write")) add(RemoteCapability.WRITE)
                if (allowed("databench.reload")) add(RemoteCapability.RELOAD)
            }
        }

    fun receive(sender: UUID, frame: ByteArray) {
        if (closed || !connected() || frame.size > WorkspaceProtocol.MAX_FRAME) return
        granted = permissions()
        val requiresRead = RemoteCapability.READ in granted
        server.receive(sender, frame) { response ->
            if (!closed && !outgoing.offer(Reply(response, requiresRead))) closed = true
        }
    }

    fun flush(): Boolean {
        if (closed || !connected()) return false
        val canRead = allowed("databench.read")
        repeat(32) {
            val next = outgoing.poll() ?: return true
            if (canRead || !next.requiresRead) send(next.frame)
        }
        return true
    }

    override fun close() {
        closed = true
        server.close()
        outgoing.clear()
    }

}
