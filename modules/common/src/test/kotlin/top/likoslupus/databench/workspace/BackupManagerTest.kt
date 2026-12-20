package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.io.InterruptedIOException
import java.nio.file.Files
import java.nio.file.Path

class BackupManagerTest {

    @TempDir
    lateinit var root: Path

    private val packId = PackId.parse("example")!!
    private val path = WorkspacePath.parse(packId, "data/example/function/tick.mcfunction")!!

    @Test
    fun keepsOnlyRetentionCopiesAndRestoresLatest() {
        val target = root.resolve("tick.mcfunction")
        val backupsRoot = root.resolve("backups")
        val manager = BackupManager(backupsRoot, retention = 3)

        repeat(6) { index ->
            Files.writeString(target, "version-$index")
            assertNull(manager.backup("ws", path, target))
        }

        val backupDir = backupsRoot.resolve("ws/example/data/example/function/tick.mcfunction")
        val backups = Files.list(backupDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".bak") }.toList()
        }
        assertEquals(3, backups.size)

        val latest = manager.latestBackup("ws", path)
        assertNotNull(latest)
        Files.writeString(target, "damaged")
        assertNull(manager.restoreLatest("ws", path, target))
        assertEquals("version-5", Files.readString(target))
        Files.delete(target)
        assertNull(manager.restoreLatest("ws", path, target))
        assertEquals("version-5", Files.readString(target))
    }

    @Test
    fun interruptedBackupDoesNotReplaceTheLastRecoverableVersion() {
        val target = Files.writeString(root.resolve("tick.mcfunction"), "say 原文\r\n")
        val directory = root.resolve("backups")
        val manager = BackupManager(directory)
        assertNull(manager.backup("ws", path, target))
        val intact = manager.latestBackup("ws", path)
        Files.writeString(target, "next version")
        val failing = BackupManager(directory, operations = interruptedCopy())
        assertInstanceOf(WorkspaceError.Io::class.java, failing.backup("ws", path, target))
        assertEquals(intact, manager.latestBackup("ws", path))
        assertNull(manager.restoreLatest("ws", path, target))
        assertEquals("say 原文\r\n", Files.readString(target))
        assertEquals(listOf(intact), Files.list(requireNotNull(intact).parent).use { it.toList() })
    }

    @Test
    fun interruptedRestorePreservesBothTheWorkingFileAndTheBackup() {
        val target = Files.writeString(root.resolve("tick.mcfunction"), "backup")
        val directory = root.resolve("backups")
        val manager = BackupManager(directory)
        assertNull(manager.backup("ws", path, target))
        Files.writeString(target, "working copy")
        val failing = BackupManager(directory, operations = interruptedCopy())
        assertInstanceOf(WorkspaceError.Io::class.java, failing.restoreLatest("ws", path, target))
        assertEquals("working copy", Files.readString(target))
        assertEquals("backup", Files.readString(requireNotNull(manager.latestBackup("ws", path))))
    }

    private fun interruptedCopy(): FileOperations =
        object : FileOperations by NioFileOperations() {
            override fun copy(source: Path, target: Path) {
                Files.write(target, Files.newInputStream(source).use { it.readNBytes(2) })
                throw InterruptedIOException("Interrupted after two bytes")
            }
        }

    @Test
    fun backupFailureIsReported() {
        val target = root.resolve("tick.mcfunction")
        Files.writeString(target, "version")
        val blockedRoot = root.resolve("blocked")
        Files.writeString(blockedRoot, "not a directory")
        val manager = BackupManager(blockedRoot)

        val error = manager.backup("ws", path, target)
        assertNotNull(error)
    }

    @Test
    fun missingBackupReturnsClearError() {
        val manager = BackupManager(root.resolve("backups"))
        val error = manager.restoreLatest("ws", path, root.resolve("missing"))
        assertNotNull(error)
    }

}
