package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class WorkspacePathRulesTest {

    private val packId = PackId.parse("example")!!

    @Test
    fun acceptsDatapackTextFiles() {
        assertTrue(WorkspacePathRules.isTextFile(path("pack.mcmeta")))
        assertTrue(WorkspacePathRules.isTextFile(path("data/example/function/tick.mcfunction")))
        assertTrue(WorkspacePathRules.isTextFile(path("data/example/recipe/a.json")))
        assertNull(WorkspacePathRules.validateNewFile(path("data/example/function/tick.mcfunction")))
        assertNull(WorkspacePathRules.validateNewFile(path("pack.mcmeta")))
    }

    @Test
    fun rejectsInvalidCreatePaths() {
        assertNotNull(WorkspacePathRules.validateNewFile(path("README.txt")))
        assertNotNull(WorkspacePathRules.validateNewFile(path("other/example/file.json")))
        assertNotNull(WorkspacePathRules.validateNewFile(path("data/Example/file.json")))
        assertNotNull(WorkspacePathRules.validateNewFile(path("data/example/file.png")))
    }

    private fun path(relative: String): WorkspacePath =
        WorkspacePath.parse(packId, relative)!!

}
