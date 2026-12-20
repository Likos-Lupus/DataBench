package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.workbench.RecoveryDraft
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletionStage
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

class LocalDocumentRecoveryTest {

    @TempDir
    lateinit var game: Path

    private val file = WorkspacePath.parseFull("demo/data/demo/function/tick.mcfunction")!!
    private val draft = RecoveryDraft(FileStamp.Present(6, 6, "hash"), "say 🚀\r\nsay 你好\n")

    @Test
    fun latestEditSurvivesImmediateReopenButNeverLeaksToAnotherWorld() {
        val root = game.resolve("first/datapacks")
        LocalDocumentRecovery(game, root).use { store ->
            repeat(100) { store.update(file, draft.copy(text = "say $it")) }
            store.update(file, draft)
        }
        LocalDocumentRecovery(game, root).use { store ->
            assertEquals(draft, store.read(file).await())
        }
        LocalDocumentRecovery(game, game.resolve("second/datapacks")).use { store ->
            assertNull(store.read(file).await())
        }
        LocalDocumentRecovery(game, root).use { store ->
            store.update(file, null).await()
            assertNull(store.read(file).await())
        }
        assertFalse(Files.exists(root))
    }

    @Test
    fun rejectsDamagedDraftAndKeepsValidDraftWhenAnUpdateIsTooLarge() {
        LocalDocumentRecovery(game, game.resolve("world")).use { store ->
            store.update(file, draft).await()
            val excessive = draft.copy(text = "中".repeat(3 * 1024 * 1024))
            assertThrows(ExecutionException::class.java) { store.update(file, excessive).await() }
            assertEquals(draft, store.read(file).await())
            val entry = Files.walk(game.resolve("databench/recovery")).use { stream ->
                stream.filter { it.toString().endsWith(".draft") }.findFirst().orElseThrow()
            }
            Files.write(entry, Files.readAllBytes(entry).dropLast(1).toByteArray())
            assertThrows(ExecutionException::class.java) { store.read(file).await() }
        }
    }

    @Test
    fun refusesSymlinkedRecoveryDirectories() {
        val outside = Files.createDirectory(game.resolve("outside"))
        Files.createSymbolicLink(game.resolve("databench"), outside)
        LocalDocumentRecovery(game, game.resolve("world")).use { store ->
            assertThrows(ExecutionException::class.java) { store.update(file, draft).await() }
        }
        assertEquals(0, Files.list(outside).use { it.count() })
    }

    private fun <T> CompletionStage<T>.await(): T =
        toCompletableFuture().get(10, TimeUnit.SECONDS)

}
