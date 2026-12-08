package top.likoslupus.databench.core.workspace.model

import java.io.IOException
import java.nio.file.*

enum class EntryKind {

    FILE,
    DIRECTORY,

}

enum class PackKind {

    DIRECTORY,
    ZIP,

}

sealed interface FileStamp {

    data object Absent : FileStamp

    data class Present(
        val size: Long,
        val modifiedAtMillis: Long,
        val sha256: String,
    ) : FileStamp

}

data class FileEntry(
    val path: WorkspacePath,
    val name: String,
    val kind: EntryKind,
    val packKind: PackKind? = null,
    val readOnly: Boolean = false,
    val size: Long = 0L,
    val lastModifiedMillis: Long = 0L,
    val description: String? = null,
    val compatible: Boolean = true,
    val metadataError: String? = null,
    val supportedFormats: PackFormatRange? = null,
    val enabled: Boolean? = null,
) {

    val isDirectory: Boolean
        get() = kind == EntryKind.DIRECTORY

    val isZip: Boolean
        get() = packKind == PackKind.ZIP

}

data class FileContent(
    val path: WorkspacePath,
    val text: String,
    val stamp: FileStamp,
    val readOnly: Boolean,
) {

    val size: Long
        get() = text.toByteArray(Charsets.UTF_8).size.toLong()

}

sealed interface WriteResult {

    data class Success(val stamp: FileStamp) : WriteResult

    data class Conflict(val current: FileStamp) : WriteResult

    data class Failure(val error: WorkspaceError) : WriteResult

}

sealed interface WorkspaceError {

    val detail: String?

    data class PathRejected(override val detail: String?) : WorkspaceError

    data class NotFound(override val detail: String? = null) : WorkspaceError

    data class AlreadyExists(override val detail: String? = null) : WorkspaceError

    data class NotAFile(override val detail: String? = null) : WorkspaceError

    data class NotADirectory(override val detail: String? = null) : WorkspaceError

    data class ReadOnly(override val detail: String? = null) : WorkspaceError

    data class TooLarge(
        val limit: Long,
        override val detail: String? = null,
    ) : WorkspaceError

    data class InvalidUtf8(override val detail: String? = null) : WorkspaceError

    data class PermissionDenied(override val detail: String? = null) : WorkspaceError

    data class InsufficientSpace(override val detail: String? = null) : WorkspaceError

    data class Conflict(override val detail: String? = null) : WorkspaceError

    data class WorkspaceClosed(override val detail: String? = null) : WorkspaceError

    data class Io(override val detail: String? = null) : WorkspaceError

}

class WorkspaceException(
    val error: WorkspaceError,
) : RuntimeException(error.detail)

fun Throwable.asWorkspaceError(): WorkspaceError = when (this) {
    is WorkspaceException -> error
    is AccessDeniedException -> WorkspaceError.PermissionDenied(message)
    is NoSuchFileException -> WorkspaceError.NotFound(message)
    is FileAlreadyExistsException -> WorkspaceError.AlreadyExists(message)
    is NotDirectoryException -> WorkspaceError.NotADirectory(message)
    is FileSystemException -> WorkspaceError.Io(message)
    is IOException -> WorkspaceError.Io(message)
    else -> WorkspaceError.Io(message ?: this::class.java.simpleName)
}
