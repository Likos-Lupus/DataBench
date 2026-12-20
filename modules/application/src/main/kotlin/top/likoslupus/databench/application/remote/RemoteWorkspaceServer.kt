package top.likoslupus.databench.application.remote

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.protocol.*
import java.time.Instant
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage

data class RemoteAudit(
    val operator: UUID,
    val request: Long,
    val operation: Operation,
    val path: WorkspacePath?,
    val target: WorkspacePath?,
    val result: String,
    val time: Instant = Instant.now(),
)

class RemoteWorkspaceServer(
    private val port: WorkspacePort,
    private val operator: UUID,
    private val capabilities: (UUID) -> Set<RemoteCapability>,
    private val audit: (RemoteAudit) -> Unit,
    private val reload: (() -> CompletionStage<Boolean>)? = null,
) : AutoCloseable {

    private var session = 0L
    private var highest = 0L
    @Volatile
    private var closed = false
    private val incoming = FrameCodec.Assembler()
    private var window = System.nanoTime()
    private var packets = 0
    private var requests = 0
    private var pending = 0

    @Synchronized
    fun receive(sender: UUID, frame: ByteArray, send: (ByteArray) -> Unit) {
        if (closed || sender != operator) return
        val now = System.nanoTime()
        if (now - window >= 1_000_000_000L) {
            window = now
            packets = 0
            requests = 0
        }
        val id = FrameCodec.requestId(frame) ?: return
        fun reject(error: RemoteError) =
            respond(id, RemoteResponse.Failure(error), send)
        if (++packets > 640) {
            incoming.clear()
            if (packets == 641) reject(RemoteError.RATE_LIMIT)
            return
        }
        if (highest >= id) return reject(RemoteError.REPLAY)
        val allowed = runCatching { capabilities(sender) }.getOrElse { emptySet() }
        if (RemoteCapability.READ !in allowed) {
            incoming.clear()
            return reject(RemoteError.PERMISSION)
        }
        val transfer = try {
            incoming.receive(frame) ?: return
        } catch (e: Exception) {
            return reject((e as? ProtocolException)?.reason ?: RemoteError.MALFORMED)
        }
        if (transfer.session != session) return reject(RemoteError.SESSION)
        highest = id
        if (++requests > 128 || pending >= WorkspaceProtocol.MAX_PENDING)
            return reject(RemoteError.RATE_LIMIT)
        val request = try {
            WorkspaceCodec.request(transfer.payload)
        } catch (e: Exception) {
            return reject((e as? ProtocolException)?.reason ?: RemoteError.MALFORMED)
        }
        val access = if (reload == null) allowed - RemoteCapability.RELOAD else allowed
        if (request.operation == Operation.HELLO) {
            if (session != 0L) return reject(RemoteError.SESSION)
            if (WorkspaceProtocol.VERSION !in request.minimumVersion..request.maximumVersion) {
                return reject(RemoteError.UNSUPPORTED)
            }
            session = UUID.randomUUID().mostSignificantBits
            respond(id, RemoteResponse.Accepted(access), send)
            return
        }
        if (session == 0L) return reject(RemoteError.SESSION)
        val operation = request.operation
        val audited = operation.required != RemoteCapability.READ
        fun record(result: String) {
            if (audited)
                audit(RemoteAudit(operator, id, operation, request.path, request.target, result))
        }
        if (operation.required !in access) {
            record(RemoteError.PERMISSION.name)
            return reject(RemoteError.PERMISSION)
        }
        if (!valid(request)) {
            record(RemoteError.PATH.name)
            return reject(RemoteError.PATH)
        }
        record("START")
        pending++
        val stage = try {
            dispatch(request, RemoteCapability.WRITE in access)
        } catch (e: Exception) {
            CompletableFuture.failedFuture(e)
        }
        stage.whenComplete { response, error ->
            val result = response ?: RemoteResponse.Failure(remoteError(error))
            val status = when {
                result is RemoteResponse.Failure -> result.reason.name
                result is RemoteResponse.Reloaded && !result.success -> "RELOAD_FAILED"
                else -> "OK"
            }
            synchronized(this) {
                pending--
                record(status)
                if (!closed) respond(id, result, send)
            }
        }
    }

    private fun valid(request: RemoteRequest): Boolean {
        if (request.operation == Operation.READ_BATCH) {
            return request.reads.all { WorkspacePathRules.isEditableTextFile(it.path) }
        }
        val path = request.path ?: return request.operation == Operation.ROOT ||
                request.operation == Operation.RELOAD
        return when (request.operation) {
            Operation.LIST -> true
            Operation.READ, Operation.WRITE -> WorkspacePathRules.isEditableTextFile(path)
            Operation.CREATE -> WorkspacePathRules.validateNewFile(path) == null
            Operation.CREATE_PACK ->
                path.isPackRoot && Regex("[a-z0-9_.-]+").matches(path.packId.value)

            Operation.DELETE ->
                WorkspacePathRules.isEditableTextFile(path) &&
                        WorkspacePathRules.validateDelete(path) == null

            Operation.RENAME -> {
                val target = request.target ?: return false
                path.packId == target.packId
                        && WorkspacePathRules.isEditableTextFile(path)
                        && WorkspacePathRules.validateRename(path) == null
                        && WorkspacePathRules.validateNewFile(target) == null
            }

            else -> false
        }
    }

    private fun dispatch(
        request: RemoteRequest,
        writable: Boolean,
    ): CompletionStage<RemoteResponse> {
        val path = request.path
        val result: CompletionStage<WriteResult> = when (request.operation) {
            Operation.ROOT, Operation.LIST -> {
                val stage = if (path == null) port.listRoot() else port.list(path)
                return stage.thenApply { entries ->
                    RemoteResponse.Listing(entries.map {
                        it.copy(
                            readOnly = it.readOnly || !writable,
                            metadataError = it.metadataError?.let { "Invalid metadata" },
                        )
                    })
                }
            }

            Operation.READ_BATCH -> return readBatch(request.reads, writable)

            Operation.READ -> return port.read(requireNotNull(path)).thenApply {
                RemoteResponse.Content(it.copy(readOnly = it.readOnly || !writable))
            }

            Operation.CREATE_PACK ->
                port.createPack(
                    requireNotNull(path).packId,
                    requireNotNull(request.text).toByteArray()
                )

            Operation.CREATE ->
                port.create(requireNotNull(path), requireNotNull(request.text).toByteArray())

            Operation.WRITE -> port.write(
                requireNotNull(path),
                requireNotNull(request.text).toByteArray(),
                requireNotNull(request.expected),
            )

            Operation.DELETE -> port.delete(requireNotNull(path), requireNotNull(request.expected))
            Operation.RENAME ->
                port.rename(
                    requireNotNull(path),
                    requireNotNull(request.target),
                    requireNotNull(request.expected),
                )

            Operation.RELOAD ->
                return requireNotNull(reload).invoke().thenApply { RemoteResponse.Reloaded(it) }

            Operation.HELLO -> error("Unexpected handshake")
        }
        return result.thenApply {
            when (it) {
                is WriteResult.Success -> RemoteResponse.Changed(it.stamp)
                is WriteResult.Conflict -> RemoteResponse.Failure(RemoteError.CONFLICT, it.current)
                is WriteResult.Failure -> RemoteResponse.Failure(it.error.remote())
            }
        }
    }

    private fun readBatch(
        targets: List<ReadTarget>,
        writable: Boolean
    ): CompletionStage<RemoteResponse> {
        val results = ArrayList<ReadResult>(targets.size)
        var remaining = WorkspaceProtocol.BATCH_BYTES.toLong()
        var stage: CompletionStage<Unit> = CompletableFuture.completedFuture(Unit)
        for ((path, known) in targets) {
            stage = stage.thenCompose {
                if (closed || remaining <= 0) {
                    val reason = if (closed) RemoteError.CLOSED else RemoteError.TOO_LARGE
                    results += ReadResult.Failed(path, reason)
                    return@thenCompose CompletableFuture.completedFuture(Unit)
                }
                port.read(path).handle { file, error ->
                    val stamp = file?.stamp as? FileStamp.Present
                    results += when {
                        error != null -> ReadResult.Failed(path, remoteError(error))
                        stamp == null || file.path != path ->
                            ReadResult.Failed(path, RemoteError.IO)

                        stamp == known -> ReadResult.Unchanged(path)
                        else -> ReadResult.Changed(file.copy(readOnly = file.readOnly || !writable))
                    }
                    if (stamp != null) remaining -= stamp.size
                }
            }
        }
        return stage.thenApply { RemoteResponse.Batch(results) }
    }

    private fun respond(id: Long, value: RemoteResponse, send: (ByteArray) -> Unit) {
        val bytes = try {
            WorkspaceCodec.response(value)
        } catch (e: Exception) {
            WorkspaceCodec.response(
                RemoteResponse.Failure((e as? ProtocolException)?.reason ?: RemoteError.IO)
            )
        }
        FrameCodec.frames(id, session, bytes).forEach(send)
    }

    @Synchronized
    override fun close() {
        closed = true
        incoming.clear()
    }

}

