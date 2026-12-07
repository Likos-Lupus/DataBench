package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.*

class ProjectTreeModelTest {

    private val packId = PackId.parse("example")!!
    private val packPath = WorkspacePath.packRoot(packId)

    @Test
    fun expandsFiveHundredFiles() {
        val model = ProjectTreeModel()
        val pack = entry(packPath, "example", EntryKind.DIRECTORY, PackKind.DIRECTORY)
        model.setRoot(listOf(pack))

        val dataPath = packPath.child("data")
        model.setChildren(packPath, listOf(entry(dataPath, "data", EntryKind.DIRECTORY)))

        val namespacePath = dataPath.child("example")
        model.setChildren(dataPath, listOf(entry(namespacePath, "example", EntryKind.DIRECTORY)))

        val functionsPath = namespacePath.child("function")
        model.setChildren(
            namespacePath,
            listOf(entry(functionsPath, "function", EntryKind.DIRECTORY))
        )

        val files = (1..500).map {
            val path = functionsPath.child("f%03d.mcfunction".format(it))
            entry(path, path.fileName!!, EntryKind.FILE)
        }
        model.setChildren(functionsPath, files)

        model.expand(packPath)
        model.expand(dataPath)
        model.expand(namespacePath)
        model.expand(functionsPath)
        assertEquals(505, model.rows().size)
        assertTrue(model.rows().last().label.startsWith("f500"))
    }

    @Test
    fun sortingIsStableAndDirectoriesComeFirst() {
        val model = ProjectTreeModel()
        model.setRoot(
            listOf(
                entry(packPath.child("zeta"), "zeta", EntryKind.FILE),
                entry(packPath.child("Alpha"), "Alpha", EntryKind.DIRECTORY),
                entry(packPath.child("alpha"), "alpha", EntryKind.FILE),
            )
        )
        val labels = model.rows().drop(1).map { it.label }
        assertEquals(listOf("Alpha", "alpha", "zeta"), labels)
    }

    @Test
    fun zipPacksAreMarkedReadOnly() {
        val zipPath = WorkspacePath.packRoot(PackId.parse("pack.zip")!!)
        val model = ProjectTreeModel()
        model.setRoot(
            listOf(entry(zipPath, "pack.zip", EntryKind.DIRECTORY, PackKind.ZIP, readOnly = true))
        )
        val row = model.rows().last()
        assertTrue(row.readOnly)
        assertTrue(row.isZip)
    }

    @Test
    fun removesDeletedNodesAndSelection() {
        val model = ProjectTreeModel()
        model.setRoot(listOf(entry(packPath, "example", EntryKind.DIRECTORY)))
        val child = packPath.child("data")
        model.setChildren(
            packPath,
            listOf(entry(child, "data", EntryKind.DIRECTORY))
        )
        model.select(child)
        model.remove(child)
        assertFalse(model.visiblePaths().contains(child))
        assertEquals(null, model.selectedPath)
    }

    private fun entry(
        path: WorkspacePath,
        name: String,
        kind: EntryKind,
        packKind: PackKind? = null,
        readOnly: Boolean = false,
    ): FileEntry =
        FileEntry(
            path = path,
            name = name,
            kind = kind,
            packKind = packKind,
            readOnly = readOnly,
        )

}
