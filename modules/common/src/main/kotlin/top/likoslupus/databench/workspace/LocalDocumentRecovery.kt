package top.likoslupus.databench.workspace

import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspaceException
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.workbench.DocumentRecovery
import top.likoslupus.databench.presentation.workbench.RecoveryDraft
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.*
import java.util.concurrent.*

class LocalDocumentRecovery(gameDirectory: Path, workspaceRoot: Path) : DocumentRecovery {

    private val base = gameDirectory.toAbsolutePath().normalize()
    private val workspace =
        digest(workspaceRoot.toAbsolutePath().normalize().toString().toByteArray())
    private val pending = mutableMapOf<WorkspacePath, Pending>()
    private var closed = false

    private class Pending(var draft: RecoveryDraft?) {

        val result = CompletableFuture<Unit>()

    }

    @Synchronized
    override fun read(path: WorkspacePath): CompletionStage<RecoveryDraft?> {
        if (closed)
            return CompletableFuture.failedFuture(IllegalStateException("Recovery store closed"))
        return submit {
            val source = file(path, false) ?: return@submit null
            if (Files.notExists(source, NOFOLLOW_LINKS)) return@submit null
            require(Files.isRegularFile(source, NOFOLLOW_LINKS))
            val bytes = Files.newInputStream(source, NOFOLLOW_LINKS).use {
                it.readNBytes(MAX_BYTES + MAX_HEADER + 1)
            }
            val end = bytes.indexOf('\n'.code.toByte())
            require(end in 1 until MAX_HEADER && bytes.size - end - 1 <= MAX_BYTES)
            val fields = bytes.decodeToString(0, end, throwOnInvalidSequence = true).split('\t')
            require(fields.size == 6 && fields[0] == VERSION && fields[5] == path.toString())
            val stamp = if (fields[1] == "-") FileStamp.Absent
            else FileStamp.Present(fields[1].toLong(), fields[2].toLong(), fields[3])
            require(fields[4] == digest(bytes, end + 1)) { "Incomplete recovery draft" }
            RecoveryDraft(stamp, bytes.decodeToString(end + 1, throwOnInvalidSequence = true))
        }
    }

    @Synchronized
    override fun update(path: WorkspacePath, draft: RecoveryDraft?): CompletionStage<Unit> {
        if (closed)
            return CompletableFuture.failedFuture(IllegalStateException("Recovery store closed"))
        val count = pending.entries.sumOf { (key, value) ->
            if (key == path) 0 else value.draft?.text?.length ?: 0
        }
        val length = draft?.text?.length ?: 0
        if (length > MAX_BYTES || count + length > MAX_QUEUED_CHARS) {
            return CompletableFuture.failedFuture(IOException("Recovery buffer limit exceeded"))
        }
        pending[path]?.let {
            it.draft = draft
            return it.result
        }
        val job = Pending(draft)
        pending[path] = job
        submit {
            val current = synchronized(this) { pending.remove(path)!!.draft }
            persist(path, current)
        }.whenComplete { _, error ->
            synchronized(this) { pending.remove(path, job) }
            if (error == null) {
                job.result.complete(Unit)
            } else {
                job.result.completeExceptionally(error)
            }
        }
        return job.result
    }

    private fun persist(path: WorkspacePath, draft: RecoveryDraft?) {
        val target = file(path, draft != null) ?: return
        require(!Files.isSymbolicLink(target))
        if (draft == null) {
            Files.deleteIfExists(target)
            return
        }
        val bytes = draft.text.encodeToByteArray(throwOnInvalidSequence = true)
        require(bytes.size <= MAX_BYTES)
        val stamp = when (val base = draft.stamp) {
            FileStamp.Absent -> "-\t-\t-"
            is FileStamp.Present -> "${base.size}\t${base.modifiedAtMillis}\t${base.sha256}"
        }
        val header = "$VERSION\t$stamp\t${digest(bytes)}\t$path\n".toByteArray()
        require(header.size <= MAX_HEADER)
        val result = AtomicFileWriter().write(target, header + bytes, replace = true)
        if (result is AtomicWriteOutcome.Failure) throw WorkspaceException(result.error)
    }

    private fun file(path: WorkspacePath, create: Boolean): Path? {
        var directory = base
        for (part in listOf("databench", "recovery", workspace)) {
            directory = directory.resolve(part)
            if (Files.notExists(directory, NOFOLLOW_LINKS)) {
                if (!create) return null
                Files.createDirectory(directory)
            }
            require(Files.isDirectory(directory, NOFOLLOW_LINKS))
        }
        return directory.resolve(digest(path.toString().toByteArray()) + ".draft")
    }

    @Synchronized
    override fun close() {
        closed = true
    }

    private companion object {

        const val VERSION = "DBD1"
        const val MAX_BYTES = 8 * 1024 * 1024
        const val MAX_HEADER = 8192
        const val MAX_QUEUED_CHARS = 16 * 1024 * 1024

        // Serialize a closing world's last draft before an immediate reopen of the same path.
        val worker = ThreadPoolExecutor(
            1,
            1,
            1,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(64),
            Thread.ofPlatform().name("DataBench-Recovery").daemon(false).factory(),
        ).apply { allowCoreThreadTimeOut(true) }

        fun <T> submit(action: () -> T): CompletableFuture<T> =
            try {
                CompletableFuture.supplyAsync(action, worker)
            } catch (error: RejectedExecutionException) {
                CompletableFuture.failedFuture(error)
            }

        fun digest(bytes: ByteArray, start: Int = 0): String {
            val hash = MessageDigest.getInstance("SHA-256")
            hash.update(bytes, start, bytes.size - start)
            return HexFormat.of().formatHex(hash.digest())
        }

    }

}
