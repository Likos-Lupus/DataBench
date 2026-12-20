package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.workspace.OpenDocumentResult
import top.likoslupus.databench.application.workspace.OpenedDocument
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.index.FileAnalysisStatus
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.semantic.*
import top.likoslupus.databench.presentation.action.ActionIcon
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

class ProjectSearchTest {

    private val caller = WorkspacePath.parseFull("a/data/demo/function/caller.mcfunction")!!
    private val function = WorkspacePath.parseFull("a/data/demo/function/foo.mcfunction")!!
    private val second = WorkspacePath.parseFull("b/data/demo/function/foo.mcfunction")!!
    private val symbol = SymbolId.function(ResourceId("demo", "foo"))
    private val call = "function demo:foo"
    private val text = "$call\r\n# demo:foo demo:foobar demo:foo/bar #demo:foo\nsay demo:foo"
    private val source = SourceVersion.File(AnalysisStamp.contentHash(text))
    private val ref = SymbolReference(
        symbol,
        setOf(SymbolKind.FUNCTION),
        caller,
        caller.packId,
        TextRange(9, 17),
        "demo:foo",
        ReferenceKind.FUNCTION_CALL,
        source,
    )

    @Test
    fun directedSearchIncludesRecursionAndNavigatesCalleesToTheResolvedFile() {
        val callerId = SymbolId.function(ResourceId("demo", "caller"))
        val body = "$call\nfunction demo:caller"
        val self =
            ref.copy(symbolId = callerId, targetText = "demo:caller", range = TextRange(27, 38))
        val here = entry(
            caller,
            body,
            listOf(ref, self),
            listOf(
                SymbolDeclaration(
                    callerId,
                    SymbolKind.FUNCTION,
                    caller,
                    caller.packId,
                    TextRange.caret(0),
                    source,
                    ResourceKind.FUNCTION,
                ),
            ),
        )
        val target = declaration(function)
        val index = index(here, target)
        val incoming = search(
            NavigationQuery(callerId, caller, true, CallDirection.INCOMING),
            index,
            mapOf(caller to body),
        )
        assertEquals("caller", incoming.single().title.substringAfterLast("  ·  "))
        assertEquals(self.range, incoming.single().range)
        val outgoing = search(
            NavigationQuery(callerId, caller, true, CallDirection.OUTGOING),
            index,
            mapOf(caller to body),
        )
        assertEquals(setOf(caller, function), outgoing.map { it.path }.toSet())
        assertTrue(outgoing.all { it.range == TextRange.caret(0) && it.title.endsWith("callee") })
        assertEquals(target.contentHash, outgoing.single { it.path == function }.contentHash)
        val callers = search(
            NavigationQuery(symbol, function, true, CallDirection.INCOMING),
            index,
            mapOf(caller to body),
        )
        assertEquals(caller, callers.single().path)
        assertEquals(ref.range, callers.single().range)
    }

    @Test
    fun separatesSemanticUsagesFromWholeIdentifierTextAndPreviewsCrlfLines() {
        val query = NavigationQuery(symbol, function)
        val index = index(entry(caller, text, listOf(ref)), declaration(function))
        val results = search(query, index, mapOf(caller to text, function to ""))
        assertEquals(listOf("call", "text", "text"), results.map {
            it.title.substringAfterLast("  ·  ")
        })
        assertEquals(ref.range, results.first().range)
        assertTrue(results.first().subtitle!!.startsWith(call))
        assertTrue(results[1].title.contains("caller.mcfunction:2:3"))
        assertEquals(
            listOf(text.indexOf("demo:foo", call.length), text.lastIndexOf("demo:foo")),
            results.drop(1).map { it.range!!.start }
        )
        for (result in results) {
            val range = result.range!!
            assertEquals("demo:foo", text.substring(range.start, range.end))
            assertEquals(AnalysisStamp.contentHash(text), result.contentHash)
        }
    }

