package top.likoslupus.databench.presentation.search

import top.likoslupus.databench.presentation.state.UiText

internal data class SearchRow(val index: Int, val heading: UiText? = null)

class SearchRows(
    items: List<SearchResult>,
    mode: SearchMode?,
    private val page: Int,
) {

    private val positions = IntArray(items.size)
    private val rows = buildList {
        val showHeadings = page > 1 && items.size > 1 && when (mode) {
            SearchMode.ALL -> items.any { it.category != items.first().category }
            SearchMode.DATA_PACKS -> items.any { it.path?.packId != items.first().path?.packId }
            else -> false
        }
        for ((index, item) in items.withIndex()) {
            val previous = items.getOrNull(index - 1)
            if (showHeadings) {
                val heading = when {
                    mode == SearchMode.DATA_PACKS ->
                        item.path?.packId?.takeIf { it != previous?.path?.packId }
                                ?.let { UiText.literal(it.value) }

                    previous?.category != item.category -> UiText(item.category.labelKey)
                    else -> null
                }
                if (heading != null) add(SearchRow(index, heading))
            }
            positions[index] = size
            add(SearchRow(index))
        }
    }

    val size get() = rows.size

    fun heading(row: Int): UiText? =
        rows.getOrNull(row)?.heading

    fun item(row: Int): Int? =
        rows.getOrNull(row)?.takeIf { it.heading == null }?.index

    fun pageFrom(selected: Int, direction: Int): Int {
        val current = positions.getOrNull(selected) ?: return 0
        var target = (current + page * direction).coerceIn(rows.indices)
        if (heading(target) != null)
            target = if (direction < 0 && target > 0) target - 1 else target + 1
        return item(target) ?: selected
    }

    fun reveal(selected: Int, scroll: Int): Int {
        val row = positions.getOrNull(selected) ?: return 0
        val first = if (heading(row - 1) == null) row else row - 1
        return scroll.coerceIn((row - page + 1).coerceAtLeast(0), first)
                .coerceAtMost((size - page).coerceAtLeast(0))
    }

}