private fun remoteError(error: Throwable): RemoteError {
    val cause = if (error is CompletionException) error.cause else error
    return (cause as? WorkspaceException)?.error?.remote() ?: RemoteError.IO
}

private fun WorkspaceError.remote(): RemoteError =
    when (this) {
        is WorkspaceError.PermissionDenied -> RemoteError.PERMISSION
        is WorkspaceError.PathRejected -> RemoteError.PATH
        is WorkspaceError.ReadOnly -> RemoteError.READ_ONLY
        is WorkspaceError.TooLarge -> RemoteError.TOO_LARGE
        is WorkspaceError.Conflict -> RemoteError.CONFLICT
        is WorkspaceError.NotFound -> RemoteError.NOT_FOUND
        is WorkspaceError.AlreadyExists -> RemoteError.ALREADY_EXISTS
        is WorkspaceError.NotAFile -> RemoteError.NOT_FILE
        is WorkspaceError.NotADirectory -> RemoteError.NOT_DIRECTORY
        is WorkspaceError.InvalidUtf8 -> RemoteError.UTF8
        is WorkspaceError.InsufficientSpace -> RemoteError.DISK_FULL
        is WorkspaceError.WorkspaceClosed -> RemoteError.CLOSED
        is WorkspaceError.Io -> RemoteError.IO
    }
