package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.util.*

data class TreeRow(
    val path: WorkspacePath?,
    val label: String,
    val depth: Int,
    val isDirectory: Boolean,
    val readOnly: Boolean,
    val isZip: Boolean,
    val expanded: Boolean,
    val loading: Boolean,
    val problem: String? = null,
)

class ProjectTreeModel {

    private data class Node(
        var entry: FileEntry? = null,
        var children: List<WorkspacePath> = emptyList(),
        var loaded: Boolean = false,
        var loading: Boolean = false,
        var expanded: Boolean = false,
    )

    private var visibleRows: List<TreeRow>? = null
    private val root = Node(loaded = true, expanded = true)
    private val nodes = HashMap<WorkspacePath, Node>()
    private val expandedPaths = HashSet<WorkspacePath>()

    var selectedPath: WorkspacePath? = null
        private set

    fun setRoot(entries: List<FileEntry>) {
        visibleRows = null
        nodes.clear()
        root.children = sorted(entries).map { it.path }
        entries.forEach {
            nodes[it.path] = Node(
                entry = it,
                expanded = it.path in expandedPaths,
            )
        }
    }

    fun setChildren(parent: WorkspacePath, entries: List<FileEntry>) {
        visibleRows = null
        val node = nodes[parent] ?: return
        val newEntries = sorted(entries)
        val newChildren = newEntries.map { it.path }.toSet()

        node.children
                .filterNot { it in newChildren }
                .forEach(::removeSubtree)

        node.children = newEntries.map { it.path }
        node.loaded = true
        node.loading = false
        newEntries.forEach {
            nodes.putIfAbsent(
                it.path,
                Node(
                    entry = it,
                    expanded = it.path in expandedPaths,
                ),
            )
            nodes[it.path]?.entry = it
        }
    }

    fun setLoading(path: WorkspacePath, loading: Boolean) {
        visibleRows = null
        val node = nodes[path] ?: return
        node.loading = loading
    }

    fun toggle(path: WorkspacePath): Boolean {
        visibleRows = null
        val node = nodes[path] ?: return false
        if (node.entry?.isDirectory != true) return false
        node.expanded = !node.expanded
        if (node.expanded) expandedPaths += path else expandedPaths -= path
        return node.expanded && !node.loaded
    }

    fun expand(path: WorkspacePath): Boolean {
        visibleRows = null
        val node = nodes[path] ?: return false
        if (node.entry?.isDirectory != true || node.expanded) return false
        node.expanded = true
        expandedPaths += path
        return !node.loaded
    }

    fun collapse(path: WorkspacePath) {
        visibleRows = null
        val node = nodes[path] ?: return
        node.expanded = false
        expandedPaths -= path
    }

    fun select(path: WorkspacePath?) {
        selectedPath = path
    }

    fun entry(path: WorkspacePath): FileEntry? =
        nodes[path]?.entry

    fun remove(path: WorkspacePath) {
        visibleRows = null
        val parent = path.parent() ?: return
        val parentNode = nodes[parent] ?: return
        parentNode.children = parentNode.children.filterNot { it == path }
        removeSubtree(path)
    }

    private fun removeSubtree(path: WorkspacePath) {
        nodes.keys
                .filter { it == path || isDescendant(it, path) }
                .toList()
                .forEach {
                    nodes.remove(it)
                    expandedPaths.remove(it)
                }
        if (
            selectedPath == path
            || selectedPath?.let { isDescendant(it, path) } == true
        ) {
            selectedPath = null
        }
    }

    fun rows(): List<TreeRow> {
        visibleRows?.let { return it }
        val result = ArrayList<TreeRow>()
        result += TreeRow(
            path = null,
            label = "Workspace",
            depth = 0,
            isDirectory = true,
            readOnly = false,
            isZip = false,
            expanded = true,
            loading = false,
        )
        root.children.forEach { appendRows(it, 1, result) }
        return Collections.unmodifiableList(result).also { visibleRows = it }
    }

    fun visiblePaths(): List<WorkspacePath> =
        rows().mapNotNull { it.path }

    fun expandedPaths(): Set<WorkspacePath> =
        expandedPaths.toSet()

    fun loadedDirectories(): Set<WorkspacePath> =
        nodes.entries
                .filter { (_, node) ->
                    node.loaded && node.entry?.isDirectory == true
                }
                .mapTo(LinkedHashSet()) { it.key }

    private fun appendRows(path: WorkspacePath, depth: Int, target: MutableList<TreeRow>) {
        val node = nodes[path] ?: return
        val entry = node.entry ?: return
        target += TreeRow(
            path = path,
            label = entry.name,
            depth = depth,
            isDirectory = entry.isDirectory,
            readOnly = entry.readOnly,
            isZip = entry.isZip,
            expanded = node.expanded,
            loading = node.loading,
            problem = when {
                entry.metadataError != null -> "INVALID"
                !entry.compatible -> "INCOMPATIBLE"
                else -> null
            },
        )
        if (entry.isDirectory && node.expanded) {
            if (node.loading) {
                target += TreeRow(
                    path = null,
                    label = "Loading...",
                    depth = depth + 1,
                    isDirectory = false,
                    readOnly = false,
                    isZip = false,
                    expanded = false,
                    loading = true,
                )
            }
            node.children.forEach { appendRows(it, depth + 1, target) }
        }
    }

    private fun isDescendant(candidate: WorkspacePath, parent: WorkspacePath): Boolean =
        candidate.packId == parent.packId &&
                candidate.relative.size > parent.relative.size &&
                candidate.relative.take(parent.relative.size) == parent.relative

    private fun sorted(entries: List<FileEntry>): List<FileEntry> =
        entries.sortedWith(
            compareBy<FileEntry> { !it.isDirectory }
                    .thenBy { it.name.lowercase(Locale.ROOT) }
                    .thenBy { it.name }
        )

}
