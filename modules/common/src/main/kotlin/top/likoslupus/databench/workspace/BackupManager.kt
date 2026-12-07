package top.likoslupus.databench.workspace

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.Path
import java.time.Instant
import java.util.*
import java.util.concurrent.atomic.AtomicLong

internal class BackupManager(
    private val backupRoot: Path,
    private val retention: Int = 5,
    private val operations: FileOperations = NioFileOperations(),
) {

    private val sequence = AtomicLong(0L)

    fun backup(
        workspaceKey: String,
        path: WorkspacePath,
        target: Path,
    ): WorkspaceError? {
        if (path.fileName == null) return WorkspaceError.PathRejected("pack roots cannot be backed up")
        val directory = backupDirectory(workspaceKey, path)
        return try {
            operations.createDirectories(directory)
            val destination = directory.resolve(
                "${Instant.now().toEpochMilli().toString().padStart(13, '0')}-" +
                        "${sequence.incrementAndGet().toString().padStart(6, '0')}-" +
                        "${UUID.randomUUID()}.bak"
            )
            operations.copy(target, destination)
            if (operations.size(destination) != operations.size(target)) {
                return WorkspaceError.Io("backup size does not match the original")
            }
            cleanup(directory)
            null
        } catch (exception: AccessDeniedException) {
            WorkspaceError.PermissionDenied(exception.message)
        } catch (exception: IOException) {
            WorkspaceError.Io(exception.message)
        }
    }

    fun latestBackup(
        workspaceKey: String,
        path: WorkspacePath,
    ): Path? {
        val directory = backupDirectory(workspaceKey, path)
        return try {
            operations.list(directory)
                    .filter { it.fileName.toString().endsWith(".bak") }
                    .maxOrNull()
        } catch (_: Exception) {
            null
        }
    }

    fun restoreLatest(
        workspaceKey: String,
        path: WorkspacePath,
        target: Path,
    ): WorkspaceError? {
        val backup = latestBackup(workspaceKey, path)
            ?: return WorkspaceError.NotFound("no backup exists for $path")
        return try {
            operations.copy(backup, target)
            null
        } catch (exception: AccessDeniedException) {
            WorkspaceError.PermissionDenied(exception.message)
        } catch (exception: IOException) {
            WorkspaceError.Io(exception.message)
        }
    }

    private fun backupDirectory(workspaceKey: String, path: WorkspacePath): Path {
        var result = backupRoot.resolve(workspaceKey).resolve(path.packId.value)
        path.relative.dropLast(1).forEach { result = result.resolve(it) }
        path.fileName?.let { result = result.resolve(it) }
        return result
    }

    private fun cleanup(directory: Path) {
        try {
            val backups = operations.list(directory)
                    .filter { it.fileName.toString().endsWith(".bak") }
                    .sorted()
            if (backups.size <= retention) return
            backups.dropLast(retention).forEach { operations.deleteIfExists(it) }
        } catch (_: Exception) {
            // Retention cleanup must not turn a successful primary write into a failure.
        }
    }

}
