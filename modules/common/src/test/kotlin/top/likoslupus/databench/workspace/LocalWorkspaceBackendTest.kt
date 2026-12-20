package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.workspace.minecraft.AnalysisExecutors
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LocalWorkspaceBackendTest {

    @TempDir
    lateinit var root: Path

    private val packId = PackId.parse("example")!!
    private val packPath = WorkspacePath.packRoot(packId)
    private val packEntry = FileEntry(
        path = packPath,
        name = "example",
        kind = EntryKind.DIRECTORY,
        packKind = PackKind.DIRECTORY,
    )

    private fun backend(
        packs: List<FileEntry> = listOf(packEntry),
    ): LocalWorkspaceBackend {
        Files.createDirectories(root.resolve("example"))
        return LocalWorkspaceBackend(
            policy = PathPolicy(root),
            catalog = { packs },
            backupRoot = root.resolveSibling("databench-backups"),
            workspaceKey = "test",
            executor = { it.run() },
        )
    }

    @Test
    fun overloadAndClosingTheWorldSettlePendingOperationsWithoutWriting() {
        val executor =
            AnalysisExecutors.create("DataBench-Test-IO-", queueCapacity = 1, maxThreads = 1)
        val gate = CountDownLatch(1)
        val backend = LocalWorkspaceBackend(
            PathPolicy(root),
            { listOf(packEntry) },
            root.resolve("backups"),
            "test",
            executor,
        )
        val path = WorkspacePath.parse(packId, "data/example/function/start.mcfunction")!!
        try {
            executor.execute { gate.await(10, TimeUnit.SECONDS) }
            val queued = backend.create(path, "say hello".toByteArray())
            val rejected = backend.create(path, "say hello".toByteArray()).value()
            assertInstanceOf(WorkspaceError.Io::class.java, (rejected as WriteResult.Failure).error)
            assertThrows(ExecutionException::class.java) { backend.listRoot().value() }
            backend.close()
            executor.shutdown()
            gate.countDown()
            val result = queued.toCompletableFuture().get(5, TimeUnit.SECONDS)
            assertInstanceOf(
                WorkspaceError.WorkspaceClosed::class.java,
                (result as WriteResult.Failure).error
            )
            assertThrows(ExecutionException::class.java) { backend.listRoot().value() }
            assertFalse(Files.exists(root.resolve(path.toString())))
        } finally {
            gate.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun closingWorkspaceBeforeReplacementCancelsActiveAndQueuedSaves() {
        val path = WorkspacePath.parse(packId, "data/example/function/start.mcfunction")!!
        val target = root.resolve(path.toString())
        Files.createDirectories(target.parent)
        Files.writeString(target, "say original")
        val executor =
            AnalysisExecutors.create("DataBench-Test-Save-", queueCapacity = 1, maxThreads = 1)
        val written = CountDownLatch(1)
        val release = CountDownLatch(1)
        val nio = NioFileOperations()
        val operations = object : FileOperations by nio {
            override fun writeAndForce(path: Path, bytes: ByteArray) {
                nio.writeAndForce(path, bytes)
                written.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
        }
        val backend = LocalWorkspaceBackend(
            PathPolicy(root),
            { listOf(packEntry) },
            root.resolve("backups"),
            "test",
            executor,
            operations,
        )
        try {
            val stamp = backend.read(path).toCompletableFuture().get(5, TimeUnit.SECONDS).stamp
            val active = backend.write(path, "say active".toByteArray(), stamp)
            assertTrue(written.await(5, TimeUnit.SECONDS))
            val queued = backend.write(path, "say queued".toByteArray(), stamp)
            assertFalse(queued.toCompletableFuture().isDone)
            backend.close()
            executor.shutdown()
            release.countDown()
            for (save in listOf(active, queued)) {
                val result =
                    save.toCompletableFuture().get(5, TimeUnit.SECONDS) as WriteResult.Failure
                assertInstanceOf(WorkspaceError.WorkspaceClosed::class.java, result.error)
            }
            assertEquals("say original", Files.readString(target))
            assertEquals(listOf(target), Files.list(target.parent).use { it.toList() })
            val backup = BackupManager(root.resolve("backups")).latestBackup("test", path)
            assertEquals("say original", Files.readString(requireNotNull(backup)))
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun listsPacksAndReadsWritesFiles() {
        val backend = backend()
        assertEquals(1, backend.listRoot().value().size)

        val path = WorkspacePath.parse(packId, "data/example/function/tick.mcfunction")!!
        val created = backend.create(path, "say hello".toByteArray()).value()
        assertInstanceOf(WriteResult.Success::class.java, created)

        val content = backend.read(path).value()
        assertEquals("say hello", content.text)
        assertEquals(FileStamp.Present::class.java, content.stamp.javaClass)

        val updated = backend.write(path, "say goodbye".toByteArray(), content.stamp).value()
        assertInstanceOf(WriteResult.Success::class.java, updated)
        assertEquals("say goodbye", backend.read(path).value().text)
        assertTrue(Files.exists(root.resolve("example/data/example/function/tick.mcfunction")))
    }

    @Test
    fun createsDataPackWithMetadata() {
        val backend = backend()
        val id = PackId.parse("new_pack")!!
        val metadata = /* language=JSON */
            """{"pack":{"description":"Test","min_format":[101,1],"max_format":[101,1]}}"""
                    .toByteArray()

        val result = backend.createPack(id, metadata).value()

        assertInstanceOf(WriteResult.Success::class.java, result)
        assertEquals(
            String(metadata),
            Files.readString(root.resolve("new_pack/pack.mcmeta")),
        )
        assertInstanceOf(
            WriteResult.Conflict::class.java,
            backend.createPack(id, metadata).value(),
        )
    }

    @Test
    fun rejectsStaleStampsWithoutChangingTheFile() {
        val backend = backend()
        val path = WorkspacePath.parse(packId, "data/example/function/tick.mcfunction")!!
        backend.create(path, "old".toByteArray()).value()
        val opened = backend.read(path).value()

        Files.writeString(root.resolve("example/data/example/function/tick.mcfunction"), "external")
        val result = backend.write(path, "local".toByteArray(), opened.stamp).value()
        assertInstanceOf(WriteResult.Conflict::class.java, result)
        assertEquals(
            "external",
            Files.readString(root.resolve("example/data/example/function/tick.mcfunction")),
        )
    }

    @Test
    fun rejectsOversizedAndInvalidUtf8Files() {
        val backend = backend()
        val oversized = root.resolve("example/data/example/function/big.mcfunction")
        Files.createDirectories(oversized.parent)
        Files.write(oversized, ByteArray((LocalWorkspaceBackend.MAX_FILE_SIZE + 1).toInt()))

        val oversizedPath = WorkspacePath.parse(packId, "data/example/function/big.mcfunction")!!
        assertThrows(ExecutionException::class.java) {
            backend.read(oversizedPath).value()
        }

        val invalid = root.resolve("example/data/example/function/bad.mcfunction")
        Files.write(invalid, byteArrayOf(0xC3.toByte(), 0x28))
        val invalidPath = WorkspacePath.parse(packId, "data/example/function/bad.mcfunction")!!
        assertThrows(ExecutionException::class.java) {
            backend.read(invalidPath).value()
        }
    }

    @Test
    fun zipPacksAreReadableButReadOnly() {
        val zip = root.resolve("pack.zip")
        ZipOutputStream(Files.newOutputStream(zip)).use { output ->
            output.putNextEntry(ZipEntry("pack.mcmeta"))
            output.write("""{"pack":{"pack_format":101,"description":"test"}}""".toByteArray())
            output.closeEntry()
            output.putNextEntry(ZipEntry("data/example/function/z.mcfunction"))
            output.write("say z".toByteArray())
            output.closeEntry()
        }
        val zipPack = FileEntry(
            path = WorkspacePath.packRoot(PackId.parse("pack.zip")!!),
            name = "pack.zip",
            kind = EntryKind.DIRECTORY,
            packKind = PackKind.ZIP,
            readOnly = true,
        )
        val backend = backend(listOf(zipPack))
        val zipRoot = zipPack.path
        val entries = backend.list(zipRoot).value()
        assertTrue(entries.any { it.name == "pack.mcmeta" })
        val file = WorkspacePath.parse(zipRoot.packId, "data/example/function/z.mcfunction")!!
        assertEquals("say z", backend.read(file).value().text)

        val result = backend.write(file, "nope".toByteArray(), FileStamp.Absent).value()
        assertInstanceOf(WriteResult.Failure::class.java, result)
        backend.close()
    }

    @Test
    fun replacingArchiveInvalidatesItsDirectoryAndFileContents() {
        val archive = root.resolve("test.zip")
        val pack = WorkspacePath.packRoot(PackId.parse("test.zip")!!)
        val files = backend(listOf(FileEntry(pack, "test.zip", EntryKind.DIRECTORY, PackKind.ZIP)))
        fun replace(name: String) {
            val next = root.resolve("next.zip")
            ZipOutputStream(Files.newOutputStream(next)).use { zip ->
                zip.putNextEntry(ZipEntry("data/demo/function/$name.mcfunction"))
                zip.write("say $name".toByteArray())
                zip.closeEntry()
            }
            Files.move(next, archive, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        files.use {
            val path = WorkspacePath.parse(pack.packId, "data/demo/function")!!
            replace("a")
            assertEquals("a.mcfunction", files.list(path).value().single().name)
            replace("new")
            assertEquals("new.mcfunction", files.list(path).value().single().name)
            assertEquals("say new", files.read(path.child("new.mcfunction")).value().text)
        }
    }

    @Test
    fun invalidNewPathsAreRejected() {
        val backend = backend()
        val path = WorkspacePath.parse(packId, "outside/file.mcfunction")!!
        val result = backend.create(path, ByteArray(0)).value()
        assertInstanceOf(WriteResult.Failure::class.java, result)
    }

    private fun <T> CompletionStage<T>.value(): T = toCompletableFuture().get()

}
