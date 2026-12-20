package top.likoslupus.databench.presentation.project

import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath

object ProjectTreeFilter {

    class Cache {

        private var previous: List<TreeRow>? = null
        private var needle = ""
        private var result: List<TreeRow> = emptyList()

        fun filter(rows: List<TreeRow>, query: String): List<TreeRow> {
            if (rows !== previous || query != needle) {
                previous = rows
                needle = query
                result = ProjectTreeFilter.filter(rows, query)
            }
            return result
        }
    }

    fun filter(rows: List<TreeRow>, query: String): List<TreeRow> {
        val needle = query.trim()
        if (needle.isEmpty())
            return rows

        val result = ArrayList<TreeRow>()
        var descendantDepth = -1
        for (i in rows.indices.reversed()) {
            val row = rows[i]
            if (row.path == null) {
                result.add(row)
            } else if (row.isDirectory && row.depth < descendantDepth ||
                row.label.contains(needle, ignoreCase = true) ||
                row.path.toString().contains(needle, ignoreCase = true)
            ) {
                result.add(row)
                descendantDepth = row.depth
            }
        }
        result.reverse()
        return result
    }

    fun paths(rows: List<TreeRow>): List<WorkspacePath> =
        rows.mapNotNull { it.path }

}
