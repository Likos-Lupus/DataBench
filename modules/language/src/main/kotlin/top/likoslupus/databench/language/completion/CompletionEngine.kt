package top.likoslupus.databench.language.completion

import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.schema.SchemaRegistry
import java.util.*

data class CompletionRequest(
    val text: String,
    val offset: Int,
    val path: WorkspacePath,
    val index: IndexSnapshot,
    val runtime: RuntimeLanguageSnapshot?,
    val smart: Boolean = false,
    val cancellation: CancellationToken = CancellationToken.NONE,
) {

    val validOffset: Boolean
        get() = offset == TextBoundaries.normalizeToCodePoint(text, offset)

}

enum class CompletionKind {

    COMMAND,
    ARGUMENT,
    FUNCTION,
    TAG,
    OBJECTIVE,
    NAMESPACE,
    RESOURCE,
    REGISTRY,
    PROPERTY,
    VALUE,
    SNIPPET,

}

/**
 * Replace [range] in the requested snapshot and place the caret [caretOffset] UTF-16 units into
 * [insertText].
 */
data class CompletionItem(
    val label: String,
    val insertText: String,
    val range: TextRange,
    val kind: CompletionKind,
    val detail: String = "",
    val documentation: String = "",
    val priority: Int = 0,
    val provider: String = "custom",
    val caretOffset: Int = insertText.length,
) {

    val id: String get() = "$provider:$kind:$label:$insertText"

}

fun interface CompletionProvider {

    fun complete(request: CompletionRequest): Sequence<CompletionItem>

    fun documentation(request: CompletionRequest): String? = null

}

class CompletionEngine(
    providers: List<CompletionProvider> = emptyList(),
    schemas: SchemaRegistry = SchemaRegistry.current(),
) {

    private val providers =
        providers + listOf(MacroCompletion, CommandCompletion, JsonCompletion(schemas))

    fun complete(
        request: CompletionRequest,
        extra: List<CompletionItem> = emptyList(),
    ): List<CompletionItem> {
        request.cancellation.throwIfCancelled()
        if (!request.validOffset) return emptyList()
        val order = compareBy<Ranked> { it.match }
                .thenByDescending { it.item.priority }
                .thenBy { it.item.label }
                .thenBy { it.item.id }
                .thenBy { it.item.range }
                .thenBy { it.item.detail }
                .thenBy { it.item.documentation }
                .thenBy { it.item.caretOffset }
        val best = TreeSet(order)
        val byEdit = HashMap<Pair<TextRange, String>, Ranked>()
        val candidates = providers.asSequence().flatMap {
            request.cancellation.throwIfCancelled()
            it.complete(request)
        } + extra.asSequence()
        for (item in candidates) {
            request.cancellation.throwIfCancelled()
            val range = item.range
            if (request.offset !in range.start..range.end || range.end > request.text.length)
                continue
            if (item.caretOffset !in 0..item.insertText.length || item.insertText.isEmpty())
                continue
            if (TextBoundaries.normalizeToCodePoint(request.text, range.start) != range.start ||
                TextBoundaries.normalizeToCodePoint(request.text, range.end) != range.end
            ) continue
            val prefix = request.text.substring(range.start, request.offset).trim('"')
            val match = matchRank(prefix, item.label, request.smart) ?: continue
            val ranked = Ranked(match, item)
            val key = range to item.insertText
            val previous = byEdit[key]
            if (previous != null && order.compare(previous, ranked) <= 0) continue
            if (previous != null) best.remove(previous)
            best.add(ranked)
            byEdit[key] = ranked
            if (best.size > LIMIT) {
                val removed = best.pollLast()!!.item
                byEdit.remove(removed.range to removed.insertText)
            }
        }
        request.cancellation.throwIfCancelled()
        return best.map { it.item }
    }

    fun documentation(request: CompletionRequest): String? {
        request.cancellation.throwIfCancelled()
        if (!request.validOffset) return null
        return providers.firstNotNullOfOrNull { it.documentation(request) }.also {
            request.cancellation.throwIfCancelled()
        }
    }

    private fun matchRank(prefix: String, label: String, smart: Boolean): Int? {
        if (prefix.isEmpty()) return 0
        if (label.equals(prefix, ignoreCase = true)) return 0
        if (label.startsWith(prefix, ignoreCase = true)) return 1
        if (prefix.startsWith('#') && !label.startsWith('#')) return null
        val query = prefix.removePrefix("#")
        val id = label.removePrefix("#")
        if (id.startsWith(query, ignoreCase = true)) return 2
        if (id.substringAfter(':').startsWith(query, ignoreCase = true)) return 3
        if (smart || ':' in query) return null
        return if (id.contains("/$query", true) || id.contains("_$query", true)) 4 else null
    }

    private data class Ranked(val match: Int, val item: CompletionItem)

    private companion object {

        const val LIMIT = 200

    }

}
