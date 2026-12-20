package top.likoslupus.databench.presentation.project

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class ProjectTreeFilterTest {

    private val pack = PackId.parse("example")!!
    private val root = WorkspacePath.packRoot(pack)
    private val data = WorkspacePath.parse(pack, "data")!!
    private val namespace = WorkspacePath.parse(pack, "data/example")!!
    private val file = WorkspacePath.parse(pack, "data/example/function/tick.mcfunction")!!

    private val rows = listOf(
        row(null, "Workspace", 0, true),
        row(root, "example", 1, true),
        row(data, "data", 2, true),
        row(namespace, "example", 3, true),
        row(file, "tick.mcfunction", 4, false),
    )

    @Test
    fun filtersFilesAndKeepsAncestors() {
        val filtered = ProjectTreeFilter.filter(rows, "tick")

        assertEquals(listOf(null, root, data, namespace, file), filtered.map { it.path })
    }

    @Test
    fun cachedFilterKeepsOnlyAncestorsOfMatchesAndTracksRowsReplacedByRefresh() {
        val cache = ProjectTreeFilter.Cache()
        val other = data.child("other")
        val sibling = other.child("tick.mcfunction")
        val extended =
            rows + row(other, "other", 3, true) + row(sibling, "tick.mcfunction", 4, false)
        assertEquals(2, cache.filter(extended, "tick").count { !it.isDirectory })
        val refreshed = extended.filter { it.path != file }
        assertEquals(
            listOf(null, root, data, other, sibling),
            cache.filter(refreshed, "tick").map { it.path })
        assertEquals(listOf(null), cache.filter(refreshed, "missing").map { it.path })
    }

    @Test
    fun emptyQueryKeepsTree() {
        assertEquals(rows, ProjectTreeFilter.filter(rows, ""))
    }

    @Test
    fun noMatchKeepsOnlyRoot() {
        val filtered = ProjectTreeFilter.filter(rows, "missing")

        assertEquals(listOf(null), filtered.map { it.path })
    }

    @Test
    fun filteringDoesNotMutateRows() {
        val before = rows.toList()
        ProjectTreeFilter.filter(rows, "tick")

        assertTrue(before == rows)
    }

    private fun row(
        path: WorkspacePath?,
        label: String,
        depth: Int,
        directory: Boolean,
    ): TreeRow =
        TreeRow(
            path = path,
            label = label,
            depth = depth,
            isDirectory = directory,
            readOnly = false,
            isZip = false,
            expanded = true,
            loading = false,
        )

}
