package top.likoslupus.databench.application.runtime

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.language.AnalyzeDocument
import top.likoslupus.databench.application.language.FakeWorkspacePort
import top.likoslupus.databench.application.language.LanguageAnalysisCoordinator
import top.likoslupus.databench.application.language.UpdateIndexedDocument
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.application.port.MinecraftCodecValidationPort
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.index.ProjectIndex
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

class RuntimeWorkflowTest {

    private val profile = MinecraftVersionProfile.CURRENT_26_1_2
    private val path = WorkspacePath.parseFull("pack/data/demo/function/world/start.mcfunction")!!
    private val server = FakeServer()
    private val analyzer = DocumentAnalyzer()
    private var active = true
    private var refreshed = 0
    private val index = ProjectIndex(1)
    private val workflow = RuntimeWorkflow(
        server = server,
        index = index::snapshot,
        validateSaved = { CompletableFuture.completedFuture(ValidationResult(true, emptyList())) },
        refreshAfterReload = {
            refreshed++
            CompletableFuture.completedFuture(Unit)
        },
        isCurrent = { active },
    )

    @Test
    fun rejectsNonFunctionsMalformedIdentifiersAndEmbeddedCommandText() {
        for (file in listOf(
            "data/demo/tags/function/name.json",
            "data/UPPER/function/b.mcfunction",
            "data/demo/function/a say hello.mcfunction",
            "data/demo/function/#load.mcfunction",
            "data/demo/function/.mcfunction",
            "assets/demo/function/name.mcfunction",
        )) {
            val invalid = WorkspacePath.parseFull("pack/$file")!!
            assertFalse(workflow.runFunction(invalid).await().success)
        }
        assertNull(server.target)
        assertEquals(17, workflow.runFunction(path).await().returnValue)
        assertEquals("demo:world/start", server.target?.id?.canonical)
    }

    @Test
    fun refusesOverlapAndOnlyRefreshesAfterSuccessfulReload() {
        val pending = workflow.reload()
        assertFalse(workflow.validate().await().success)
        assertFalse(workflow.runFunction(path).await().success)
        assertNull(server.target)
        assertEquals(0, refreshed)
        server.reloading.complete(Unit)
        assertTrue(pending.await().success)
        assertEquals(1, refreshed)
        assertTrue(workflow.validate().await().success)
    }

    @Test
    fun worldShutdownCompletesPendingRequestsAndRejectsLateServerResults() {
        val pending = workflow.reload()
        workflow.close()
        assertFalse(pending.await().success)
        server.reloading.complete(Unit)
        assertEquals(0, refreshed)
        assertFalse(workflow.runFunction(path).await().success)
        assertNull(server.target)
    }

    @Test
    fun staleGenerationCannotRefreshAReplacementWorkspace() {
        val pending = workflow.reload()
        active = false
        server.reloading.complete(Unit)
        assertFalse(pending.await().success)
        assertEquals(0, refreshed)
    }

    @Test
    fun reloadFailureUsesTheOnlyMatchingResourceWithoutInventingALineNumber() {
        val stamp = AnalysisStamp.of("", path, null, 0, 1, null, profile)
        index.update(analyzer.analyze(ParseRequest(stamp, analyzer.classify(path), "")).fileEntry!!)
        val pending = workflow.reload()
        server.reloading.completeExceptionally(
            IllegalStateException("Could not load demo:world/start")
        )
        val failure = pending.await()
        assertFalse(failure.success)
        assertEquals(0, refreshed)
        assertEquals(path, failure.diagnostics.single().path)
        assertNull(failure.diagnostics.single().range)
        assertEquals("Could not load demo:world/start", failure.output.single())
    }

    @Test
    fun savedValidationUsesOtherPacksForResolutionAndRetainsRawCodecFailures() {
        val recipe = """{"type":"test:custom","result":{"count":-1}}"""
        val files = mapOf(
            "pack/pack.mcmeta" to """{"pack":{"description":"Demo","min_format":[101,1],"max_format":[101,1]}}""",
            "pack/data/demo/recipe/item.json" to recipe,
            "pack/data/demo/tags/function/load.json" to """{"values":["demo:foo","demo:absent"]}""",
            "library/data/demo/function/foo.mcfunction" to "",
            "library/data/demo/recipe/ignore.json" to "{}",
        )
        val validation = validator(files).validate(PackId.parse("pack"), null).await()
        assertFalse(validation.success)
        assertEquals(3, validation.checkedFiles)
        assertEquals(1, validation.codecChecks)
        val unresolved = validation.diagnostics.single {
            it.code == "reference.unresolved-function"
        }
        assertEquals("demo:absent", unresolved.details["target"])
        val codec = validation.diagnostics.single { it.code == "runtime.codec" }
        val range = checkNotNull(codec.range)
        assertEquals("-1", recipe.substring(range.start, range.end))
        assertTrue(validation.output.any { "codec rejected input" in it })
        assertTrue(validation.diagnostics.all { it.path.packId.value == "pack" })
        assertTrue(index.snapshot().files.isEmpty())
    }

    @Test
    fun unreadableSavedFilePreventsAFalseValidationSuccess() {
        val files = mapOf(path.toString() to "say test")
        val report = validator(files, files.keys).validate(null, null).await()
        assertFalse(report.success)
        assertEquals(path, report.diagnostics.single().path)
    }

    private fun validator(
        files: Map<String, String>,
        errors: Set<String> = emptySet(),
    ): ValidateSavedPacks {
        val executor = Executor { it.run() }
        val coordinator = LanguageAnalysisCoordinator(
            executor,
            AnalyzeDocument(analyzer),
            UpdateIndexedDocument(index),
        )
        val fakeCodec = object : MinecraftCodecValidationPort {
            override fun validate(
                request: CodecValidationRequest,
            ): CompletionStage<CodecValidationResult> =
                CompletableFuture.completedFuture(
                    if (request.stamp.path.fileName == "item.json") {
                        CodecValidationResult.Invalid(
                            listOf("negative count at /result/count"),
                            null,
                            "codec rejected input",
                            0,
                        )
                    } else CodecValidationResult.Unsupported("Other type"),
                )
        }
        return ValidateSavedPacks(
            FakeWorkspacePort(files, failReads = errors),
            1,
            coordinator,
            fakeCodec,
            executor,
            CancellationToken.NONE,
            profile,
        )
    }

    private fun <T> CompletionStage<T>.await(): T =
        toCompletableFuture().get(1, TimeUnit.SECONDS)

    private class FakeServer : RuntimeServer {

        var target: FunctionTarget? = null
        val reloading = CompletableFuture<Unit>()

        override fun context() =
            CompletableFuture.completedFuture(
                RuntimeContextSnapshot(1, 1, "26.1.2", emptyList(), true, true),
            )

        override fun reloadPacks() =
            reloading

        override fun execute(target: FunctionTarget): CompletionStage<FunctionExecutionResult> {
            this.target = target
            return CompletableFuture.completedFuture(
                FunctionExecutionResult(true, listOf("Ran"), returnValue = 17)
            )
        }

    }

}
