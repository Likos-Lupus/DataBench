package top.likoslupus.databench.language.index

import java.util.AbstractMap.SimpleImmutableEntry

internal class IndexTable<K : Any, V : Any> private constructor(
    private val pages: List<List<Map.Entry<K, V>>>,
    private val buckets: Array<Map<K, V>>,
    override val size: Int,
) : AbstractMap<K, V>() {

    override fun get(key: K): V? =
        buckets[slot(key, buckets.size)][key]

    override fun containsKey(key: K) =
        get(key) != null

    override val entries: Set<Map.Entry<K, V>> = object : AbstractSet<Map.Entry<K, V>>() {
        override val size get() = this@IndexTable.size

        override fun iterator(): Iterator<Map.Entry<K, V>> =
            object : Iterator<Map.Entry<K, V>> {
                private var page = 0
                private var offset = 0

                override fun hasNext() =
                    page < pages.size

                override fun next(): Map.Entry<K, V> {
                    if (!hasNext()) throw NoSuchElementException()
                    val block = pages[page]
                    val entry = block[offset++]
                    if (offset == block.size) {
                        page++
                        offset = 0
                    }
                    return entry
                }
            }
    }

    fun <R : Any> transformValues(transform: (V) -> R): IndexTable<K, R> =
        build(
            pages.map { page ->
                page.map { SimpleImmutableEntry(it.key, transform(it.value)) }
            },
            size
        )

    fun changing(changes: Map<K, V?>): IndexTable<K, V> {
        if (changes.isEmpty())
            return this

        if (changes.size > PAGE_SIZE) {
            val all = toMutableMap()
            changes.forEach { (key, value) ->
                if (value == null)
                    all.remove(key) else all[key] = value
            }
            return of(all)
        }

        val updated = buckets.copyOf()
        val dirty = HashMap<Int, MutableMap<K, V>>()
        val blocks = pages.toMutableList()
        var count = size
        for ((key, value) in changes) {
            val bucket = slot(key, buckets.size)
            val values = dirty.getOrPut(bucket) {
                HashMap(buckets[bucket]).also { updated[bucket] = it }
            }

            if (value == null && values.remove(key) == null) continue
            if (value != null) values[key] = value

            val name = key.toString()
            val found = blocks.binarySearchBy(name) { it.last().key.toString() }
            val page = if (found >= 0) found else found.inv().coerceAtMost(blocks.lastIndex)

            if (page < 0) {
                blocks.add(listOf(SimpleImmutableEntry(key, requireNotNull(value))))
                count++
                continue
            }

            val block = blocks[page].toMutableList()
            val index = block.binarySearchBy(name) { it.key.toString() }

            if (value == null) {
                block.removeAt(index)
                count--
            } else {
                val entry = SimpleImmutableEntry(key, value)
                if (index >= 0) block[index] = entry else {
                    block.add(index.inv(), entry)
                    count++
                }
            }

            when {
                block.isEmpty() -> blocks.removeAt(page)
                block.size > 2 * PAGE_SIZE -> {
                    blocks[page] = block.take(PAGE_SIZE)
                    blocks.add(page + 1, block.drop(PAGE_SIZE))
                }

                else -> blocks[page] = block
            }
        }

        if (count > buckets.size * 256 || buckets.size > 1 && count < buckets.size * 16) {
            return build(blocks, count)
        }

        return IndexTable(blocks, updated, count)
    }

    companion object {

        private const val PAGE_SIZE = 128

        fun <K : Any, V : Any> of(values: Map<K, V>): IndexTable<K, V> {
            val entries =
                values.mapTo(ArrayList(values.size)) { SimpleImmutableEntry(it.key, it.value) }
            entries.sortBy { it.key.toString() }
            return build(entries.chunked(PAGE_SIZE), entries.size)
        }

        private fun slot(key: Any, size: Int): Int {
            val hash = key.hashCode()
            return (hash xor (hash ushr 16)) and (size - 1)
        }

        private fun <K : Any, V : Any> build(
            pages: List<List<Map.Entry<K, V>>>,
            size: Int,
        ): IndexTable<K, V> {
            val count = Integer.highestOneBit(maxOf(1, size / 48))
            val buckets = Array(count) { HashMap<K, V>(size / count * 2) }
            for (page in pages) for ((key, value) in page) buckets[slot(key, count)][key] = value
            return IndexTable(pages, Array(count) { buckets[it] }, size)
        }

    }

}
