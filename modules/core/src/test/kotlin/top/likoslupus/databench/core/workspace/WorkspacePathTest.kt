package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class WorkspacePathTest {

    private val pack = PackId.parse("example")!!

    @Test
    fun parsesRelativePaths() {
        val path = WorkspacePath.parse(pack, "data/example/function/tick.mcfunction")!!
        assertEquals(listOf("data", "example", "function", "tick.mcfunction"), path.relative)
        assertEquals("tick.mcfunction", path.fileName)
        assertEquals("example/data/example/function/tick.mcfunction", path.toString())
    }

    @Test
    fun rejectsTraversalAndAbsolutePaths() {
        assertNull(WorkspacePath.parse(pack, "../outside"))
        assertNull(WorkspacePath.parse(pack, "data/../../outside"))
        assertNull(WorkspacePath.parse(pack, "/etc/passwd"))
        assertNull(WorkspacePath.parse(pack, "data\\example"))
        assertNull(WorkspacePath.parse(pack, "data/example/"))
        assertNull(WorkspacePath.parse(pack, "data//file"))
        assertNull(WorkspacePath.parseFull("../outside"))
    }

    @Test
    fun rejectsInvalidPackIds() {
        assertNull(PackId.parse(""))
        assertNull(PackId.parse("."))
        assertNull(PackId.parse(".."))
        assertNull(PackId.parse("a/b"))
        assertNull(PackId.parse("a\\b"))
        assertNull(PackId.parse("C:"))
    }

    @Test
    fun constructorRejectsInvalidSegments() {
        assertThrows(IllegalArgumentException::class.java) {
            WorkspacePath(pack, listOf("data", "..", "file"))
        }
    }

}
