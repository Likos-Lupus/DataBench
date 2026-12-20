package top.likoslupus.databench.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.refactor.RefactorRequest
import top.likoslupus.databench.application.refactor.RefactoringService
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

class RefactoringServiceTest {

    @TempDir
    lateinit var root: Path

    private val pack = PackId.parse("demo")!!
    private val second = PackId.parse("extra")!!
    private val original = path("a/function/start.mcfunction")
    private val caller = path("b/function/caller.mcfunction", second)
    private val tag = path("minecraft/tags/function/load.json")
    private val analyzer = DocumentAnalyzer()
    private val texts = linkedMapOf<WorkspacePath, String>()
    private val backend by lazy {
        val packs = listOf(pack, second).map { id ->
            Files.createDirectories(root.resolve(id.value))
            FileEntry(WorkspacePath.packRoot(id), id.value, EntryKind.DIRECTORY, PackKind.DIRECTORY)
        }
        LocalWorkspaceBackend(
            PathPolicy(root),
            { packs },
            root.resolve("backups"),
            "world",
            { it.run() })
    }
    private val service by lazy { RefactoringService(backend) }
    private val editorId = DocumentId("selected")

    private fun path(relative: String, id: PackId = pack) =
        WorkspacePath.parse(id, "data/$relative")!!

    private fun <T> CompletionStage<T>.await(): T =
        toCompletableFuture().get()

    private fun create(file: WorkspacePath, text: String) {
        assertInstanceOf(
            WriteResult.Success::class.java,
            backend.create(file, text.toByteArray()).await()
        )
        texts[file] = text
    }

    private fun index(): IndexSnapshot {
        val entries = texts.mapValues { (path, text) ->
            val stamp = AnalysisStamp.of(
                text,
                path,
                editorId.takeIf { path == original },
                3,
                1,
                null,
                MinecraftVersionProfile.CURRENT_26_1_2,
            )
            val request = ParseRequest(stamp, analyzer.classify(path), text)
            val commands = text.lines().mapIndexed { i, line ->
                val command = line.trim()
                val argument = when {
                    command.startsWith("function ") -> {
                        val name = command.substringAfter("function ").substringBefore(' ')
                        CommandArgumentAnalysis(
                            "name",
                            CommandArgumentKind.FUNCTION_OR_TAG,
                            CommandArgumentRole.REFERENCE,
                            TextRange(9, 9 + name.length),
                            name,
                        )
                    }

                    command.startsWith("scoreboard ") -> {
                        val start = command.indexOf("test")
                        CommandArgumentAnalysis(
                            "objective",
                            CommandArgumentKind.OBJECTIVE,
                            if ("objectives add" in command) {
                                CommandArgumentRole.DECLARATION
                            } else {
                                CommandArgumentRole.REFERENCE
                            },
                            TextRange(start, start + 4),
                            "test",
                        )
                    }

                    else -> null
                }
                i to CommandLineAnalysis.Parsed(listOfNotNull(argument), command.length)
            }.toMap()
            requireNotNull(analyzer.analyze(request, commands).fileEntry)
        }
        return IndexSnapshot.of(2, 1, entries)
    }

    @Test
    fun copiesWithoutRedirectingCallersAndRejectsCollisions() {
        create(original, "say one\r\nsay two")
        create(caller, "function a:start")
        val edit = service.preview(index(), RefactorRequest.Copy(original, "copy")).await()
        assertTrue(service.apply(edit).await().success)
        val target = path("a/function/copy.mcfunction")
        assertEquals(texts[original], backend.read(target).await().text)
        assertEquals(texts[caller], backend.read(caller).await().text)
        texts[target] = texts.getValue(original)
        assertTrue(
            service.preview(index(), RefactorRequest.Copy(original, "copy"))
                    .await().conflicts.isNotEmpty()
        )
    }