    @Test
    fun resolvesPackPriorityAndReclassifiesCachedPreviewsWhenDeclarationsChange() {
        val usage = entry(caller, call, listOf(ref))
        val low = declaration(function)
        val high = declaration(second)
        val query = NavigationQuery(symbol, function)
        val uncertain = search(
            query,
            index(usage, low, high),
            mapOf(caller to call, function to "", second to ""),
        )
        assertTrue(uncertain.single().title.endsWith("ambiguous"))
        val shadowed = ProjectSearch(
            index(usage, low, high),
            query,
            listOf(low.packId, high.packId),
            emptyMap(),
            Runnable::run,
            { error("Expected cached results") },
            { false },
        )
        assertTrue(shadowed.run().toCompletableFuture().get().isEmpty())
        assertTrue(search(query, index(usage), emptyMap()).single().title.endsWith("unresolved"))
        val dynamic = entry(caller, call, listOf(ref.copy(dynamic = true)))
        assertTrue(
            search(query, index(dynamic), mapOf(caller to call)).single().title.endsWith("dynamic")
        )
    }

    @Test
    fun scansUnsavedMarkersWithoutOpeningBuffersOrMatchingLongerWords() {
        val editor = "# TODO 修复 🚀\r\n# notTODO TODO_more\n# FIXME: hello"
        val disk = "# todo: saved"
        val index = index(entry(caller, editor), entry(function, disk), entry(second, "old"))
        val reads = mutableListOf<WorkspacePath>()
        val job = ProjectSearch(
            index,
            NavigationQuery(),
            null,
            mapOf(caller to editor),
            Runnable::run,
            { path ->
                reads += path
                CompletableFuture.completedFuture(opened(path, disk))
            },
            { false },
        )
        val results = job.run().toCompletableFuture().get()
        assertEquals(setOf(function, second), reads.toSet())
        assertEquals(3, results.size)
        val fix = results.single { it.icon == ActionIcon.WARNING }
        assertEquals(TextRange(editor.indexOf("FIXME"), editor.indexOf("FIXME") + 5), fix.range)
        assertTrue(fix.title.contains(":3:3"))
        assertTrue(results.none { it.path == second })
        assertEquals(2, results.count { it.icon == ActionIcon.BOOKMARK })
    }

    @Test
    fun stopsAfterAnObsoleteAsynchronousReadWithoutQueuingTheWholeProject() {
        val pending = CompletableFuture<OpenDocumentResult>()
        var stale = false
        var reads = 0
        val job = ProjectSearch(
            index(entry(caller, text), declaration(function)),
            NavigationQuery(),
            null,
            emptyMap(),
            Runnable::run,
            read = {
                reads++
                pending
            },
            stale = { stale },
        )
        val done = job.run().toCompletableFuture()
        assertFalse(done.isDone)
        assertEquals(1, reads)
        stale = true
        pending.complete(opened(caller, text))
        assertTrue(done.isCancelled)
        assertEquals(1, reads)
    }

    private fun declaration(path: WorkspacePath) =
        entry(
            path,
            "",
            declarations = listOf(
                SymbolDeclaration(
                    symbol,
                    SymbolKind.FUNCTION,
                    path,
                    path.packId,
                    TextRange.caret(0),
                    source,
                    ResourceKind.FUNCTION,
                ),
            ),
        )

    private fun entry(
        path: WorkspacePath,
        content: String,
        references: List<SymbolReference> = emptyList(),
        declarations: List<SymbolDeclaration> = emptyList(),
    ) =
        FileIndexEntry.of(
            path,
            path.packId,
            AnalysisStamp.of(content, path, null, 1, 1, null, MinecraftVersionProfile.current),
            DataPackFileClassifier().classify(path),
            declarations,
            references,
            emptyList(),
            FileAnalysisStatus.PARSED,
        )

    private fun index(vararg files: FileIndexEntry) =
        IndexSnapshot.of(1, 1, files.associateBy { it.path })

    private fun opened(path: WorkspacePath, text: String) =
        OpenDocumentResult.Opened(OpenedDocument(path, text, FileStamp.Absent, false))

    private fun search(
        query: NavigationQuery,
        index: IndexSnapshot,
        opened: Map<WorkspacePath, String>,
    ) =
        ProjectSearch(
            index,
            query,
            null,
            opened,
            Runnable::run,
            { error("Unexpected read") },
            { false }).let { job ->
            job.run().toCompletableFuture().get(1, TimeUnit.SECONDS).also {
                query.cache = job.cache
            }
        }

}
