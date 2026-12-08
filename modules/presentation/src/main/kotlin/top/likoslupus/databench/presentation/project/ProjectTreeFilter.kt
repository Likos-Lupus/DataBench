package top.likoslupus.databench.presentation.project

import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath

object ProjectTreeFilter {

    fun filter(rows: List<TreeRow>, query: String): List<TreeRow> {
        val needle = query.trim()
        if (needle.isEmpty())
            return rows

        val matches = rows
                .filter { row ->
                    row.path != null && (
                            row.label.contains(needle, ignoreCase = true) ||
                                    row.path.toString().contains(needle, ignoreCase = true)
                            )
                }
                .mapNotNull { it.path }
                .toSet()

        if (matches.isEmpty())
            return rows.filter { it.path == null }

        val visible = HashSet(matches)
        matches.forEach { path ->
            var parent = path.parent()
            while (parent != null) {
                visible += parent
                parent = parent.parent()
            }
        }

        return rows.filter { row -> row.path == null || row.path in visible }
    }

    fun paths(rows: List<TreeRow>): List<WorkspacePath> =
        rows.mapNotNull { it.path }

}
