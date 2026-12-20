package top.likoslupus.databench.application.remote

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.protocol.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class RemoteWorkspacePort(
    private val send: (ByteArray) -> Unit,
) : WorkspacePort {

    private val pending = ConcurrentHashMap<Long, CompletableFuture<RemoteResponse>>()
    private val incoming = FrameCodec.Assembler()
    private var highest = 0L
    private var session = 0L
    private var closed = false
    private var handshake: CompletionStage<Set<RemoteCapability>>? = null

    @Volatile
    var capabilities: Set<RemoteCapability> = emptySet()
        private set

    @Synchronized
    fun connect(): CompletionStage<Set<RemoteCapability>> {
        if (closed) {
            val error = WorkspaceException(WorkspaceError.WorkspaceClosed())
            return CompletableFuture.failedFuture(error)
        }
        return handshake ?: exchange(RemoteRequest(Operation.HELLO)).thenApply {
            val accepted = it.checked() as RemoteResponse.Accepted
            require(
                accepted.version == WorkspaceProtocol.VERSION &&
                        RemoteCapability.READ in accepted.capabilities
            )
            capabilities = accepted.capabilities.toSet()
            capabilities
        }.also { handshake = it }
    }

    @Synchronized
    fun receive(frame: ByteArray) {
        if (closed) return
        val id = FrameCodec.requestId(frame) ?: return
        val result = pending[id] ?: return
        try {
            val transfer = incoming.receive(frame) ?: return
            val response = WorkspaceCodec.response(transfer.payload)
            if (session == 0L && response is RemoteResponse.Accepted) {
                require(transfer.session != 0L && id == 1L)
                session = transfer.session
            } else require(transfer.session == session)
            result.complete(response)
        } catch (e: Exception) {
            result.completeExceptionally(WorkspaceException(WorkspaceError.Io("Invalid response")))
        }
    }

    @Synchronized
    private fun exchange(request: RemoteRequest): CompletionStage<RemoteResponse> {
        if (closed) {
            val error = WorkspaceException(WorkspaceError.WorkspaceClosed())
            return CompletableFuture.failedFuture(error)
        }
        if (pending.size >= WorkspaceProtocol.MAX_PENDING) {
            return CompletableFuture.completedFuture(RemoteResponse.Failure(RemoteError.RATE_LIMIT))
        }
        val id = ++highest
        val future = CompletableFuture<RemoteResponse>()
        pending[id] = future
        future.orTimeout(30, TimeUnit.SECONDS).whenComplete { _, _ -> pending.remove(id) }
        try {
            FrameCodec.frames(id, session, WorkspaceCodec.request(request)).forEach(send)
        } catch (e: Exception) {
            if (e is ProtocolException) future.complete(RemoteResponse.Failure(e.reason))
            else future.completeExceptionally(e)
        }
        return future
    }

    private fun call(request: RemoteRequest): CompletionStage<RemoteResponse> =
        connect().thenCompose { granted ->
            if (request.operation.required in granted) exchange(request)
            else CompletableFuture.completedFuture(RemoteResponse.Failure(RemoteError.PERMISSION))
        }

    override fun listRoot() =
        listEntries(null)

    override fun list(path: WorkspacePath) =
        listEntries(path)

    private fun listEntries(path: WorkspacePath?): CompletionStage<List<FileEntry>> =
        call(
            RemoteRequest(if (path == null) Operation.ROOT else Operation.LIST, path)
        ).thenApply { result ->
            val entries = (result.checked() as RemoteResponse.Listing).entries
            require(entries.all { it.path.parent() == path })
            entries
        }

    override fun read(path: WorkspacePath): CompletionStage<FileContent> =
        call(RemoteRequest(Operation.READ, path)).thenApply {
            val file = (it.checked() as RemoteResponse.Content).file
            require(file.path == path && file.stamp is FileStamp.Present)
            file
        }

    override fun write(path: WorkspacePath, content: ByteArray, expected: FileStamp) =
        upload(Operation.WRITE, path, content, expected)

    override fun create(path: WorkspacePath, content: ByteArray) =
        upload(Operation.CREATE, path, content)

    override fun createPack(packId: PackId, metadata: ByteArray) =
        upload(Operation.CREATE_PACK, WorkspacePath.packRoot(packId), metadata)

    override fun delete(path: WorkspacePath, expected: FileStamp) =
        change(RemoteRequest(Operation.DELETE, path, expected = expected))

    override fun rename(source: WorkspacePath, target: WorkspacePath, expected: FileStamp) =
        change(RemoteRequest(Operation.RENAME, source, target, expected))

    fun reload(): CompletionStage<Boolean> =
        call(RemoteRequest(Operation.RELOAD)).thenApply {
            (it.checked() as RemoteResponse.Reloaded).success
        }

    private fun upload(
        operation: Operation,
        path: WorkspacePath,
        bytes: ByteArray,
        expected: FileStamp? = null,
    ): CompletionStage<WriteResult> {
        if (bytes.size > WorkspaceProtocol.MAX_FILE) {
            return CompletableFuture.completedFuture(
                WriteResult.Failure(RemoteError.TOO_LARGE.workspaceError())
            )
        }
        val text = try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            return CompletableFuture.completedFuture(
                WriteResult.Failure(WorkspaceError.InvalidUtf8())
            )
        }
        return change(RemoteRequest(operation, path, expected = expected, text = text))
    }

    private fun change(request: RemoteRequest): CompletionStage<WriteResult> =
        call(request).thenApply { result ->
            when (result) {
                is RemoteResponse.Changed -> WriteResult.Success(result.stamp)
                is RemoteResponse.Failure -> if (result.reason == RemoteError.CONFLICT) {
                    WriteResult.Conflict(result.current ?: FileStamp.Absent)
                } else WriteResult.Failure(result.reason.workspaceError())

                else -> WriteResult.Failure(WorkspaceError.Io("Unexpected response"))
            }
        }

    @Synchronized
    override fun close() {
        closed = true
        capabilities = emptySet()
        incoming.clear()
        pending.values.toList().forEach {
            it.completeExceptionally(WorkspaceException(WorkspaceError.WorkspaceClosed()))
        }
        pending.clear()
    }

}

private fun RemoteResponse.checked(): RemoteResponse {
    if (this is RemoteResponse.Failure) throw WorkspaceException(reason.workspaceError())
    return this
}

private fun RemoteError.workspaceError(): WorkspaceError =
    when (this) {
        RemoteError.PERMISSION -> WorkspaceError.PermissionDenied()
        RemoteError.PATH -> WorkspaceError.PathRejected("Invalid workspace path")
        RemoteError.READ_ONLY -> WorkspaceError.ReadOnly()
        RemoteError.TOO_LARGE -> WorkspaceError.TooLarge(WorkspaceProtocol.MAX_FILE.toLong())
        RemoteError.CONFLICT -> WorkspaceError.Conflict()
        RemoteError.NOT_FOUND -> WorkspaceError.NotFound()
        RemoteError.ALREADY_EXISTS -> WorkspaceError.AlreadyExists()
        RemoteError.NOT_FILE -> WorkspaceError.NotAFile()
        RemoteError.NOT_DIRECTORY -> WorkspaceError.NotADirectory()
        RemoteError.UTF8 -> WorkspaceError.InvalidUtf8()
        RemoteError.DISK_FULL -> WorkspaceError.InsufficientSpace()
        RemoteError.CLOSED -> WorkspaceError.WorkspaceClosed()
        else -> WorkspaceError.Io(name)
    }
