package top.likoslupus.databench.tooling

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.refactor.RefactorRequest
import top.likoslupus.databench.application.refactor.RefactoringService
import top.likoslupus.databench.application.refactor.WorkspaceEdit
import top.likoslupus.databench.core.document.*
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.VersionedResourceLayout
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import java.security.MessageDigest
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletableFuture.completedFuture

internal class Source(val text: String, val version: Int? = null) {

    val lines = LineIndex.of(text)
    val size = text.encodeToByteArray(throwOnInvalidSequence = true).size

    init {
        require(size <= MAX_FILE) { "Document exceeds size limit" }
    }

    fun position(offset: Int) =
        mapOf("line" to lines.lineOf(offset), "character" to lines.columnOf(offset))

    fun range(range: TextRange) =
        mapOf("start" to position(range.start), "end" to position(range.end))

    fun edit(edit: TextEdit) =
        mapOf("range" to range(edit.range), "newText" to edit.text)

    fun offset(position: JsonObject): Int {
        val line = position.integer("line")
        val character = position.integer("character")
        require(line in 0 until lines.lineCount && character >= 0) { "Invalid document position" }
        val offset = lines.offsetOf(line, character)
        require(TextBoundaries.normalizeToCodePoint(text, offset) == offset) {
            "Position splits a surrogate pair"
        }
        return offset
    }

    fun replace(change: JsonObject, nextVersion: Int): Source {
        val range = change["range"]?.obj() ?: return Source(change.string("text"), nextVersion)
        val start = offset(range["start"].obj())
        val end = offset(range["end"].obj())
        require(start <= end) { "Invalid change range" }
        return Source(text.replaceRange(start, end, change.string("text")), nextVersion)
    }

}

internal class PackProject(
    pack: ExternalPack,
    val runtime: RuntimeLanguageSnapshot? = null,
    val profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
) {

    val root = WorkspacePath.packRoot(pack.id)
    private val analyzer = DocumentAnalyzer(
        DataPackFileClassifier(requireNotNull(VersionedResourceLayout.forProfile(profile)))
    )
    private val sources = pack.documents().mapValuesTo(linkedMapOf()) { Source(it.value) }
    private val files = sources.mapValuesTo(linkedMapOf()) { (path, source) ->
        analyze(path, source)
    }

    var index = IndexSnapshot.of(0, 0, files)
        private set

    var diagnostics = Inspections.inspect(index, runtime)
        private set

    fun source(path: WorkspacePath): Source =
        requireNotNull(sources[path]) { "Unknown project file" }

    fun update(path: WorkspacePath, source: Source?) {
        require(root.packId == path.packId)
        if (source == null) {
            sources.remove(path)
            files.remove(path)
        } else {
            require(path in sources || sources.size < MAX_ENTRIES)
            val previousSize = sources[path]?.size ?: 0
            val totalSize = sources.values.sumOf { it.size } - previousSize + source.size
            require(totalSize <= MAX_TOTAL)
            files[path] = analyze(path, source)
            sources[path] = source
        }
        index = IndexSnapshot.of(index.revision + 1, 0, files)
        diagnostics = Inspections.inspect(index, runtime)
    }

    fun diagnostic(issue: Diagnostic): JsonObject =
        mapOf(
            "range" to source(issue.path).range(issue.range ?: TextRange.caret(0)),
            "severity" to issue.severity.ordinal + 1,
            "code" to issue.code,
            "source" to issue.source,
            "message" to issue.message,
        )

    fun rename(path: WorkspacePath, name: String): WorkspaceEdit {
        val request = RefactorRequest.Rename(path, name)
        val preview = RefactoringService(SnapshotPort(root, sources)).preview(index, request)
                .toCompletableFuture()
                .join()
        require(preview.conflicts.isEmpty()) {
            (preview.conflicts + preview.warnings).firstOrNull() ?: "Unsafe rename"
        }
        return preview
    }

    private fun analyze(path: WorkspacePath, source: Source): FileIndexEntry {
        val stamp = AnalysisStamp.of(
            text = source.text,
            path = path,
            documentId = source.version?.let { DocumentId(path.toString()) },
            documentVersion = source.version?.toLong()?.coerceAtLeast(0L) ?: 0L,
            workspaceGeneration = 0L,
            runtimeGeneration = runtime?.generation,
            profile = profile,
        )
        val result = analyzer.analyze(ParseRequest(stamp, analyzer.classify(path), source.text))
        return requireNotNull(result.fileEntry) { "Cannot analyze $path" }
    }

}

private class SnapshotPort(
    root: WorkspacePath,
    private val files: Map<WorkspacePath, Source>,
) : WorkspacePort {

    private val pack = FileEntry(root, root.packId.value, EntryKind.DIRECTORY, PackKind.DIRECTORY)
    private val children = buildMap<WorkspacePath, FileEntry> {
        for (file in files.keys) {
            var node = file
            while (!node.isPackRoot && node !in this) {
                val kind = if (node == file) EntryKind.FILE else EntryKind.DIRECTORY
                put(node, FileEntry(node, requireNotNull(node.fileName), kind))
                node = requireNotNull(node.parent())
            }
        }
    }.values.groupBy { it.path.parent() }

    override fun listRoot() =
        completedFuture(listOf(pack))

    override fun list(path: WorkspacePath) =
        completedFuture(children[path].orEmpty())

    override fun read(path: WorkspacePath): CompletableFuture<FileContent> {
        val source = files.getValue(path)
        val hash = MessageDigest.getInstance("SHA-256")
                .digest(source.text.encodeToByteArray())
                .toHexString()
        val stamp = FileStamp.Present(source.size.toLong(), source.version?.toLong() ?: 0L, hash)
        return completedFuture(FileContent(path, source.text, stamp, readOnly = false))
    }

    private fun denied() =
        completedFuture<WriteResult>(WriteResult.Failure(WorkspaceError.ReadOnly()))

    override fun write(path: WorkspacePath, content: ByteArray, expected: FileStamp) =
        denied()

    override fun create(path: WorkspacePath, content: ByteArray) =
        denied()

    override fun createPack(packId: PackId, metadata: ByteArray) =
        denied()

    override fun delete(path: WorkspacePath, expected: FileStamp) =
        denied()

    override fun rename(source: WorkspacePath, target: WorkspacePath, expected: FileStamp) =
        denied()

    override fun close() = Unit

}
