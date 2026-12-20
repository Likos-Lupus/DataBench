package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.workspace.OpenDocumentResult
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.index.FileAnalysisStatus
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.semantic.ReferenceKind
import top.likoslupus.databench.language.semantic.ReferenceResolution
import top.likoslupus.databench.language.semantic.SymbolId
import top.likoslupus.databench.language.semantic.SymbolReference
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.navigationRange
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.UiText
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

internal enum class CallDirection {

    BOTH,
    INCOMING,
    OUTGOING,

}

internal class NavigationQuery(
    val symbol: SymbolId? = null,
    val declaration: WorkspacePath? = null,
    val hierarchy: Boolean = false,
    val direction: CallDirection = CallDirection.BOTH,
) {

    val label = when (direction) {
        CallDirection.INCOMING -> "→ " + symbol?.value
        CallDirection.OUTGOING -> symbol?.value + " →"
        CallDirection.BOTH -> symbol?.value ?: "TODO · FIXME"
    }

    var cache = emptyMap<WorkspacePath, FileMatches>()

    @Volatile
    var ticket = 0L

    fun outgoing(path: WorkspacePath) =
        hierarchy && direction != CallDirection.INCOMING && path == declaration

    fun includes(file: FileIndexEntry): Boolean {
        if (!hierarchy || outgoing(file.path)) return true
        if (direction == CallDirection.OUTGOING) return false
        return file.references.any {
            it.referenceKind == ReferenceKind.FUNCTION_CALL && it.symbolId == symbol
        }
    }

}

internal data class FileMatches(
    val entry: FileIndexEntry,
    val hash: Long,
    val items: List<Occurrence>,
)

internal data class Occurrence(
    val range: TextRange,
    val reference: SymbolReference?,
    val location: String,
    val preview: String,
    val marker: String?,
)

