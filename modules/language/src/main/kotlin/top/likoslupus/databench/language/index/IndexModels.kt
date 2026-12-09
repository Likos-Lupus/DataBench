package top.likoslupus.databench.language.index

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseIssue
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.semantic.*

enum class FileAnalysisStatus {

    PARSED,
    PARTIAL,
    UNSUPPORTED,
    FAILED,
    CANCELLED,

}

class FileIndexEntry private constructor(
    val path: WorkspacePath,
    val packId: PackId,
    val stamp: AnalysisStamp,
    val descriptor: ResourceFileDescriptor,
    declarations: List<SymbolDeclaration>,
    references: List<SymbolReference>,
    issues: List<ParseIssue>,
    val status: FileAnalysisStatus,
) {

    val declarations: List<SymbolDeclaration> = declarations.toList()
    val references: List<SymbolReference> = references.toList()
    val issues: List<ParseIssue> = issues.toList()

    val documentVersion: Long
        get() = stamp.documentVersion

    val contentHash: Long
        get() = stamp.contentHash

    val isEditorBacked: Boolean
        get() = stamp.documentId != null

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FileIndexEntry) return false
        return path == other.path &&
                packId == other.packId &&
                stamp == other.stamp &&
                descriptor == other.descriptor &&
                declarations == other.declarations &&
                references == other.references &&
                issues == other.issues &&
                status == other.status
    }

    override fun hashCode(): Int {
        var result = path.hashCode()
        result = 31 * result + packId.hashCode()
        result = 31 * result + stamp.hashCode()
        result = 31 * result + descriptor.hashCode()
        result = 31 * result + declarations.hashCode()
        result = 31 * result + references.hashCode()
        result = 31 * result + issues.hashCode()
        result = 31 * result + status.hashCode()
        return result
    }

    companion object {

        fun of(
            path: WorkspacePath,
            packId: PackId,
            stamp: AnalysisStamp,
            descriptor: ResourceFileDescriptor,
            declarations: List<SymbolDeclaration>,
            references: List<SymbolReference>,
            issues: List<ParseIssue>,
            status: FileAnalysisStatus,
        ): FileIndexEntry =
            FileIndexEntry(
                path = path,
                packId = packId,
                stamp = stamp,
                descriptor = descriptor,
                declarations = declarations.toList(),
                references = references.toList(),
                issues = issues.toList(),
                status = status,
            )

    }

}

data class FileDependency(
    val source: WorkspacePath,
    val target: SymbolId,
    val referenceKind: ReferenceKind,
    val range: TextRange,
)

enum class IndexStatus {

    IDLE,
    INDEXING,
    PARTIAL,
    READY,
    FAILED,

}

