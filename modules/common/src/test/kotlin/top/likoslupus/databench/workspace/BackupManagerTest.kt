package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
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
        manager.restoreLatest("ws", path, target)
        assertEquals("version-5", Files.readString(target))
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