    @Test
    fun inlinesJustOneCallPreservingLineEndingsAndRejectsReturn() {
        create(original, "say one\nsay two\n")
        create(caller, "function a:start\r\nfunction a:start\r\n")
        val edit = service.preview(index(), RefactorRequest.Inline(caller, 24)).await()
        assertTrue(edit.conflicts.isEmpty(), edit.conflicts.toString())
        assertTrue(service.apply(edit).await().success)
        assertEquals(
            "function a:start\r\nsay one\r\nsay two\r\n",
            backend.read(caller).await().text
        )
        assertEquals(texts[original], backend.read(original).await().text)
        texts[caller] = backend.read(caller).await().text
        val unsafe = path("a/function/unsafe.mcfunction")
        create(unsafe, "execute if entity @s run return 1")
        val use = path("a/function/use.mcfunction")
        create(use, "function a:unsafe")
        assertTrue(service.preview(index(), RefactorRequest.Inline(use, 1)).await().conflicts.any {
            "return" in it
        })
    }

    @Test
    fun renamingMacrosUpdatesTopLevelArgumentsOnlyAndBlocksStorageCalls() {
        create(original, "\$say $(x) and $(x)\n# $(x)")
        create(caller, """function a:start {"x":1, nested:{x:2}, str:"x:,{"}""")
        val request = RefactorRequest.RenameMacro(original, "x", "count")
        val edit = service.preview(index(), request).await()
        assertTrue(edit.conflicts.isEmpty(), edit.conflicts.toString())
        assertTrue(service.apply(edit).await().success)
        assertEquals("\$say $(count) and $(count)\n# $(x)", backend.read(original).await().text)
        assertEquals(
            """function a:start {"count":1, nested:{x:2}, str:"x:,{"}""",
            backend.read(caller).await().text
        )
        texts[caller] = backend.read(caller).await().text
        texts[original] = backend.read(original).await().text
        create(path("a/function/dynamic.mcfunction"), "function a:start with storage demo:value")
        val blocked =
            service.preview(index(), request.copy(oldName = "count", newName = "x")).await()
        assertTrue(blocked.conflicts.any { "dynamic" in it }, blocked.conflicts.toString())
        assertFalse(service.apply(blocked).await().success)
    }

    @Test
    fun renameEditsOnlyResolvedCallsAndTagValuesInDescendingOrder() {
        create(original, "say 🐈")
        create(
            caller,
            "# a:start\nfunction a:start\nsay a:start\nfunction a:start\n\$function a:\$(name)"
        )
        create(tag, """{"values":["a:start", {"id":"a:start","required":false}]}""")
        val snapshot = index()
        val edit =
            service.preview(snapshot, RefactorRequest.Rename(original, "nested/bootstrap")).await()
        assertTrue(edit.conflicts.isEmpty(), edit.conflicts.toString())
        assertTrue(edit.warnings.any { "Dynamic" in it })
        assertTrue(edit.warnings.any { "Possible match" in it })
        assertTrue(edit.isCurrent(snapshot, mapOf(editorId to 3L)))
        assertFalse(edit.isCurrent(snapshot, mapOf(editorId to 4L)))
        assertEquals(2, edit.textEdits.getValue(tag).size)
        assertEquals(2, edit.textEdits.getValue(caller).size)
        assertEquals(texts[caller], backend.read(caller).await().text)
        val result = service.apply(edit).await()
        assertTrue(result.success, result.message)
        assertEquals(
            "# a:start\nfunction a:nested/bootstrap\nsay a:start\nfunction a:nested/bootstrap\n\$function a:\$(name)",
            backend.read(caller).await().text,
        )
        assertEquals(
            """{"values":["a:nested/bootstrap", {"id":"a:nested/bootstrap","required":false}]}""",
            backend.read(tag).await().text,
        )
        assertFalse(Files.exists(root.resolve(original.toString())))
        assertEquals(
            "say 🐈",
            backend.read(path("a/function/nested/bootstrap.mcfunction")).await().text
        )
        assertFalse(service.apply(edit).await().success)
    }

