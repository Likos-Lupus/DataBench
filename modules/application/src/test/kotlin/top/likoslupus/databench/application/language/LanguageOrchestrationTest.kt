package top.likoslupus.databench.application.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.application.port.BrigadierCommandAnalysisPort
import top.likoslupus.databench.application.port.RuntimeLanguageDataPort
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.language.mcfunction.*
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.runtime.RuntimePackSnapshot
import java.util.concurrent.*

class FakeWorkspacePort(
    private val files: Map<String, String>,
    private val rootPacks: List<String> = files.keys.map { it.substringBefore('/') }.distinct(),
    private val readOnlyPacks: Set<String> = emptySet(),
    private val failReads: Set<String> = emptySet(),
) : WorkspacePort {

    override fun listRoot(): CompletionStage<List<FileEntry>> =
        CompletableFuture.completedFuture(
            rootPacks.map { pack ->
                FileEntry(
                    path = WorkspacePath.packRoot(packId(pack)),
                    name = pack,
                    kind = EntryKind.DIRECTORY,
                    packKind = PackKind.DIRECTORY,
                    readOnly = pack in readOnlyPacks,
                )
            }
        )

    override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> {
        val prefix = "$path/"
        val direct = files.keys
                .filter { it.startsWith(prefix) }
                .groupBy { key ->
                    key.removePrefix(prefix).substringBefore('/')
                }
        return CompletableFuture.completedFuture(
            direct.map { (name, keys) ->
                val full = prefix + name
                val isDirectory = keys.any { it != full }
                FileEntry(
                    path = WorkspacePath.parseFull(full)!!,
                    name = name,
                    kind = if (isDirectory) EntryKind.DIRECTORY else EntryKind.FILE,
                )
            }
        )
    }

    override fun read(path: WorkspacePath): CompletionStage<FileContent> {
        if (path.toString() in failReads) {
            return CompletableFuture.failedFuture(IllegalStateException("simulated read failure"))
        }

        val text = files[path.toString()]
            ?: return CompletableFuture.failedFuture(IllegalStateException("missing file: $path"))

        return CompletableFuture.completedFuture(
            FileContent(
                path,
                text,
                FileStamp.Present(text.length.toLong(), 0, "hash"),
                false
            )
        )
    }

    override fun write(
        path: WorkspacePath,
        content: ByteArray,
        expected: FileStamp,
    ): CompletionStage<WriteResult> =
        CompletableFuture.completedFuture(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun create(path: WorkspacePath, content: ByteArray): CompletionStage<WriteResult> =
        CompletableFuture.completedFuture(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun createPack(packId: PackId, metadata: ByteArray): CompletionStage<WriteResult> =
        CompletableFuture.completedFuture(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun delete(path: WorkspacePath, expected: FileStamp): CompletionStage<WriteResult> =
        CompletableFuture.completedFuture(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun rename(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: FileStamp,
    ): CompletionStage<WriteResult> =
        CompletableFuture.completedFuture(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun close() = Unit

    private fun packId(value: String): PackId = PackId.parse(value)!!

}

class RefreshProjectIndexTest {

    private val files = mapOf(
        "pack/data/demo/function/tick.mcfunction" to "say hi",
        "pack/data/demo/function/load.mcfunction" to "function demo:tick",
        "pack/data/demo/tags/function/boot.json" to """{"values":["demo:tick"]}""",
        "pack/pack.mcmeta" to """{"pack":{"description":"Demo","min_format":[101,1],"max_format":[101,1]}}""",
        "pack/assets/demo/lang/en_us.json" to """{"hello":"world"}""",
    )

    @Test
    fun fullWorkspaceIndexCompletesWithPureJvmProviders() {
        val fixture = fixture(files)
        val result = await(fixture.refresh.invoke())
        assertTrue(result is ProjectIndexRefreshResult.Completed)
        val completed = result as ProjectIndexRefreshResult.Completed

        assertEquals(5, completed.indexedFiles)
        assertTrue(completed.failures.isEmpty(), completed.failures.toString())
        assertEquals(IndexStatus.READY, completed.snapshot.status)
        assertTrue(completed.snapshot.packs.contains(packId("pack")))
        assertTrue(completed.snapshot.namespaces.contains("demo"))
    }

    @Test
    fun fullRefreshDoesNotOverwriteNewerEditorBuffer() {
        val fixture = fixture(files)
        val path = WorkspacePath.parseFull("pack/data/demo/function/tick.mcfunction")!!
        val stamp = AnalysisStamp.of(
            text = "say unsaved",
            path = path,
            documentId = DocumentId("doc:tick"),
            documentVersion = 9,
            workspaceGeneration = 1,
            runtimeGeneration = null,
            profile = MinecraftVersionProfile.CURRENT_26_1_2,
        )
        val editorAnalysis = DocumentAnalyzer().analyze(
            ParseRequest(stamp, DataPackFileClassifier().classify(path), "say unsaved")
        )
        val editorEntry = requireNotNull(editorAnalysis.fileEntry)
        fixture.index.update(editorEntry)

        val result = await(fixture.refresh.invoke()) as ProjectIndexRefreshResult.Completed
        assertEquals(stamp.contentHash, result.snapshot.files.getValue(path).contentHash)
        assertEquals(true, result.snapshot.files.getValue(path).isEditorBacked)
    }

    @Test
    fun aLateReadFromAnOlderRefreshCannotReplaceThePublishedSnapshot() {
        val name = "pack/data/demo/function/main.mcfunction"
        val path = WorkspacePath.parseFull(name)!!
        val disk = FakeWorkspacePort(mapOf(name to "say current"))
        val blocked = CompletableFuture<FileContent>()
        val port = object : WorkspacePort by disk {
            var first = true
            override fun read(path: WorkspacePath): CompletionStage<FileContent> {
                if (!first) return disk.read(path)
                first = false
                return blocked
            }
        }
        val index = ProjectIndex(1)
        val coordinator = LanguageAnalysisCoordinator(
            { it.run() }, AnalyzeDocument(DocumentAnalyzer()), UpdateIndexedDocument(index),
        )
        val refresh = RefreshProjectIndex(port, ScanProjectFiles(port), coordinator, index)
        val old = refresh.invoke()
        val current = await(refresh.invoke()) as ProjectIndexRefreshResult.Completed
        blocked.complete(await(disk.read(path)).copy(text = "say stale"))
        assertTrue(await(old) is ProjectIndexRefreshResult.Rejected)
        assertSame(current.snapshot, index.snapshot())
        assertEquals(IndexStatus.READY, index.snapshot().status)
        assertEquals(
            AnalysisStamp.contentHash("say current"),
            index.snapshot().files.getValue(path).contentHash
        )
    }

    @Test
    fun oneFailingFileDoesNotAbortTheWorkspace() {
        val fixture = fixture(files, failReads = setOf("pack/data/demo/function/tick.mcfunction"))
        val result = await(fixture.refresh.invoke()) as ProjectIndexRefreshResult.Completed
        assertEquals(4, result.indexedFiles)
        assertEquals(1, result.failures.size)
        assertEquals(IndexStatus.PARTIAL, result.snapshot.status)
    }

    @Test
    fun truncatedScanMarksIndexPartial() {
        val fixture = fixture(files, maxFiles = 2)
        val result = await(fixture.refresh.invoke()) as ProjectIndexRefreshResult.Completed
        assertTrue(result.truncated)
        assertEquals(2, result.indexedFiles)
        assertEquals(IndexStatus.PARTIAL, result.snapshot.status)
    }

    @Test
    fun unsupportedFilesStillProduceIndexEntriesWithoutSchemas() {
        val fixture = fixture(files)
        val result = await(fixture.refresh.invoke()) as ProjectIndexRefreshResult.Completed
        val entry = result.snapshot.files.entries
                .first { it.key.toString().endsWith("en_us.json") }
                .value
        assertTrue(entry.declarations.isEmpty())
        assertTrue(entry.references.isEmpty())
    }

    @Test
    fun cancellationStopsRefreshWithoutPublishingAReadyIndex() {
        val port = FakeWorkspacePort(files)
        val executor = Executors.newFixedThreadPool(2)
        val analyzer = DocumentAnalyzer()
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
        )
        val source = CancellationSource()
        source.cancel()
        val refresh = RefreshProjectIndex(
            port = port,
            scanner = ScanProjectFiles(port),
            coordinator = coordinator,
            index = index,
            cancellation = source.token,
        )
        val result = await(refresh.invoke())
        assertTrue(result is ProjectIndexRefreshResult.Rejected)
        assertNotEquals(IndexStatus.READY, index.snapshot().status)
    }

    @Test
    fun refreshIsDeterministic() {
        val first = await(fixture(files).refresh.invoke()) as ProjectIndexRefreshResult.Completed
        val second = await(fixture(files).refresh.invoke()) as ProjectIndexRefreshResult.Completed
        assertEquals(first.snapshot.files.keys, second.snapshot.files.keys)
        assertEquals(first.snapshot.declarationsById, second.snapshot.declarationsById)
    }

    private class Fixture(
        val refresh: RefreshProjectIndex,
        val coordinator: LanguageAnalysisCoordinator,
        val index: ProjectIndex,
        val executor: ExecutorService,
    )

    private fun fixture(
        files: Map<String, String>,
        maxFiles: Int = 100,
        failReads: Set<String> = emptySet(),
    ): Fixture {
        val port = FakeWorkspacePort(files, failReads = failReads)
        val executor = Executors.newFixedThreadPool(2)
        val analyzer = DocumentAnalyzer()
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
        )
        val refresh = RefreshProjectIndex(
            port = port,
            scanner = ScanProjectFiles(port, maxFiles = maxFiles),
            coordinator = coordinator,
            index = index,
        )
        return Fixture(refresh, coordinator, index, executor)
    }

    private fun packId(value: String): PackId =
        PackId.parse(value)!!

}

class ScanProjectFilesTest {

    @Test
    fun readOnlyPackFilesKeepReadOnlyMetadata() {
        val port = FakeWorkspacePort(
            files = mapOf(
                "zippack/data/demo/function/tick.mcfunction" to "say hi",
                "zippack/pack.mcmeta" to """{"pack":{"description":"Zip"}}""",
            ),
            readOnlyPacks = setOf("zippack"),
        )
        val result = await(ScanProjectFiles(port).invoke())
        assertTrue(result.files.isNotEmpty())
        assertTrue(result.files.all { it.readOnly })
    }

    @Test
    fun scanOrderIsDeterministic() {
        val port = FakeWorkspacePort(
            files = mapOf(
                "pack/data/demo/function/b.mcfunction" to "say b",
                "pack/data/demo/function/a.mcfunction" to "say a",
                "pack/pack.mcmeta" to """{"pack":{"description":"Demo"}}""",
            )
        )
        val first = await(ScanProjectFiles(port).invoke()).files.map { it.path.toString() }
        val second = await(ScanProjectFiles(port).invoke()).files.map { it.path.toString() }
        assertEquals(first, second)
        assertEquals(first.sorted(), first)
    }

}

class LanguageAnalysisCoordinatorTest {

    private val executor = Executors.newFixedThreadPool(2)
    private val analyzer = DocumentAnalyzer()

    @Test
    fun newerDocumentVersionSupersedesOlderAnalysis() {
        val versions = HashMap<String, Long>()
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            isCurrent = { stamp ->
                stamp.documentId?.let { versions[it.value] } == stamp.documentVersion
            },
        )
        val path = path("data/demo/function/a.mcfunction")
        versions["doc"] = 2

        val stale = coordinator.analyzeAndIndex(
            request(path, "say old", version = 1, documentId = "doc")
        )
        val staleResult = await(stale)
        assertTrue(staleResult is IndexUpdateResult.Rejected)
        assertTrue(index.snapshot().files.isEmpty())

        val fresh = coordinator.analyzeAndIndex(
            request(path, "say new", version = 2, documentId = "doc")
        )
        assertTrue(await(fresh) is IndexUpdateResult.Applied)
    }

    @Test
    fun workspaceGenerationChangeRejectsLateResults() {
        var generation = 1L
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            isCurrent = { stamp -> stamp.workspaceGeneration == generation },
        )
        generation = 2L
        val result = await(
            coordinator.analyzeAndIndex(
                request(
                    path("data/demo/function/a.mcfunction"),
                    "say hi",
                    generation = 1
                )
            )
        )
        assertTrue(result is IndexUpdateResult.Rejected)
    }

    @Test
    fun cancellationStopsParseWithoutPublishing() {
        val source = CancellationSource()
        val path = path("data/demo/function/a.mcfunction")
        val request = ParseRequest(
            stamp = stamp(path, "x".repeat(10_000), generation = 1),
            descriptor = DataPackFileClassifier().classify(path),
            text = "x".repeat(10_000),
            cancellation = source.token,
        )
        source.cancel()
        val result = analyzer.parse(request)
        assertTrue(result is ParseResult.Cancelled)
    }

    @Test
    fun runtimeGenerationChangeRejectsLateResults() {
        var runtimeGeneration = 1L
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            isCurrent = { stamp ->
                stamp.runtimeGeneration == null || stamp.runtimeGeneration == runtimeGeneration
            },
        )
        val path = path("data/demo/function/a.mcfunction")
        val request = ParseRequest(
            stamp = AnalysisStamp.of(
                text = "say hi",
                path = path,
                documentId = null,
                documentVersion = 0,
                workspaceGeneration = 1,
                runtimeGeneration = 1,
                profile = MinecraftVersionProfile.CURRENT_26_1_2,
            ),
            descriptor = DataPackFileClassifier().classify(path),
            text = "say hi",
        )
        runtimeGeneration = 2L
        val result = await(coordinator.analyzeAndIndex(request))
        assertTrue(result is IndexUpdateResult.Rejected)
    }

    @Test
    fun rejectedExecutorReportsFailureWithoutBlocking() {
        val coordinator = LanguageAnalysisCoordinator(
            executor = {
                throw RejectedExecutionException("queue full")
            },
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(ProjectIndex(1)),
        )
        val result = await(
            coordinator.analyze(request(path("data/demo/function/a.mcfunction"), "say hi"))
        )
        assertTrue(result is LanguageAnalysisOutcome.Failed)
        assertTrue((result as LanguageAnalysisOutcome.Failed).message.contains("queue is full"))
    }

    @Test
    fun closedCoordinatorRejectsNewWork() {
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(ProjectIndex(1)),
        )
        coordinator.close()
        val result = await(
            coordinator.analyze(request(path("data/demo/function/a.mcfunction"), "say hi"))
        )
        assertTrue(result is LanguageAnalysisOutcome.Rejected)
    }

    @Test
    fun supersededRequestsForTheSameDocumentAreCancelled() {
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(ProjectIndex(1)),
        )
        val path = path("data/demo/function/a.mcfunction")
        val first = coordinator.analyze(request(path, "say one", documentId = "doc"))
        val second = coordinator.analyze(request(path, "say two", documentId = "doc"))
        await(first)
        await(second)
        assertEquals(0, coordinator.activeRequests())
    }

    @Test
    fun failedParseProducesIndexRejectionNotCrash() {
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(ProjectIndex(1)),
        )
        val path = path("data/demo/function/a.mcfunction")
        val request = ParseRequest(
            stamp = stamp(path, "a", generation = 1),
            descriptor = DataPackFileClassifier().classify(path),
            text = "a",
        ).copy(text = "\u0000".repeat(10))
        val analysis = analyzer.analyze(request)
        assertNotNull(analysis.parse)
        assertTrue(
            analysis.parse is ParseResult.Parsed ||
                    analysis.parse is ParseResult.Failed ||
                    analysis.parse is ParseResult.Unsupported
        )
    }

    private fun request(
        path: WorkspacePath,
        text: String,
        version: Long = 1,
        generation: Long = 1,
        documentId: String? = "doc:$path",
    ): ParseRequest {
        val stamp = stamp(path, text, version, generation, documentId)
        return ParseRequest(stamp, DataPackFileClassifier().classify(path), text)
    }

    private fun stamp(
        path: WorkspacePath,
        text: String,
        version: Long = 1,
        generation: Long = 1,
        documentId: String? = "doc:$path",
    ): AnalysisStamp =
        AnalysisStamp.of(
            text = text,
            path = path,
            documentId = documentId?.let { DocumentId(it) },
            documentVersion = version,
            workspaceGeneration = generation,
            runtimeGeneration = null,
            profile = MinecraftVersionProfile.CURRENT_26_1_2,
        )

    private fun path(value: String): WorkspacePath =
        WorkspacePath.parse(PackId.parse("pack")!!, value)!!

}

