package top.likoslupus.databench.language.semantic

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.document.ResourceKind

@JvmInline
value class SymbolId(val value: String) {

    init {
        require(value.isNotBlank()) { "SymbolId must not be blank" }
    }

    override fun toString(): String =
        value

    companion object {

        fun pack(packId: PackId): SymbolId =
            SymbolId("pack:${packId.value}")

        fun namespace(name: String): SymbolId =
            SymbolId("namespace:$name")

        fun resource(kind: SymbolKind, id: ResourceId): SymbolId =
            SymbolId("${kind.name.lowercase()}:${id.canonical}")

        fun function(id: ResourceId): SymbolId =
            resource(SymbolKind.FUNCTION, id)

        fun tag(kind: SymbolKind, id: ResourceId): SymbolId =
            SymbolId("tag:${kind.name.lowercase()}:${id.canonical}")

        fun objective(name: String): SymbolId =
            SymbolId("objective:$name")

    }

}

enum class SymbolKind {

    PACK,
    NAMESPACE,
    FUNCTION,
    FUNCTION_TAG,
    ADVANCEMENT,
    RECIPE,
    LOOT_TABLE,
    PREDICATE,
    ITEM_MODIFIER,
    DAMAGE_TYPE,
    ENCHANTMENT,
    ENCHANTMENT_PROVIDER,
    SCOREBOARD_OBJECTIVE,

}

enum class ReferenceKind {

    FUNCTION_CALL,
    TAG_ENTRY,
    RESOURCE_REFERENCE,
    OBJECTIVE_REFERENCE,
    OBJECTIVE_DECLARATION,

}

sealed interface SourceVersion {

    data class Editor(
        val documentId: DocumentId,
        val documentVersion: Long,
    ) : SourceVersion

    data class File(
        val contentHash: Long,
    ) : SourceVersion

}

data class SymbolDeclaration(
    val symbolId: SymbolId,
    val kind: SymbolKind,
    val path: WorkspacePath,
    val packId: PackId,
    val range: TextRange,
    val sourceVersion: SourceVersion,
    val resourceKind: ResourceKind,
    val isTag: Boolean = false,
) {

    init {
        require(path.packId == packId) { "declaration path and pack must match" }
    }

}

data class SymbolReference(
    val symbolId: SymbolId,
    val expectedKinds: Set<SymbolKind>,
    val path: WorkspacePath,
    val packId: PackId,
    val range: TextRange,
    val targetText: String,
    val referenceKind: ReferenceKind,
    val sourceVersion: SourceVersion,
    val target: ResourceReference? = null,
    val isTag: Boolean = false,
    val registryId: String? = null,
    val dynamic: Boolean = false,
) {

    init {
        require(expectedKinds.isNotEmpty()) { "reference must expect at least one symbol kind" }
        require(path.packId == packId) { "reference path and pack must match" }
    }

}

sealed interface ReferenceResolution {

    data class Resolved(val declaration: SymbolDeclaration) : ReferenceResolution

    data class Ambiguous(val candidates: List<SymbolDeclaration>) : ReferenceResolution

    data class Unresolved(val symbolId: SymbolId) : ReferenceResolution

    data class Dynamic(val symbolId: SymbolId) : ReferenceResolution

}
