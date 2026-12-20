package top.likoslupus.databench.workspace

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import java.io.IOException
import java.nio.file.*

internal sealed interface AtomicWriteOutcome {

    data object Success : AtomicWriteOutcome

    data class Failure(val error: WorkspaceError) : AtomicWriteOutcome

}

internal class AtomicFileWriter(
    private val operations: FileOperations = NioFileOperations(),
) {

    fun write(
        target: Path,
        content: ByteArray,
        replace: Boolean,
        beforeReplace: () -> WorkspaceError? = { null },
    ): AtomicWriteOutcome =
        commit(target, replace, beforeReplace) { temp ->
            operations.writeAndForce(temp, content)
        }

    fun copy(source: Path, target: Path, replace: Boolean): AtomicWriteOutcome =
        commit(target, replace, { null }) { temp ->
            operations.copy(source, temp)
            if (operations.size(temp) != operations.size(source)) {
                throw IOException("Copy size does not match the original")
            }
        }

    private fun commit(
        target: Path,
        replace: Boolean,
        beforeReplace: () -> WorkspaceError?,
        prepare: (Path) -> Unit,
    ): AtomicWriteOutcome {
        val parent = target.parent
            ?: return AtomicWriteOutcome.Failure(
                WorkspaceError.PathRejected("target has no parent: $target")
            )

        var temp: Path? = null
        try {
            temp = operations.createTempFile(parent, TEMP_PREFIX, TEMP_SUFFIX)
            prepare(temp)

            beforeReplace()?.let { error ->
                return AtomicWriteOutcome.Failure(error)
            }
            if (!replace && operations.exists(target)) {
                return AtomicWriteOutcome.Failure(WorkspaceError.AlreadyExists())
            }

            try {
                operations.move(temp, target, atomic = true, replace = replace)
            } catch (_: AtomicMoveNotSupportedException) {
                operations.move(temp, target, atomic = false, replace = replace)
            }
            temp = null
            return AtomicWriteOutcome.Success
        } catch (exception: FileAlreadyExistsException) {
            return AtomicWriteOutcome.Failure(
                WorkspaceError.AlreadyExists(exception.message)
            )
        } catch (exception: AccessDeniedException) {
            return AtomicWriteOutcome.Failure(
                WorkspaceError.PermissionDenied(exception.message)
            )
        } catch (exception: NoSuchFileException) {
            return AtomicWriteOutcome.Failure(
                WorkspaceError.NotFound(exception.message)
            )
        } catch (exception: IOException) {
            return AtomicWriteOutcome.Failure(
                WorkspaceError.Io(exception.message)
            )
        } finally {
            if (temp != null) {
                try {
                    operations.deleteIfExists(temp)
                } catch (_: Exception) {
                    // A stale temp file is harmless; the target has not been replaced.
                }
            }
        }
    }

    companion object {

        private const val TEMP_PREFIX = ".databench-"
        private const val TEMP_SUFFIX = ".tmp"

    }

}
