package top.likoslupus.databench.core.workspace

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspaceException
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.nio.file.Files
import java.nio.file.Path

class PathPolicyTest {

    @TempDir
    lateinit var root: Path

    private val pack = PackId.parse("example")!!

    @Test
    fun resolvesExistingPaths() {
        val file = root.resolve("example/data/example/function/tick.mcfunction")
        Files.createDirectories(file.parent)
        Files.writeString(file, "say hi")

        val policy = PathPolicy(root)
        val resolved = policy.resolve(
            WorkspacePath.parse(pack, "data/example/function/tick.mcfunction")!!
        )
        assertEquals(file.toRealPath(), resolved.toRealPath())
    }

    @Test
    fun resolvesMissingFinalPathForCreation() {
        Files.createDirectories(root.resolve("example"))
        val policy = PathPolicy(root)
        val resolved = policy.resolveForCreate(
            WorkspacePath.parse(pack, "data/example/function/new.mcfunction")!!
        )
        assertEquals(
            root.toRealPath().resolve("example").resolve("data/example/function/new.mcfunction"),
            resolved,
        )
    }

    @Test
    fun rejectsMissingExistingPathAndTraversal() {
        Files.createDirectories(root.resolve("example"))
        val policy = PathPolicy(root)
        assertThrows(WorkspaceException::class.java) {
            policy.resolve(WorkspacePath.parse(pack, "data/missing.mcfunction")!!)
        }
        assertThrows(IllegalArgumentException::class.java) {
            WorkspacePath(pack, listOf("data", "..", "escape"))
        }
    }

    @Test
    fun rejectsSymlinkEscapes() {
        val outside = root.resolveSibling("outside-${System.nanoTime()}")
        Files.createDirectories(outside)
        Files.writeString(outside.resolve("secret.mcfunction"), "secret")
        val packDir = root.resolve("example")
        Files.createDirectories(packDir)
        Files.createSymbolicLink(packDir.resolve("link"), outside)

        val policy = PathPolicy(root)
        assertThrows(WorkspaceException::class.java) {
            policy.resolve(WorkspacePath.parse(pack, "link/secret.mcfunction")!!)
        }
        Files.deleteIfExists(packDir.resolve("link"))
        Files.deleteIfExists(outside.resolve("secret.mcfunction"))
        Files.deleteIfExists(outside)
    }

    @Test
    fun rejectsRootLinksOnOpenAndAfterWorkspaceIsCached() {
        val workspace = Files.createDirectory(root.resolve("datapacks"))
        Files.createDirectory(workspace.resolve(pack.value))
        val policy = PathPolicy(workspace)
        val packRoot = WorkspacePath.packRoot(pack)
        policy.resolve(packRoot)
        val outside = Files.move(workspace, root.resolve("moved"))
        Files.createSymbolicLink(workspace, outside)
        assertThrows(WorkspaceException::class.java) { PathPolicy(workspace) }
        assertThrows(WorkspaceException::class.java) { policy.resolve(packRoot) }
        assertThrows(WorkspaceException::class.java) { policy.resolveParent(packRoot) }
        assertThrows(WorkspaceException::class.java) {
            policy.resolveForCreate(packRoot.child("pack.mcmeta"))
        }
    }

    @Test
    fun exactCaseDoesNotBypassExistingEntries() {
        val packDir = root.resolve("example")
        Files.createDirectories(packDir)
        Files.writeString(packDir.resolve("Readme.mcfunction"), "")
        val policy = PathPolicy(root)
        assertThrows(WorkspaceException::class.java) {
            policy.resolve(WorkspacePath.parse(pack, "readme.mcfunction")!!)
        }
    }

}
