package top.likoslupus.databench.language.completion

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.semantic.ResourceId
import top.likoslupus.databench.language.semantic.SymbolKind

internal data class ExpectedResource(
    val kind: SymbolKind? = null,
    val registry: String? = null,
    val tags: Boolean = false,
) {

    fun complete(request: CompletionRequest, range: TextRange): Sequence<CompletionItem> =
        sequence {
            val namespaces = mutableSetOf<String>()
            if (kind != null) {
                for ((id, group) in request.index.declarationsById) {
                    request.cancellation.throwIfCancelled()
                    val first = group.firstOrNull() ?: continue
                    if (first.isTag && !tags) continue
                    if (first.kind != kind &&
                        !(kind == SymbolKind.FUNCTION && first.kind == SymbolKind.FUNCTION_TAG)
                    )
                        continue
                    val label = if (kind == SymbolKind.SCOREBOARD_OBJECTIVE) {
                        id.value.removePrefix("objective:")
                    } else {
                        val resource =
                            request.index.files[first.path]?.descriptor?.resourceId ?: continue
                        (if (first.isTag) "#" else "") + resource
                    }
                    val category = when {
                        first.isTag -> CompletionKind.TAG
                        kind == SymbolKind.FUNCTION -> CompletionKind.FUNCTION
                        kind == SymbolKind.SCOREBOARD_OBJECTIVE -> CompletionKind.OBJECTIVE
                        else -> CompletionKind.RESOURCE
                    }
                    if (category != CompletionKind.OBJECTIVE)
                        namespaces += label.substringBefore(':') + ":"
                    val active = group.maxBy {
                        request.runtime?.enabledPacks?.priorityOf(it.packId) ?: -1
                    }
                    val type = first.kind.name.lowercase().replace('_', ' ')
                    val origin = group.joinToString(", ", limit = 4) { it.path.toString() }
                    val signature = if (category == CompletionKind.FUNCTION) {
                        request.macroTarget(id)?.macroSignature?.let { " ($it)" }.orEmpty()
                    } else ""
                    yield(
                        CompletionItem(
                            label,
                            label,
                            range,
                            category,
                            "$type$signature · ${active.packId.value}",
                            "$label$signature · $type · $origin",
                            if (group.any { it.packId == request.path.packId }) 95 else 85,
                            "workspace",
                        )
                    )
                }
            }
            val snapshot = registry?.let { request.runtime?.registry(it) }
            if (snapshot != null) {
                for (tag in listOf(false, true)) {
                    if (tag && !tags) continue
                    val ids = if (tag) snapshot.tags.keys else snapshot.entries
                    for (id in ids) {
                        request.cancellation.throwIfCancelled()
                        val namespace = id.substringBefore(':')
                        val origin = if (namespace == "minecraft") "vanilla" else "mod · $namespace"
                        val marker = if (tag) "#" else ""
                        val label = marker + id
                        namespaces += marker + namespace + ":"
                        val category = if (tag) CompletionKind.TAG else CompletionKind.REGISTRY
                        val count = if (tag) " · ${snapshot.tags[id]?.size} entries" else ""
                        val detail = "${snapshot.id} · $origin$count"
                        yield(
                            CompletionItem(
                                label,
                                label,
                                range,
                                category,
                                detail,
                                "$label · $detail",
                                65,
                                "registry",
                            )
                        )
                    }
                }
            }
            if (!request.smart) {
                for (label in namespaces) {
                    yield(
                        CompletionItem(
                            label,
                            label,
                            range,
                            CompletionKind.NAMESPACE,
                            "namespace",
                            "Resources in ${label.removePrefix("#").removeSuffix(":")}",
                            30,
                            "namespace",
                        )
                    )
                }
            }
        }

    fun documentation(request: CompletionRequest, range: TextRange, raw: String): String? {
        val target = if (kind == SymbolKind.SCOREBOARD_OBJECTIVE) raw else {
            val id = ResourceId.parse(raw.removePrefix("#")) ?: return null
            (if (raw.startsWith('#')) "#" else "") + id.canonical
        }
        return complete(request, range).firstOrNull { it.label == target }?.documentation
    }

}