    @Test
    fun namespaceMoveIncludesOpaqueFilesAndUpdatesCrossPackReferences() {
        create(original, "function a:start")
        create(caller, "function a:start")
        val binary = root.resolve("demo/data/a/structure/opaque.nbt")
        Files.createDirectories(binary.parent)
        Files.write(binary, byteArrayOf(-1, 10, 0))
        val edit =
            service.preview(index(), RefactorRequest.RenameNamespace(original, "renamed")).await()
        assertTrue(edit.conflicts.isEmpty(), edit.conflicts.toString())
        val result = service.apply(edit).await()
        assertTrue(result.success, result.message)
        assertFalse(Files.exists(root.resolve("demo/data/a")))
        assertArrayEquals(
            byteArrayOf(-1, 10, 0),
            Files.readAllBytes(root.resolve("demo/data/renamed/structure/opaque.nbt"))
        )
        assertEquals("function renamed:start", backend.read(caller).await().text)
        assertEquals(
            "function renamed:start",
            backend.read(path("renamed/function/start.mcfunction")).await().text
        )
    }

    @Test
    fun moveRejectsNamespaceEscapeCrossPackTypeChangeAndExistingDestination() {
        create(original, "say ok")
        create(caller, "function a:start")
        val occupied = path("a/function/occupied.mcfunction")
        create(occupied, "say occupied")
        val snapshot = index()
        listOf(
            RefactorRequest.Rename(original, "../foo"),
            RefactorRequest.Move(original, caller),
            RefactorRequest.Move(original, path("a/recipe/new.json")),
            RefactorRequest.Move(original, occupied),
            RefactorRequest.RenameNamespace(original, ".."),
            RefactorRequest.SafeDelete(original),
        ).forEach { request ->
            val edit = service.preview(snapshot, request).await()
            assertTrue(edit.conflicts.isNotEmpty(), request.toString())
            assertFalse(service.apply(edit).await().success)
        }
        val target = path("other/function/deep/new.mcfunction")
        val edit = service.preview(snapshot, RefactorRequest.Move(original, target)).await()
        assertTrue(service.apply(edit).await().success)
        assertEquals("function other:deep/new", backend.read(caller).await().text)
    }

    @Test
    fun unreferencedDeleteKeepsOriginalBackupAndWarnsOnTextualMatches() {
        create(original, "say restore")
        create(caller, "say a:start")
        val edit = service.preview(index(), RefactorRequest.SafeDelete(original)).await()
        assertTrue(edit.warnings.isNotEmpty())
        assertTrue(service.apply(edit).await().success)
        val backup = BackupManager(root.resolve("backups")).latestBackup("world", original)
        assertEquals("say restore", Files.readString(requireNotNull(backup)))
        assertEquals("say a:start", backend.read(caller).await().text)
    }

    @Test
    fun extractPreservesLineEndingsAndRejectsControlFlowOrPartialSelections() {
        val commands = "  say 你好\r\n  say 猫\r\n"
        val tail = "execute as @s run return 1"
        create(original, commands + tail)
        val snapshot = index()
        fun plan(range: TextRange) =
            service.preview(snapshot, RefactorRequest.Extract(original, range, "sub")).await()
        assertTrue(plan(TextRange(2, commands.length)).conflicts.isNotEmpty())
        assertTrue(plan(TextRange(0, commands.length - 1)).conflicts.isNotEmpty())
        assertTrue(plan(TextRange(0, commands.length + tail.length)).conflicts.isNotEmpty())
        val edit = plan(TextRange(0, commands.length))
        assertTrue(service.apply(edit).await().success)
        assertEquals(commands, backend.read(path("a/function/sub.mcfunction")).await().text)
        assertEquals("  function a:sub\r\n$tail", backend.read(original).await().text)
    }

    @Test
    fun renamedObjectiveOnlyChangesTheDeclarationAndItsReferences() {
        create(original, "scoreboard objectives add test dummy")
        create(caller, "say test\nscoreboard players set @s test 2")
        val edit =
            service.preview(index(), RefactorRequest.RenameObjective(original, "test", "counter"))
                    .await()
        assertTrue(service.apply(edit).await().success)
        assertEquals("scoreboard objectives add counter dummy", backend.read(original).await().text)
        assertEquals(
            "say test\nscoreboard players set @s counter 2",
            backend.read(caller).await().text
        )
    }