class IndexSnapshot private constructor(
    val revision: Long,
    val workspaceGeneration: Long,
    files: Map<WorkspacePath, FileIndexEntry>,
    declarationsById: Map<SymbolId, List<SymbolDeclaration>>,
    referencesByFile: Map<WorkspacePath, List<SymbolReference>>,
    val status: IndexStatus,
) {

    val files: Map<WorkspacePath, FileIndexEntry> = files.toMap()
    val declarationsById: Map<SymbolId, List<SymbolDeclaration>> =
        declarationsById.mapValues { it.value.toList() }
    val referencesByFile: Map<WorkspacePath, List<SymbolReference>> =
        referencesByFile.mapValues { it.value.toList() }

    val namespaces: Set<String>
        get() = files.values
                .mapNotNull { it.descriptor.namespace }
                .toSet()

    val packs: Set<PackId>
        get() = files.values.map { it.packId }.toSet()

    val dependenciesByFile: Map<WorkspacePath, List<FileDependency>>
        get() = referencesByFile.mapValues { (path, references) ->
            references.map { reference ->
                FileDependency(
                    source = path,
                    target = reference.symbolId,
                    referenceKind = reference.referenceKind,
                    range = reference.range,
                )
            }
        }

    fun declarations(id: SymbolId): List<SymbolDeclaration> =
        declarationsById[id].orEmpty()

    fun referenceResolution(
        reference: SymbolReference,
        enabledPackOrder: List<PackId>? = null,
    ): ReferenceResolution {
        if (reference.dynamic) {
            return ReferenceResolution.Dynamic(reference.symbolId)
        }
        val candidates = declarations(reference.symbolId)
                .filter { it.kind in reference.expectedKinds }
                .distinctBy { it.path to it.range }
        if (candidates.isEmpty()) {
            return ReferenceResolution.Unresolved(reference.symbolId)
        }
        if (candidates.size == 1) {
            return ReferenceResolution.Resolved(candidates.single())
        }
        if (enabledPackOrder != null) {
            val priorities = enabledPackOrder.withIndex().associate { it.value to it.index }
            val best = candidates
                    .mapNotNull { declaration ->
                        priorities[declaration.packId]?.let { declaration to it }
                    }
                    .maxByOrNull { it.second }
            if (best != null) {
                val bestPriority = best.second
                val bestDeclarations = candidates.filter {
                    priorities[it.packId] == bestPriority
                }
                if (bestDeclarations.size == 1) {
                    return ReferenceResolution.Resolved(bestDeclarations.single())
                }
            }
        }
        return ReferenceResolution.Ambiguous(candidates)
    }

    fun isEquivalentTo(other: IndexSnapshot): Boolean =
        workspaceGeneration == other.workspaceGeneration
                && files == other.files
                && declarationsById == other.declarationsById
                && referencesByFile == other.referencesByFile

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is IndexSnapshot) return false
        return revision == other.revision
                && workspaceGeneration == other.workspaceGeneration
                && files == other.files
                && declarationsById == other.declarationsById
                && referencesByFile == other.referencesByFile
                && status == other.status
    }

    override fun hashCode(): Int {
        var result = revision.hashCode()
        result = 31 * result + workspaceGeneration.hashCode()
        result = 31 * result + files.hashCode()
        result = 31 * result + declarationsById.hashCode()
        result = 31 * result + referencesByFile.hashCode()
        result = 31 * result + status.hashCode()
        return result
    }

    companion object {

        fun of(
            revision: Long,
            workspaceGeneration: Long,
            files: Map<WorkspacePath, FileIndexEntry>,
            status: IndexStatus = IndexStatus.READY,
        ): IndexSnapshot {
            require(revision >= 0) { "revision must not be negative" }
            require(workspaceGeneration >= 0) { "workspaceGeneration must not be negative" }
            val orderedFiles = files.toSortedMap(compareBy { it.toString() })
            val declarations = orderedFiles.values
                    .flatMap { it.declarations }
                    .groupBy { it.symbolId }
                    .mapValues { (_, value) ->
                        value.sortedWith(
                            compareBy(
                                { it.packId.value },
                                { it.path.toString() },
                                { it.range.start },
                                { it.range.end },
                            )
                        )
                    }
                    .toSortedMap(compareBy { it.value })
            val references = orderedFiles.entries.associate { (path, entry) ->
                path to entry.references.sortedWith(
                    compareBy(
                        { it.range.start },
                        { it.range.end },
                        { it.symbolId.value })
                )
            }
            return IndexSnapshot(
                revision = revision,
                workspaceGeneration = workspaceGeneration,
                files = orderedFiles.toMap(),
                declarationsById = declarations,
                referencesByFile = references,
                status = status,
            )
        }

    }

}

sealed interface IndexDelta {

    data class Added(val entry: FileIndexEntry) : IndexDelta

    data class Replaced(
        val previous: FileIndexEntry,
        val entry: FileIndexEntry,
    ) : IndexDelta

    data class Removed(val entry: FileIndexEntry) : IndexDelta

    data object Unchanged : IndexDelta

}

sealed interface IndexUpdateResult {

    data class Applied(
        val snapshot: IndexSnapshot,
        val delta: IndexDelta,
    ) : IndexUpdateResult

    data class Rejected(
        val reason: IndexRejection,
        val message: String,
    ) : IndexUpdateResult

}

enum class IndexRejection {

    STALE_WORKSPACE,
    STALE_DOCUMENT,
    NO_CONTRIBUTION,
    UNKNOWN_WORKSPACE,

}
