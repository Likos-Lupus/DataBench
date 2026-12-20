package top.likoslupus.databench.application.port

import top.likoslupus.databench.core.workspace.model.*
import java.util.concurrent.CompletionStage

interface BatchWorkspaceReader {

    val maxBatchFiles: Int
    val maxBatchBytes: Int

    /** A successful null result means the supplied file stamp still matches. */
    fun readBatch(
        targets: Map<WorkspacePath, FileStamp.Present?>,
    ): CompletionStage<Map<WorkspacePath, Result<FileContent?>>>

}

interface WorkspacePort : AutoCloseable {

    fun listRoot(): CompletionStage<List<FileEntry>>

    fun list(path: WorkspacePath): CompletionStage<List<FileEntry>>

    fun read(path: WorkspacePath): CompletionStage<FileContent>

    fun write(
        path: WorkspacePath,
        content: ByteArray,
        expected: FileStamp,
    ): CompletionStage<WriteResult>

    fun create(
        path: WorkspacePath,
        content: ByteArray,
    ): CompletionStage<WriteResult>

    fun createPack(
        packId: PackId,
        metadata: ByteArray,
    ): CompletionStage<WriteResult>

    fun delete(
        path: WorkspacePath,
        expected: FileStamp,
    ): CompletionStage<WriteResult>

    fun rename(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: FileStamp,
    ): CompletionStage<WriteResult>

    override fun close()

}