private fun <T> await(stage: CompletionStage<T>): T =
    stage.toCompletableFuture().get(10, TimeUnit.SECONDS)

class CommandAnalysisCoordinatorTest {

    private val executor = Executors.newFixedThreadPool(2)
    private val analyzer = DocumentAnalyzer()

    @Test
    fun commandAdapterResultsBecomeIndexedFunctionReferences() {
        val port = FakeCommandPort()
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            commandPort = port,
        )
        val path = path("data/demo/function/main.mcfunction")
        val text = "function demo:foo"
        val result = await(coordinator.analyzeAndIndex(request(path, text)))
        assertTrue(result is IndexUpdateResult.Applied)
        assertEquals(1, port.batches)

        val snapshot = index.snapshot()
        val references = snapshot.referencesByFile.getValue(path)
        assertEquals(1, references.size)
        assertEquals("demo:foo", references.single().target?.id?.canonical)
    }

    @Test
    fun parseOnceAndReuseRelativeCommandArgumentsUntilRuntimeChanges() {
        var parses = 0
        val registry = ParserRegistry(ParserRegistry.standard().all().map { parser ->
            object : DocumentParser by parser {
                override fun parse(request: ParseRequest): ParseResult {
                    parses++
                    return parser.parse(request)
                }
            }
        })
        val port = FakeCommandPort()
        val index = ProjectIndex(1)
        val coordinator = LanguageAnalysisCoordinator(
            { it.run() },
            AnalyzeDocument(DocumentAnalyzer(parsers = registry)),
            UpdateIndexedDocument(index),
            port,
        )
        val path = path("data/demo/function/main.mcfunction")
        fun update(version: Long, runtime: Long, text: String) {
            val input = request(path, text)
            val stamp = input.stamp.copy(documentVersion = version, runtimeGeneration = runtime)
            assertTrue(await(coordinator.analyzeAndIndex(input.copy(stamp = stamp))) is IndexUpdateResult.Applied)
        }
        update(1, 1, "function demo:foo\nfunction demo:foo")
        assertEquals(1, parses)
        assertEquals(1, port.lines)
        val edited = "say longer\nfunction demo:foo"
        update(2, 1, edited)
        assertEquals(2, port.lines)
        val reference = index.snapshot().referencesByFile.getValue(path).single()
        assertEquals(edited.indexOf("demo:foo"), reference.range.start)
        update(3, 2, edited)
        assertEquals(4, port.lines)
        assertEquals(3, parses)
    }

    @Test
    fun macroPlaceholderLinesAreNotSentToBrigadier() {
        val port = FakeCommandPort()
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            commandPort = port,
        )
        val path = path("data/demo/function/macro.mcfunction")
        val result = await(
            coordinator.analyzeAndIndex(request(path, "\$say \$(value)"))
        )
        assertTrue(result is IndexUpdateResult.Applied)
        assertEquals(0, port.batches)
    }

    @Test
    fun transientAdapterFailureIsRetriedForTheSameCommand() {
        val delegate = FakeCommandPort()
        var attempts = 0
        val port = object : BrigadierCommandAnalysisPort {
            override val reusableByText = true
            override fun analyze(request: CommandBatchAnalysisRequest): CompletionStage<CommandBatchAnalysis> =
                if (attempts++ == 0) CompletableFuture.failedFuture(IllegalStateException("temporarily unavailable"))
                else delegate.analyze(request)
        }
        val index = ProjectIndex(1)
        val coordinator = LanguageAnalysisCoordinator(
            { it.run() }, AnalyzeDocument(analyzer), UpdateIndexedDocument(index), port,
        )
        val file = path("data/demo/function/retry.mcfunction")
        val input = request(file, "function demo:retry")
        repeat(3) {
            val stamp = input.stamp.copy(documentVersion = it.toLong(), runtimeGeneration = 1)
            assertTrue(await(coordinator.analyzeAndIndex(input.copy(stamp = stamp))) is IndexUpdateResult.Applied)
        }
        assertEquals(2, attempts)
        assertEquals(
            "demo:retry",
            index.snapshot().referencesByFile.getValue(file).single().targetText
        )
    }

    @Test
    fun commandAdapterFailureLeavesParsedAnalysisUsable() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val coordinator = LanguageAnalysisCoordinator(
            executor = executor,
            analyzeDocument = AnalyzeDocument(analyzer),
            updateIndexedDocument = UpdateIndexedDocument(index),
            commandPort = object : BrigadierCommandAnalysisPort {
                override fun analyze(
                    request: CommandBatchAnalysisRequest
                ): CompletionStage<CommandBatchAnalysis> =
                    CompletableFuture.failedFuture(IllegalStateException("adapter down"))
            },
        )
        val path = path("data/demo/function/main.mcfunction")
        val result = await(coordinator.analyzeAndIndex(request(path, "function demo:foo")))
        assertTrue(result is IndexUpdateResult.Applied)
        val snapshot = index.snapshot()
        assertEquals(1, snapshot.declarationsById.size)
        assertTrue(snapshot.referencesByFile.getValue(path).isEmpty())
    }

    private class FakeCommandPort : BrigadierCommandAnalysisPort {

        override val reusableByText = true
        var lines = 0
        var batches: Int = 0
            private set

        override fun analyze(
            request: CommandBatchAnalysisRequest
        ): CompletionStage<CommandBatchAnalysis> {
            batches++
            lines += request.lines.size
            return CompletableFuture.completedFuture(
                CommandBatchAnalysis(
                    request.lines.map { line ->
                        val prefix = "function "
                        if (line.text.startsWith(prefix)) {
                            CommandLineAnalysis.Parsed(
                                arguments = listOf(
                                    CommandArgumentAnalysis(
                                        name = "name",
                                        kind = CommandArgumentKind.FUNCTION_OR_TAG,
                                        role = CommandArgumentRole.REFERENCE,
                                        relativeRange = TextRange(
                                            prefix.length,
                                            line.text.length,
                                        ),
                                        text = line.text.substring(prefix.length),
                                        acceptsTag = true,
                                    )
                                ),
                                cursor = line.text.length,
                            )
                        } else {
                            CommandLineAnalysis.Parsed(
                                arguments = emptyList(),
                                cursor = line.text.length,
                            )
                        }
                    }
                )
            )
        }

    }

    private fun request(path: WorkspacePath, text: String): ParseRequest {
        val stamp = AnalysisStamp.of(
            text = text,
            path = path,
            documentId = DocumentId("doc:$path"),
            documentVersion = 1,
            workspaceGeneration = 1,
            runtimeGeneration = null,
            profile = MinecraftVersionProfile.CURRENT_26_1_2,
        )
        return ParseRequest(stamp, DataPackFileClassifier().classify(path), text)
    }

    private fun path(value: String): WorkspacePath =
        WorkspacePath.parse(PackId.parse("pack")!!, value)!!

}

