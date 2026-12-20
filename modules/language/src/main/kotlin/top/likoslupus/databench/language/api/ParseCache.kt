package top.likoslupus.databench.language.api

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.document.ResourceKind

data class ParseCacheKey(
    val documentId: DocumentId?,
    val path: WorkspacePath,
    val documentVersion: Long,
    val contentHash: Long,
    val language: LanguageId,
    val resourceKind: ResourceKind,
    val isTag: Boolean,
    val minecraftVersion: String,
    val workspaceGeneration: Long,
) {

    companion object {

        fun of(request: ParseRequest): ParseCacheKey =
            ParseCacheKey(
                documentId = request.stamp.documentId,
                path = request.stamp.path,
                documentVersion = request.stamp.documentVersion,
                contentHash = request.stamp.contentHash,
                language = request.descriptor.language,
                resourceKind = request.descriptor.kind,
                isTag = request.descriptor.isTag,
                minecraftVersion = request.stamp.minecraftVersion,
                workspaceGeneration = request.stamp.workspaceGeneration,
            )

    }

}

/**
 * Bounded LRU cache for immutable parse results.
 *
 * The key includes every input that can change a parse. A cache hit keyed only by path or document
 * id would return a tree for the wrong text, resource type or Minecraft version.
 */
class ParseCache(
    private val maxEntries: Int = 64,
    private val maxRetainedCharacters: Int = 8_000_000,
) {

    init {
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(maxRetainedCharacters > 0) { "maxRetainedCharacters must be positive" }
    }

    private data class Entry(
        val result: ParseResult,
        val retainedCharacters: Int,
    )

    private val entries = LinkedHashMap<ParseCacheKey, Entry>(16, 0.75f, true)
    private var retainedCharacters: Int = 0

    @Synchronized
    fun get(request: ParseRequest): ParseResult? =
        when {
            request.cancellation.isCancellationRequested() -> cancelled(request)
            else -> entries[ParseCacheKey.of(request)]?.result?.takeIf {
                it.stamp == request.stamp &&
                        it.descriptor == request.descriptor
            }
        }

    @Synchronized
    fun put(request: ParseRequest, result: ParseResult) {
        if (result !is ParseResult.Parsed) return
        val key = ParseCacheKey.of(request)
        entries.remove(key)?.let { retainedCharacters -= it.retainedCharacters }
        val retained = request.text.length
        if (retained > maxRetainedCharacters) return
        trim(retained)
        entries[key] = Entry(result, retained)
        retainedCharacters += retained
    }

    @Synchronized
    fun clear() {
        entries.clear()
        retainedCharacters = 0
    }

    @Synchronized
    fun size(): Int =
        entries.size

    @Synchronized
    fun retainedCharacters(): Int =
        retainedCharacters

    private fun trim(incoming: Int) {
        val iterator = entries.entries.iterator()
        while (entries.size >= maxEntries ||
            retainedCharacters > maxRetainedCharacters - incoming
        ) {
            val entry = iterator.next()
            retainedCharacters -= entry.value.retainedCharacters
            iterator.remove()
        }
    }

    private fun cancelled(request: ParseRequest): ParseResult =
        ParseResult.Cancelled(request.stamp, request.descriptor)

    fun parse(
        parser: DocumentParser,
        request: ParseRequest,
    ): ParseResult {
        get(request)?.let { return it }
        val result = parser.parse(request)
        put(request, result)
        return result
    }

}