internal class ProjectSearch(
    private val index: IndexSnapshot,
    private val query: NavigationQuery,
    private val packOrder: List<PackId>?,
    private val opened: Map<WorkspacePath, String>,
    private val worker: Executor,
    private val read: (WorkspacePath) -> CompletionStage<OpenDocumentResult>,
    private val stale: () -> Boolean,
) {

    private val previous = query.cache
    val cache = mutableMapOf<WorkspacePath, FileMatches>()
    private val files = index.files.values.iterator()
    private val result = CompletableFuture<List<SearchResult>>()
    private val pattern = query.symbol?.let(::textPattern) ?: markers
    private val semantic = mutableListOf<Row>()
    private val candidates = mutableListOf<Row>()

    private data class Row(val group: Int, val kind: String, val result: SearchResult)

    fun run(): CompletionStage<List<SearchResult>> {
        schedule { advance() }
        return result
    }

    private fun schedule(block: () -> Unit) {
        try {
            worker.execute {
                try {
                    if (stale() || Thread.currentThread().isInterrupted) result.cancel(false)
                    else block()
                } catch (error: Exception) {
                    result.completeExceptionally(error)
                }
            }
        } catch (error: RejectedExecutionException) {
            result.completeExceptionally(error)
        }
    }

    private fun advance() {
        while (files.hasNext()) {
            if (stale() || Thread.currentThread().isInterrupted) {
                result.cancel(false)
                return
            }
            val file = files.next()
            if (!query.includes(file)) continue
            if (file.status == FileAnalysisStatus.FAILED ||
                file.status == FileAnalysisStatus.CANCELLED ||
                !WorkspacePathRules.isEditableTextFile(file.path)
            ) continue
            val editorText = opened[file.path]
            val cached = previous[file.path]
            when {
                editorText != null -> consume(file, editorText)
                file.isEditorBacked -> continue
                cached?.entry === file -> collect(cached)
                else -> {
                    val pending = try {
                        read(file.path).toCompletableFuture()
                    } catch (_: Exception) {
                        continue
                    }
                    if (pending.isDone) {
                        val loaded = runCatching { pending.getNow(null) }.getOrNull()
                        if (loaded is OpenDocumentResult.Opened) consume(file, loaded.document.text)
                        continue
                    }
                    pending.whenComplete { loaded, _ ->
                        schedule {
                            if (loaded is OpenDocumentResult.Opened)
                                consume(file, loaded.document.text)
                            advance()
                        }
                    }
                    return
                }
            }
        }
        val order = compareBy<Row>(
            { it.group },
            { it.result.path.toString() },
            { it.kind },
            { it.result.range },
        )
        result.complete((semantic + candidates).sortedWith(order).map { it.result })
    }

    private fun consume(file: FileIndexEntry, text: String) {
        val hash = AnalysisStamp.contentHash(text)
        if (hash != file.contentHash && (query.symbol != null || file.path !in opened)) return
        val existing = previous[file.path]
        if (existing?.entry === file && existing.hash == hash) return collect(existing)
        val found = sortedMapOf<TextRange, SymbolReference?>()
        if (query.symbol != null) {
            for (ref in file.references) {
                if (query.hierarchy && ref.referenceKind != ReferenceKind.FUNCTION_CALL) continue
                if (ref.symbolId != query.symbol && !query.outgoing(file.path)) continue
                if (ref.range.end <= text.length) found[ref.navigationRange] = ref
                if (found.size >= MAX_MATCHES) break
            }
        }
        if (query.outgoing(file.path) && file.path.fileName?.endsWith(".mcfunction") == true) {
            for (match in dynamicCalls.findAll(text)) {
                if (found.size >= MAX_MATCHES || stale()) break
                val token = match.groups[1] ?: continue
                if ("$(" !in token.value) continue
                found.putIfAbsent(TextRange(token.range.first, token.range.last + 1), null)
            }
        } else if (!query.hierarchy) {
            val occupied = if (query.symbol == null) {
                emptyList()
            } else {
                val ranges = file.references.map { it.range } + file.declarations.map { it.range }
                ranges.filterNot { it.isEmpty }.sorted()
            }
            var next = 0
            for (match in pattern.findAll(text)) {
                if (found.size + candidates.size >= MAX_MATCHES || stale()) break
                val range = TextRange(match.range.first, match.range.last + 1)
                while (next < occupied.size && occupied[next].end <= range.start) next++
                if (next < occupied.size && occupied[next].start < range.end) continue
                found[range] = null
            }
        }
        var cursor = 0
        var line = 1
        var lineStart = 0
        val items = found.map { (range, ref) ->
            while (cursor < range.start) {
                val char = text[cursor++]
                if (char == '\r' || char == '\n') {
                    if (char == '\r' && text.getOrNull(cursor) == '\n') cursor++
                    line++
                    lineStart = cursor
                }
            }
            val start = maxOf(lineStart, range.start - 60)
            var end = range.start
            while (end < text.length &&
                end < range.start + 120 &&
                text[end] != '\r' &&
                text[end] != '\n'
            ) end++
            val preview = text.substring(start, end).trim().replace('\t', ' ')
            val marker = if (query.symbol == null)
                text.substring(range.start, range.end).uppercase()
            else null
            Occurrence(
                range,
                ref,
                "${file.path.fileName}:$line:${range.start - lineStart + 1}",
                preview,
                marker,
            )
        }
        collect(FileMatches(file, hash, items))
    }

    private fun collect(matches: FileMatches) {
        val entry = matches.entry
        if (matches.hash == entry.contentHash && cache.size < MAX_FILES &&
            semantic.size + candidates.size + matches.items.size < MAX_MATCHES
        ) {
            cache[entry.path] = matches
        }
        for (item in matches.items) {
            val ref = item.reference
            val target = if (ref == null) candidates else semantic
            if (target.size >= MAX_MATCHES) continue
            val kind = when {
                ref != null -> classify(ref) ?: continue
                query.hierarchy -> "dynamic"
                else -> item.marker ?: "text"
            }
            val group = when (kind) {
                "dynamic", "ambiguous", "unresolved" -> 1
                "text" -> 2
                else -> 0
            }
            val icon = when {
                group == 1 || kind == "FIXME" -> ActionIcon.WARNING
                group == 2 -> ActionIcon.SEARCH
                kind == "TODO" -> ActionIcon.BOOKMARK
                entry.descriptor.isTag -> ActionIcon.JSON
                else -> ActionIcon.FUNCTION
            }
            val destination = if (kind == "callee" && query.direction == CallDirection.OUTGOING) {
                val resolution = index.referenceResolution(requireNotNull(ref), packOrder)
                (resolution as? ReferenceResolution.Resolved)?.declaration
            } else null
            val path = destination?.path ?: entry.path
            val location = if (destination != null && ref != null) {
                "${ref.targetText}  ·  ${item.location}"
            } else {
                item.location
            }
            val label =
                if (item.marker == null) UiText("search.databench.usage.$kind", location) else null
            val searchResult = SearchResult(
                kind = if (ref == null) SearchResultKind.FILE else SearchResultKind.SYMBOLS,
                title = "$location  ·  $kind",
                subtitle = "${item.preview}   $path",
                path = path,
                displayLabel = label,
                range = destination?.range ?: item.range,
                contentHash = destination?.let { index.files[it.path]?.contentHash }
                    ?: matches.hash,
                icon = icon,
            )
            target += Row(group, if (item.marker == null) kind else "", searchResult)
        }
    }

    private fun classify(ref: SymbolReference): String? {
        val outgoing = query.outgoing(ref.path)
        when (val resolution = index.referenceResolution(ref, packOrder)) {
            is ReferenceResolution.Dynamic -> return "dynamic"
            is ReferenceResolution.Ambiguous -> return "ambiguous"
            is ReferenceResolution.Unresolved -> return "unresolved"
            is ReferenceResolution.Resolved -> if (!outgoing && query.declaration != null &&
                resolution.declaration.path != query.declaration
            ) return null
        }
        if (query.hierarchy) return if (outgoing) "callee" else "caller"
        return when (ref.referenceKind) {
            ReferenceKind.FUNCTION_CALL -> "call"
            ReferenceKind.TAG_ENTRY -> "tag"
            ReferenceKind.RESOURCE_REFERENCE -> "resource"
            ReferenceKind.OBJECTIVE_DECLARATION, ReferenceKind.OBJECTIVE_REFERENCE -> "objective"
        }
    }

    private companion object {

        const val MAX_FILES = 20_000
        const val MAX_MATCHES = 4_096
        val markers =
            Regex("(?<![a-zA-Z0-9_])(?:TODO|FIXME)(?![a-zA-Z0-9_])", RegexOption.IGNORE_CASE)
        val dynamicCalls =
            Regex("(?m)^[ \\t]*\\$(?:execute[ \\t]+[^\\r\\n]*?[ \\t]+run[ \\t]+)?function[ \\t]+([^\\s]+)")

        fun textPattern(symbol: SymbolId): Regex {
            val raw = symbol.value
            val tag = raw.startsWith("tag:")
            val id = raw.removePrefix("tag:").substringAfter(':')
            val prefix = if (tag) "#" else ""
            val names = buildList {
                add(prefix + id)
                if (id.startsWith("minecraft:")) add(prefix + id.substringAfter(':'))
            }.joinToString("|") { Regex.escape(it) }
            return Regex("(?<![a-zA-Z0-9_./:#-])(?:$names)(?![a-zA-Z0-9_./:-])")
        }

    }

}
