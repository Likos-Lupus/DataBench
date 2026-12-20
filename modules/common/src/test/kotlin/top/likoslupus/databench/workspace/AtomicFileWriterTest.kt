package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import java.nio.channels.ClosedByInterruptException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path

class AtomicFileWriterTest {

    @TempDir
    lateinit var root: Path

    private val writer = AtomicFileWriter()

    @Test
    fun replacesTargetOnlyAfterSuccessfulWrite() {
        val target = root.resolve("file.mcfunction")
        Files.writeString(target, "old")
        val outcome = writer.write(
            target = target,
            content = "new".toByteArray(),
            replace = true,
        )
        assertInstanceOf(AtomicWriteOutcome.Success::class.java, outcome)
        assertEquals("new", Files.readString(target))
        assertTrue(
            Files.list(root)
                    .use { it.noneMatch { file -> file.fileName.toString().endsWith(".tmp") } })
    }

    @Test
    fun failureBeforeReplaceLeavesTargetUntouched() {
        val target = root.resolve("file.mcfunction")
        Files.writeString(target, "old")
        val outcome = writer.write(
            target = target,
            content = "new".toByteArray(),
            replace = true,
            beforeReplace = { WorkspaceError.Conflict() },
        )
        assertInstanceOf(AtomicWriteOutcome.Failure::class.java, outcome)
        assertEquals("old", Files.readString(target))
    }

    @Test
    fun interruptedWriteRemovesThePartialTemporaryFileAndPreservesTheOriginal() {
        val target = Files.writeString(root.resolve("tick.mcfunction"), "say original")
        val operations = object : FileOperations by NioFileOperations() {
            override fun writeAndForce(path: Path, bytes: ByteArray) {
                Files.write(path, bytes.copyOf(3))
                throw ClosedByInterruptException()
            }
        }
        val outcome = AtomicFileWriter(operations).write(
            target,
            "say replacement".toByteArray(),
            replace = true,
        )
        assertInstanceOf(
            WorkspaceError.Io::class.java,
            (outcome as AtomicWriteOutcome.Failure).error
        )
        assertEquals("say original", Files.readString(target))
        assertEquals(listOf(target), Files.list(root).use { it.toList() })
    }

    @Test
    fun missingParentFailsWithoutCreatingTarget() {
        val target = root.resolve("missing/file.mcfunction")
        val outcome = writer.write(
            target = target,
            content = "new".toByteArray(),
            replace = false,
        )
        assertInstanceOf(AtomicWriteOutcome.Failure::class.java, outcome)
        assertTrue(!Files.exists(target))
    }

    @Test
    fun fallsBackWhenAtomicMoveIsUnsupported() {
        val target = root.resolve("file.mcfunction")
        Files.writeString(target, "old")
        val delegate = NioFileOperations()
        val operations = object : FileOperations by delegate {
            override fun move(source: Path, target: Path, atomic: Boolean, replace: Boolean) {
                if (atomic) {
                    throw AtomicMoveNotSupportedException(
                        source.toString(),
                        target.toString(),
                        "test"
                    )
                }
                delegate.move(source, target, atomic = false, replace = replace)
            }
        }
        val outcome = AtomicFileWriter(operations).write(
            target = target,
            content = "new".toByteArray(),
            replace = true,
        )
        assertInstanceOf(AtomicWriteOutcome.Success::class.java, outcome)
        assertEquals("new", Files.readString(target))
    }

    @Test
    fun createDoesNotReplaceExistingTarget() {
        val target = root.resolve("file.mcfunction")
        Files.writeString(target, "old")
        val outcome = writer.write(
            target = target,
            content = "new".toByteArray(),
            replace = false,
        )
        assertInstanceOf(AtomicWriteOutcome.Failure::class.java, outcome)
        assertEquals("old", Files.readString(target))
    }

}
