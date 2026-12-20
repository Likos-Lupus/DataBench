package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.semantic.ReferenceResolution
import top.likoslupus.databench.language.semantic.SymbolId
import top.likoslupus.databench.language.semantic.SymbolKind
import top.likoslupus.databench.language.semantic.SymbolReference
import top.likoslupus.databench.presentation.settings.EditorSettings

enum class SemanticKind {

    FUNCTION,
    TAG,
    OBJECTIVE,
    RESOURCE,
    MACRO_PARAMETER,
    AMBIGUOUS,
    UNRESOLVED,

}

data class SemanticSpan(val range: TextRange, val kind: SemanticKind, val identity: String? = null)

internal val SymbolReference.navigationRange: TextRange
    get() = if (path.fileName?.endsWith(".json") == true && range.length >= targetText.length + 2) {
        TextRange(range.start + 1, range.end - 1)
    } else {
        range
    }

enum class EditorNavigation {

    DEFINITION,
    USAGES,

}

sealed interface EditorTarget {

    val range: TextRange

}

data class EditorLink(
    val action: EditorNavigation,
    val symbol: SymbolId,
    override val range: TextRange,
    val label: String,
    val definitionPath: String? = null,
) : EditorTarget {

    fun usages(): EditorLink =
        if (action == EditorNavigation.DEFINITION)
            copy(action = EditorNavigation.USAGES)
        else this

}

data class UsageHint(val link: EditorLink, val count: Int)

