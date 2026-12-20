package top.likoslupus.databench.protocol

import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath

object WorkspaceProtocol {

    const val VERSION = 1
    const val CHANNEL = "databench:workspace"
    const val MAX_FRAME = 24 * 1024
    const val MAX_FILE = 8 * 1024 * 1024
    const val MAX_MESSAGE = 9 * 1024 * 1024
    const val MAX_ENTRIES = 20_000
    const val MAX_PENDING = 16

}

enum class RemoteCapability(val bit: Int) {

    READ(1),
    WRITE(2),
    RELOAD(4),

}

enum class Operation(val code: Int, val required: RemoteCapability) {

    HELLO(1, RemoteCapability.READ),
    ROOT(2, RemoteCapability.READ),
    LIST(3, RemoteCapability.READ),
    READ(4, RemoteCapability.READ),
    WRITE(5, RemoteCapability.WRITE),
    CREATE(6, RemoteCapability.WRITE),
    CREATE_PACK(7, RemoteCapability.WRITE),
    DELETE(8, RemoteCapability.WRITE),
    RENAME(9, RemoteCapability.WRITE),
    RELOAD(10, RemoteCapability.RELOAD),

}

enum class RemoteError(val code: Int) {

    UNSUPPORTED(1),
    PERMISSION(2),
    PATH(3),
    READ_ONLY(4),
    TOO_LARGE(5),
    CONFLICT(6),
    NOT_FOUND(7),
    ALREADY_EXISTS(8),
    NOT_FILE(9),
    NOT_DIRECTORY(10),
    UTF8(11),
    DISK_FULL(12),
    CLOSED(13),
    IO(14),
    MALFORMED(15),
    REPLAY(16),
    RATE_LIMIT(17),
    CHECKSUM(18),
    SESSION(19),

}

data class RemoteRequest(
    val operation: Operation,
    val path: WorkspacePath? = null,
    val target: WorkspacePath? = null,
    val expected: FileStamp? = null,
    val text: String? = null,
    val minimumVersion: Int = WorkspaceProtocol.VERSION,
    val maximumVersion: Int = WorkspaceProtocol.VERSION,
)

sealed interface RemoteResponse {

    data class Accepted(
        val capabilities: Set<RemoteCapability>,
        val version: Int = WorkspaceProtocol.VERSION,
    ) : RemoteResponse

    data class Listing(val entries: List<FileEntry>) : RemoteResponse

    data class Content(val file: FileContent) : RemoteResponse

    data class Changed(val stamp: FileStamp) : RemoteResponse

    data class Reloaded(val success: Boolean) : RemoteResponse

    data class Failure(val reason: RemoteError, val current: FileStamp? = null) : RemoteResponse

}

class ProtocolException(val reason: RemoteError) : IllegalArgumentException(reason.name)
