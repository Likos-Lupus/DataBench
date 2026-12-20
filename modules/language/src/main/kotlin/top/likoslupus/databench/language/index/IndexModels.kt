package top.likoslupus.databench.language.index

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseIssue
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.mcfunction.MacroSegment
import top.likoslupus.databench.language.schema.SchemaViolation
import top.likoslupus.databench.language.semantic.*
import java.util.*

data class RegistryUse(
    val registryId: String,
    val id: ResourceId,
    val range: TextRange,
    val isTag: Boolean = false,
)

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
    schemaViolations: List<SchemaViolation>,
    val referencesComplete: Boolean,
    optionalReferences: Set<TextRange>,
    registryUses: List<RegistryUse>,
    macroParameters: List<MacroSegment.Placeholder>,
    val lines: LineIndex?,
) {

    val declarations: List<SymbolDeclaration> = declarations.toList()
    val references: List<SymbolReference> = references.toList()
    val issues: List<ParseIssue> = issues.toList()
    val schemaViolations: List<SchemaViolation> = schemaViolations.toList()
    val optionalReferences: Set<TextRange> = optionalReferences.toSet()
    val registryUses: List<RegistryUse> = registryUses.toList()
    val macroParameters: List<MacroSegment.Placeholder> = macroParameters.toList()
    val macroParameterNames: Set<String> = macroParameters.mapTo(linkedSetOf()) { it.name }
    val macroSignature: String =
        macroParameterNames.joinToString(", ", limit = 8, truncated = "…") {
            "$(" + it.take(48) + ")"
        }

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
                schemaViolations == other.schemaViolations &&
                referencesComplete == other.referencesComplete &&
                optionalReferences == other.optionalReferences &&
                registryUses == other.registryUses &&
                macroParameters == other.macroParameters &&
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
        result = 31 * result + schemaViolations.hashCode()
        result = 31 * result + referencesComplete.hashCode()
        result = 31 * result + optionalReferences.hashCode()
        result = 31 * result + registryUses.hashCode()
        result = 31 * result + macroParameters.hashCode()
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
            schemaViolations: List<SchemaViolation> = emptyList(),
            referencesComplete: Boolean = false,
            optionalReferences: Set<TextRange> = emptySet(),
            registryUses: List<RegistryUse> = emptyList(),
            macroParameters: List<MacroSegment.Placeholder> = emptyList(),
            lines: LineIndex? = null,
        ): FileIndexEntry =
            FileIndexEntry(
                path = path,
                packId = packId,
                stamp = stamp,
                descriptor = descriptor,
                declarations = declarations,
                references = references,
                issues = issues,
                schemaViolations = schemaViolations,
                referencesComplete = referencesComplete,
                optionalReferences = optionalReferences,
                registryUses = registryUses,
                macroParameters = macroParameters,
                lines = lines,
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
    private val fileTable: IndexTable<WorkspacePath, FileIndexEntry>,
    private val symbolTable: IndexTable<SymbolId, List<SymbolDeclaration>>,
    private val referenceTable: IndexTable<WorkspacePath, List<SymbolReference>>,
    private val usagesById: IndexTable<SymbolId, List<SymbolReference>>,
    val status: IndexStatus,
) {

    val files: Map<WorkspacePath, FileIndexEntry> = Collections.unmodifiableMap(fileTable)
    val declarationsById: Map<SymbolId, List<SymbolDeclaration>> =
        Collections.unmodifiableMap(symbolTable)
    val referencesByFile: Map<WorkspacePath, List<SymbolReference>> =
        Collections.unmodifiableMap(referenceTable)

    internal fun withStatus(status: IndexStatus) =
        IndexSnapshot(
            revision + 1,
            workspaceGeneration,
            fileTable,
            symbolTable,
            referenceTable,
            usagesById,
            status
        )

    internal fun change(previous: FileIndexEntry?, next: FileIndexEntry?): IndexSnapshot {
        val path = next?.path ?: requireNotNull(previous).path
        val symbols = mutableMapOf<SymbolId, List<SymbolDeclaration>?>()
        if (previous?.declarations != next?.declarations) {
            val replacements = next?.declarations.orEmpty().groupBy { it.symbolId }
            val affected = previous?.declarations.orEmpty().mapTo(mutableSetOf()) { it.symbolId }
            affected.addAll(replacements.keys)
            for (id in affected) {
                val others = declarations(id).filterNot { it.path == path }
                val values = others + replacements[id].orEmpty()
                symbols[id] = if (values.isEmpty()) null else values.sortedWith(declarationOrder)
            }
        }
        val references = if (previous?.references == next?.references) referenceTable else {
            referenceTable.changing(mapOf(path to next?.references?.sortedWith(referenceOrder)))
        }
        val usages =
            if (references === referenceTable && previous?.status == next?.status) usagesById
            else replaceUsages(path, previous, next, references)
        return IndexSnapshot(
            revision + 1,
            workspaceGeneration,
            fileTable.changing(mapOf(path to next)),
            symbolTable.changing(symbols),
            references,
            usages,
            status,
        )
    }

    private fun replaceUsages(
        path: WorkspacePath,
        previous: FileIndexEntry?,
        next: FileIndexEntry?,
        references: Map<WorkspacePath, List<SymbolReference>>,
    ): IndexTable<SymbolId, List<SymbolReference>> {
        val additions = HashMap<SymbolId, MutableList<SymbolReference>>()
        if (next != null) collectUsages(next, references.getValue(path), additions)
        val affected = previous?.references.orEmpty().mapTo(mutableSetOf()) { it.symbolId }
        affected.addAll(additions.keys)
        if (affected.isEmpty()) return usagesById
        val changes = HashMap<SymbolId, List<SymbolReference>?>()
        for (id in affected) {
            val others = usagesById[id].orEmpty().filterTo(mutableListOf()) { it.path != path }
            val incoming = additions[id]
            if (incoming != null) {
                val insertion = others.binarySearchBy(path.toString()) { it.path.toString() }.inv()
                others.addAll(insertion, incoming)
            }
            changes[id] = others.ifEmpty { null }
        }
        return usagesById.changing(changes)
    }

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

    fun usageCount(declaration: SymbolDeclaration, enabledPackOrder: List<PackId>? = null): Int =
        matchingUsages(declaration, enabledPackOrder).count()

    fun usages(
        declaration: SymbolDeclaration,
        enabledPackOrder: List<PackId>? = null,
        limit: Int = Int.MAX_VALUE,
    ): List<SymbolReference> =
        matchingUsages(declaration, enabledPackOrder).take(limit).toList()

    private fun matchingUsages(
        declaration: SymbolDeclaration,
        enabledPackOrder: List<PackId>?,
    ): Sequence<SymbolReference> {
        val references = usagesById[declaration.symbolId] ?: return emptySequence()
        val matches = mutableMapOf<Set<SymbolKind>, Boolean>()
        return references.asSequence().filter { reference ->
            matches.getOrPut(reference.expectedKinds) {
                when (val resolution = referenceResolution(reference, enabledPackOrder)) {
                    is ReferenceResolution.Resolved -> resolution.declaration == declaration
                    is ReferenceResolution.Ambiguous -> declaration in resolution.candidates
                    else -> false
                }
            }
        }
    }

    fun referenceResolution(
        reference: SymbolReference,
        enabledPackOrder: List<PackId>? = null,
    ): ReferenceResolution {
        if (reference.dynamic) {
            return ReferenceResolution.Dynamic(reference.symbolId)
        }
        val definitions = declarations(reference.symbolId)
        if (definitions.isEmpty()) return ReferenceResolution.Unresolved(reference.symbolId)
        if (definitions.size == 1) {
            val only = definitions.single()
            return if (only.kind in reference.expectedKinds) ReferenceResolution.Resolved(only)
            else ReferenceResolution.Unresolved(reference.symbolId)
        }
        val candidates = definitions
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

        private val declarationOrder = compareBy<SymbolDeclaration>(
            { it.packId.value },
            { it.path.toString() },
            { it.range.start },
            { it.range.end },
        )
        private val referenceOrder = compareBy<SymbolReference>(
            { it.range.start },
            { it.range.end },
            { it.symbolId.value },
        )

        private fun collectUsages(
            file: FileIndexEntry,
            references: List<SymbolReference>,
            usages: MutableMap<SymbolId, MutableList<SymbolReference>>,
        ) {
            if (references.isEmpty() || file.status == FileAnalysisStatus.FAILED ||
                file.status == FileAnalysisStatus.CANCELLED ||
                !WorkspacePathRules.isEditableTextFile(file.path)
            ) return
            for (reference in references) {
                if (reference.dynamic) continue
                val bucket = usages.getOrPut(reference.symbolId) { mutableListOf() }
                val last = bucket.lastOrNull()
                if (last?.path == file.path && last.range == reference.range) continue
                bucket.add(reference)
            }
        }

        fun of(
            revision: Long,
            workspaceGeneration: Long,
            files: Map<WorkspacePath, FileIndexEntry>,
            status: IndexStatus = IndexStatus.READY,
        ): IndexSnapshot {
            require(revision >= 0) { "revision must not be negative" }
            require(workspaceGeneration >= 0) { "workspaceGeneration must not be negative" }
            val orderedFiles = IndexTable.of(files)
            val declarations = LinkedHashMap<SymbolId, MutableList<SymbolDeclaration>>(files.size)
            val usages = LinkedHashMap<SymbolId, MutableList<SymbolReference>>()
            val references = orderedFiles.transformValues { file ->
                for (declaration in file.declarations) {
                    declarations.getOrPut(declaration.symbolId) { ArrayList(1) }.add(declaration)
                }
                val sorted = file.references.sortedWith(referenceOrder)
                collectUsages(file, sorted, usages)
                sorted
            }
            declarations.replaceAll { _, values ->
                if (values.size > 1) values.sortWith(declarationOrder)
                Collections.unmodifiableList(values)
            }
            return IndexSnapshot(
                revision = revision,
                workspaceGeneration = workspaceGeneration,
                fileTable = orderedFiles,
                symbolTable = IndexTable.of<SymbolId, List<SymbolDeclaration>>(declarations),
                referenceTable = references,
                usagesById = IndexTable.of<SymbolId, List<SymbolReference>>(usages),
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