class FakeRuntimeLanguageDataPortTest {

    @Test
    fun fakeProviderExposesImmutableSnapshotsWithoutMinecraft() {
        val snapshot = RuntimeLanguageSnapshot.of(
            generation = 3,
            minecraftVersion = "26.1.2",
            dataPackFormat = PackFormat(101, 1),
            registries = emptyMap(),
            enabledPacks = EnabledPackSnapshot.of(
                listOf(
                    RuntimePackSnapshot(
                        runtimeId = "file/demo",
                        workspacePackId = "demo",
                        order = 0,
                        enabled = true,
                    )
                )
            ),
            commandTree = CommandTreeSnapshot.of(
                listOf("function", "execute"),
                2,
            ),
            capturedAtEpochMillis = 1L,
        )
        val provider = FakeRuntimeLanguageDataPort(snapshot)
        assertEquals(3, await(provider.capture()).generation)
        assertEquals(snapshot, provider.current())
        provider.invalidate()
        assertNull(provider.current())
    }

    private class FakeRuntimeLanguageDataPort(
        private var snapshot: RuntimeLanguageSnapshot?,
    ) : RuntimeLanguageDataPort {

        override fun capture(): CompletionStage<RuntimeLanguageSnapshot> =
            snapshot?.let { CompletableFuture.completedFuture(it) }
                ?: CompletableFuture.failedFuture(IllegalStateException("unavailable"))

        override fun current(): RuntimeLanguageSnapshot? =
            snapshot

        override fun invalidate() {
            snapshot = null
        }

    }

}