data class EditorAnalysis(
    val version: Long = -1L,
    val spans: Map<Int, List<SemanticSpan>> = emptyMap(),
    val diagnostics: Map<Int, List<Diagnostic>> = emptyMap(),
    val inlays: Map<Int, String> = emptyMap(),
    val macroHints: Map<Int, String> = emptyMap(),
    val links: Map<Int, List<EditorLink>> = emptyMap(),
    val usageHints: Map<Int, List<UsageHint>> = emptyMap(),
) {

    fun inlay(line: Int, settings: EditorSettings): String? {
        if (!settings.showInlayHints) return null
        val context = inlays[line]
        val macro = if (settings.showMacroHints) macroHints[line] else null
        return when {
            macro == null -> context
            context == null -> macro
            else -> "$macro  ·  $context"
        }
    }

    fun usages(line: Int, settings: EditorSettings): List<UsageHint> =
        if (settings.showInlayHints && settings.showCodeVision) {
            usageHints[line].orEmpty()
        } else {
            emptyList()
        }

    companion object {

        val EMPTY = EditorAnalysis()

        internal fun of(
            version: Long,
            lines: LineIndex,
            entry: FileIndexEntry,
            index: IndexSnapshot,
            diagnostics: List<Diagnostic>,
            enabledPackOrder: List<PackId>? = null,
        ): EditorAnalysis {
            val problems = diagnostics.filter { issue ->
                issue.path == entry.path && (issue.stamp == null || issue.stamp == entry.stamp) &&
                        (issue.range?.end ?: Int.MAX_VALUE) <= lines.length
            }
            val unresolved =
                problems.filter { it.code.startsWith("reference.unresolved-") }.mapTo(HashSet()) {
                    it.range
                }
            val origins = mutableMapOf<Int, MutableSet<String>>()
            val macros = mutableMapOf<Int, MutableSet<String>>()
            val links = mutableListOf<EditorLink>()
            val usages = mutableListOf<UsageHint>()
            fun hint(
                range: TextRange,
                label: String,
                target: MutableMap<Int, MutableSet<String>> = origins,
            ) {
                val labels = target.getOrPut(lines.lineOf(range.start)) { linkedSetOf() }
                if (labels.size < 3) labels.add(label)
            }

            val spans = buildList {
                for (declaration in entry.declarations) {
                    if (declaration.range.end > lines.length) continue
                    val id = declaration.symbolId
                    val label = (if (declaration.isTag) "#" else "") + id.value.removePrefix("tag:")
                            .substringAfter(':')
                    val link = EditorLink(EditorNavigation.USAGES, id, declaration.range, label)
                    if (!declaration.range.isEmpty) links += link
                    val count = index.usageCount(declaration, enabledPackOrder)
                    if (count > 0) usages += UsageHint(link, count)
                    if (declaration.kind == SymbolKind.SCOREBOARD_OBJECTIVE &&
                        !declaration.range.isEmpty
                    ) {
                        add(SemanticSpan(declaration.range, SemanticKind.OBJECTIVE, id.value))
                    }
                }
                for (reference in entry.references) {
                    if (reference.range.end > lines.length || reference.dynamic) continue
                    val resolution = index.referenceResolution(reference, enabledPackOrder)
                    if (resolution is ReferenceResolution.Resolved ||
                        resolution is ReferenceResolution.Ambiguous
                    ) {
                        val path = (resolution as? ReferenceResolution.Resolved)?.declaration?.path
                        links += EditorLink(
                            EditorNavigation.DEFINITION,
                            reference.symbolId,
                            reference.navigationRange,
                            reference.targetText,
                            path?.toString(),
                        )
                    }
                    val kind = when {
                        reference.range in unresolved -> SemanticKind.UNRESOLVED
                        resolution is ReferenceResolution.Ambiguous -> SemanticKind.AMBIGUOUS
                        resolution !is ReferenceResolution.Resolved -> continue
                        reference.isTag -> SemanticKind.TAG
                        SymbolKind.FUNCTION in reference.expectedKinds -> SemanticKind.FUNCTION
                        SymbolKind.SCOREBOARD_OBJECTIVE in reference.expectedKinds ->
                            SemanticKind.OBJECTIVE

                        else -> SemanticKind.RESOURCE
                    }
                    val span = if (kind == SemanticKind.UNRESOLVED) {
                        reference.range
                    } else {
                        reference.navigationRange
                    }
                    add(SemanticSpan(span, kind, reference.symbolId.value))
                    if (resolution is ReferenceResolution.Resolved &&
                        kind != SemanticKind.UNRESOLVED
                    ) {
                        if (resolution.declaration.packId != entry.packId ||
                            index.declarations(reference.symbolId).size > 1
                        ) {
                            hint(reference.range, "→ " + resolution.declaration.packId.value)
                        }
                        val signature = index.files[resolution.declaration.path]?.macroSignature
                        if (!signature.isNullOrEmpty()) hint(reference.range, signature, macros)
                    } else if (resolution is ReferenceResolution.Ambiguous) {
                        hint(
                            reference.range,
                            "→ " + resolution.candidates.joinToString(
                                " | ",
                                limit = 3,
                                truncated = "…",
                            ) {
                                it.packId.value
                            },
                        )
                    }
                }
                entry.registryUses.forEach { use ->
                    if (use.range.end <= lines.length) {
                        val kind = when {
                            use.range in unresolved -> SemanticKind.UNRESOLVED
                            use.isTag -> SemanticKind.TAG
                            else -> SemanticKind.RESOURCE
                        }
                        add(SemanticSpan(use.range, kind, use.registryId + ":" + use.id.canonical))
                        if (kind != SemanticKind.UNRESOLVED) hint(use.range, use.registryId)
                    }
                }
                entry.macroParameters.forEachIndexed { i, parameter ->
                    if (parameter.range.end <= lines.length) {
                        add(
                            SemanticSpan(
                                parameter.range,
                                SemanticKind.MACRO_PARAMETER,
                                "macro:" + parameter.name,
                            )
                        )
                        if (i == 0) hint(parameter.range, entry.macroSignature, macros)
                    }
                }
            }
            return EditorAnalysis(
                version,
                spans.sortedBy { it.range }.groupBy { lines.lineOf(it.range.start) },
                problems.sortedBy { it.severity }.groupBy {
                    lines.lineOf(requireNotNull(it.range).start)
                },
                origins.filterValues { it.size <= 2 }.mapValues { it.value.joinToString("  ·  ") },
                macros.filterValues { it.size <= 2 }.mapValues { it.value.joinToString("  ·  ") },
                links.sortedBy { it.range }.groupBy { lines.lineOf(it.range.start) },
                usages.groupBy { lines.lineOf(it.link.range.start) },
            )
        }

    }

}
