package top.likoslupus.databench.language.diagnostics

import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.semantic.*

object Inspections {

    fun inspect(
        index: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot? = null,
        settings: InspectionSettings = InspectionSettings(),
        cancellation: CancellationToken = CancellationToken.NONE,
    ): List<Diagnostic> {
        cancellation.throwIfCancelled()
        val result = ArrayList<Diagnostic>()
        val used = HashSet<SymbolId>()
        var canProveUnused = index.status == IndexStatus.READY
        for (entry in index.files.values) {
            cancellation.throwIfCancelled()
            if (entry.stamp.workspaceGeneration != index.workspaceGeneration) {
                canProveUnused = false
                continue
            }
            if (!entry.referencesComplete && entry.descriptor.language != LanguageId.PLAIN_TEXT)
                canProveUnused = false
            if (entry.issues.isNotEmpty() || entry.schemaViolations.isNotEmpty()) result += document(
                entry
            )
            val snapshot = runtime?.takeIf {
                it.minecraftVersion == entry.stamp.minecraftVersion &&
                        (entry.stamp.runtimeGeneration == null ||
                                entry.stamp.runtimeGeneration == it.generation)
            }
            for (use in entry.registryUses) {
                val registry = snapshot?.registry(use.registryId) ?: continue
                if (use.id.canonical in (if (use.isTag) registry.tags.keys else registry.entries))
                    continue
                result += Diagnostic(
                    entry.path,
                    use.range,
                    DiagnosticSeverity.ERROR,
                    "reference.unresolved-resource",
                    "Unknown ${use.registryId} entry '${use.id}'.",
                    "Registry",
                    entry.stamp,
                    details = mapOf("registry" to use.registryId, "target" to use.id.canonical),
                )
            }
            if (index.status != IndexStatus.READY) continue
            val order = snapshot?.enabledPacks?.workspacePackOrder
            for (reference in entry.references) {
                cancellation.throwIfCancelled()
                when (val resolution = index.referenceResolution(reference, order)) {
                    is ReferenceResolution.Dynamic -> canProveUnused = false
                    is ReferenceResolution.Resolved -> used += resolution.declaration.symbolId
                    is ReferenceResolution.Ambiguous -> {
                        canProveUnused = false
                        if (reference.isTag) continue
                        result += Diagnostic(
                            entry.path,
                            reference.range,
                            DiagnosticSeverity.WARNING,
                            "reference.ambiguous",
                            "Multiple declarations of '${reference.targetText}'.",
                            "References",
                            entry.stamp,
                            details = mapOf("target" to reference.targetText),
                            related = resolution.candidates.map {
                                RelatedLocation(it.path, it.range, "Candidate")
                            },
                        )
                    }

                    is ReferenceResolution.Unresolved -> {
                        if (reference.range in entry.optionalReferences) continue
                        val diagnostic = unresolved(entry, reference, snapshot)
                        if (diagnostic != null) {
                            canProveUnused = false
                            result += diagnostic
                        }
                    }
                }
            }
        }
        if (canProveUnused) {
            for ((id, declarations) in index.declarationsById) {
                cancellation.throwIfCancelled()
                val candidate = declarations.singleOrNull() ?: continue
                if (candidate.kind != SymbolKind.FUNCTION || id in used) continue
                val entry = index.files.getValue(candidate.path)
                result += Diagnostic(
                    entry.path,
                    candidate.range,
                    DiagnosticSeverity.WARNING,
                    "function.unused",
                    "No indexed references to '${id.value.substringAfter(':')}'.",
                    "Project",
                    entry.stamp,
                    details = mapOf("target" to id.value.substringAfter(':')),
                )
            }
        }
        return result.mapNotNull(settings::apply).sortedWith(
            compareBy(
                { it.path.toString() },
                { it.range?.start ?: -1 },
                { it.severity },
                { it.code },
                { it.message }),
        )
    }

    private fun document(entry: FileIndexEntry): List<Diagnostic> =
        buildList {
            for (issue in entry.issues) {
                add(
                    Diagnostic(
                        entry.path,
                        issue.range,
                        issue.severity.toDiagnostic(),
                        issue.code,
                        issue.message,
                        issue.source,
                        entry.stamp,
                        related = listOfNotNull(issue.relatedRange?.let {
                            RelatedLocation(entry.path, it, "Related location")
                        }),
                        details = issue.details,
                    )
                )
            }
            for (violation in entry.schemaViolations) {
                add(
                    Diagnostic(
                        entry.path,
                        violation.range,
                        violation.severity.toDiagnostic(),
                        violation.code,
                        violation.message,
                        "Schema",
                        entry.stamp,
                        related = violation.relatedRanges.map {
                            RelatedLocation(entry.path, it, "Related location")
                        },
                        details = violation.details + ("pointer" to violation.path.pointer()),
                        quickFixIds = when (violation.code) {
                            "schema.missing-required" -> listOf("json.add-required")
                            "schema.unknown-property" -> listOf("json.remove-property")
                            else -> emptyList()
                        },
                    )
                )
            }
        }

    private fun unresolved(
        entry: FileIndexEntry,
        reference: SymbolReference,
        runtime: RuntimeLanguageSnapshot?,
    ): Diagnostic? {
        val target = reference.target ?: return null
        val kind = target.expectedKind
        val registryName =
            reference.registryId ?: target.registryId ?: "minecraft:${kind.name.lowercase()}"
        val registry = runtime?.registry(registryName)
        if (registry != null) {
            val known = if (reference.isTag) registry.tags.keys else registry.entries
            if (target.id.canonical in known) return null
        }
        val function = kind == SymbolKind.FUNCTION || kind == SymbolKind.FUNCTION_TAG
        if (!function &&
            registry == null &&
            target.id.namespace == ResourceId.DEFAULT_NAMESPACE
        )
            return null
        val code = when {
            reference.isTag -> "reference.unresolved-tag"
            function -> "reference.unresolved-function"
            else -> "reference.unresolved-resource"
        }
        val fixes = when (kind) {
            SymbolKind.FUNCTION -> listOf("function.create")
            SymbolKind.FUNCTION_TAG -> listOf("tag.create")
            else -> emptyList()
        }
        return Diagnostic(
            entry.path,
            reference.range,
            DiagnosticSeverity.WARNING,
            code,
            "Unresolved ${kind.name.lowercase().replace('_', ' ')} '${reference.targetText}'.",
            "References",
            entry.stamp,
            details = mapOf("target" to target.id.canonical, "kind" to kind.name),
            quickFixIds = fixes,
        )
    }

    private fun IssueSeverity.toDiagnostic() =
        DiagnosticSeverity.valueOf(name)

}