    @Test
    fun objectiveRenameCanStartAtACrossPackReferenceButNotAtUnrelatedText() {
        create(original, "scoreboard objectives add test dummy")
        create(caller, "scoreboard players set @s test 2")
        val unrelated = path("a/function/unrelated.mcfunction")
        create(unrelated, "say test")
        val snapshot = index()
        fun plan(file: WorkspacePath) =
            service.preview(snapshot, RefactorRequest.RenameObjective(file, "test", "counter"))
                    .await()

        assertTrue(plan(unrelated).conflicts.isNotEmpty())
        val edit = plan(caller)
        assertEquals(setOf(original, caller), edit.affected)
        assertTrue(service.apply(edit).await().success)
        assertEquals("scoreboard objectives add counter dummy", backend.read(original).await().text)
        assertEquals("scoreboard players set @s counter 2", backend.read(caller).await().text)
        assertEquals("say test", backend.read(unrelated).await().text)
    }

    @Test
    fun stalePreviewAndDuplicateDefinitionsBlockWrites() {
        create(original, "say initial")
        create(caller, "function a:start")
        val edit = service.preview(index(), RefactorRequest.Rename(original, "updated")).await()
        Files.writeString(root.resolve(caller.toString()), "external")
        assertFalse(service.apply(edit).await().success)
        assertEquals("external", backend.read(caller).await().text)
        Files.writeString(root.resolve(caller.toString()), texts.getValue(caller))
        create(path("a/function/start.mcfunction", second), "say duplicate")
        val duplicate =
            service.preview(index(), RefactorRequest.Rename(original, "updated")).await()
        assertTrue(duplicate.conflicts.any { "Ambiguous" in it })
        assertEquals("say initial", backend.read(original).await().text)
    }

    @Test
    fun lateFailureRollsBackEditsButNeverOverwritesAnExternalChange() {
        create(original, "say initial")
        create(caller, "function a:start")
        create(tag, """{"values":["a:start"]}""")
        var externallyEdited = false
        val failing = RefactoringService(object : WorkspacePort by backend {
            override fun rename(
                source: WorkspacePath,
                target: WorkspacePath,
                expected: FileStamp,
            ): CompletionStage<WriteResult> {
                if (externallyEdited) Files.writeString(root.resolve(caller.toString()), "external")
                return CompletableFuture.completedFuture(
                    WriteResult.Failure(WorkspaceError.Io("injected"))
                )
            }
        })
        for (external in listOf(false, true)) {
            externallyEdited = external
            val edit = failing.preview(index(), RefactorRequest.Rename(original, "updated")).await()
            val result = failing.apply(edit).await()
            assertFalse(result.success)
            assertEquals(external, result.partial)
            assertEquals(texts[tag], backend.read(tag).await().text)
            assertEquals(
                if (external) "external" else texts[caller],
                backend.read(caller).await().text
            )
        }
    }

    @Test
    fun cancellationAfterCreationCompensatesTheNewFile() {
        create(original, "say hello")
        val source = CancellationSource()
        val cancelling = RefactoringService(object : WorkspacePort by backend {
            override fun create(
                path: WorkspacePath,
                content: ByteArray,
            ): CompletionStage<WriteResult> =
                backend.create(path, content).thenApply { result ->
                    source.cancel()
                    result
                }
        })
        val edit =
            cancelling.preview(index(), RefactorRequest.Extract(original, TextRange(0, 9), "new"))
                    .await()
        val result = cancelling.apply(edit, source.token).await()
        assertFalse(result.success)
        assertFalse(result.partial)
        assertFalse(Files.exists(root.resolve("demo/data/a/function/new.mcfunction")))
        assertEquals("say hello", backend.read(original).await().text)
    }

}
