package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.*
import top.likoslupus.databench.language.semantic.ReferenceResolution
import top.likoslupus.databench.language.semantic.ResourceId
import top.likoslupus.databench.language.semantic.SymbolId

class ProjectIndexTest {

    private val analyzer = DocumentAnalyzer()

    @Test
    fun addingFilesBuildsDeterministicDeclarationsAndReferences() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/tick.mcfunction", "say hi"))

        val snapshot = index.snapshot()
        assertEquals(1, snapshot.files.size)
        assertEquals(1, snapshot.declarations(SymbolId.function(id("demo:tick"))).size)
    }

    @Test
    fun oneFileUpdateReplacesOnlyThatContribution() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val first = entry("data/demo/function/a.mcfunction", "say a")
        val second = entry("data/demo/function/b.mcfunction", "say b")
        index.update(first)
        index.update(second)
        val before = index.snapshot()

        val updated = entry("data/demo/function/a.mcfunction", "say changed", version = 2)
        val result = index.update(updated)
        assertTrue(result is IndexUpdateResult.Applied)
        assertEquals(IndexDelta.Replaced::class, (result as IndexUpdateResult.Applied).delta::class)

        val after = index.snapshot()
        assertEquals(before.files[second.path], after.files[second.path])
        assertNotEquals(before.files[first.path], after.files[first.path])
    }

    @Test
    fun fullRebuildAndIncrementalUpdatesProduceEquivalentContent() {
        val incremental = ProjectIndex(initialWorkspaceGeneration = 7)
        val entries = listOf(
            entry("data/demo/function/a.mcfunction", "say a", generation = 7),
            entry("data/demo/function/b.mcfunction", "say b", generation = 7),
            entry(
                "data/demo/tags/function/t.json",
                """{"values":["demo:a","demo:b"]}""",
                generation = 7
            ),
        )
        entries.forEach { incremental.update(it) }

        val rebuilt = ProjectIndex(initialWorkspaceGeneration = 7)
        rebuilt.rebuild(entries, workspaceGeneration = 7)

        assertTrue(
            incremental.snapshot().isEquivalentTo(rebuilt.snapshot()),
            "incremental and rebuild snapshots should be equivalent",
        )
    }

    @Test
    fun staleWorkspaceGenerationIsRejected() {
        val index = ProjectIndex(initialWorkspaceGeneration = 2)
        val result = index.update(entry("data/demo/function/a.mcfunction", "say a", generation = 1))
        assertTrue(result is IndexUpdateResult.Rejected)
        assertEquals(IndexRejection.STALE_WORKSPACE, (result as IndexUpdateResult.Rejected).reason)
        assertEquals(0, index.snapshot().files.size)
    }

    @Test
    fun olderEditorVersionCannotOverwriteNewerBuffer() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/a.mcfunction", "say new", version = 5))

        val stale = entry("data/demo/function/a.mcfunction", "say old", version = 4)
        val result = index.update(stale)
        assertTrue(result is IndexUpdateResult.Rejected)
        assertEquals(IndexRejection.STALE_DOCUMENT, (result as IndexUpdateResult.Rejected).reason)
        assertEquals("say new", textOf(index.snapshot(), "data/demo/function/a.mcfunction"))
    }

    @Test
    fun diskSnapshotCannotReplaceDifferentUnsavedEditorBuffer() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/a.mcfunction", "say buffer", version = 3))

        val disk = entry(
            "data/demo/function/a.mcfunction",
            "say disk",
            version = 0,
            documentId = null,
        )
        val result = index.update(disk)
        assertTrue(result is IndexUpdateResult.Rejected)
        assertEquals(IndexRejection.STALE_DOCUMENT, (result as IndexUpdateResult.Rejected).reason)
    }

    @Test
    fun diskSnapshotMayReplaceUnchangedEditorBuffer() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/a.mcfunction", "say same", version = 3))

        val disk = entry(
            "data/demo/function/a.mcfunction",
            "say same",
            version = 0,
            documentId = null,
        )
        val result = index.update(disk)
        assertTrue(result is IndexUpdateResult.Applied)
    }

    @Test
    fun removingAFileDropsItsDeclarationsAndReferences() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val path = "data/demo/function/a.mcfunction"
        index.update(entry(path, "say a"))
        assertTrue(index.snapshot().files.isNotEmpty())

        val result = index.remove(workspacePath(path))
        assertTrue(result is IndexUpdateResult.Applied)
        assertEquals(IndexDelta.Removed::class, (result as IndexUpdateResult.Applied).delta::class)
        assertTrue(index.snapshot().files.isEmpty())
    }

    @Test
    fun renameInvalidatesTheOldPathAndIndexesTheNewPath() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        val oldPath = "data/demo/function/old.mcfunction"
        val newPath = "data/demo/function/new.mcfunction"
        index.update(entry(oldPath, "say hi"))
        index.remove(workspacePath(oldPath))
        index.update(entry(newPath, "say hi"))

        val snapshot = index.snapshot()
        assertNull(snapshot.files[workspacePath(oldPath)])
        assertNotNull(snapshot.files[workspacePath(newPath)])
    }

    @Test
    fun workspaceInvalidationDiscardsOldContributions() {
        val index = ProjectIndex(initialWorkspaceGeneration = 3)
        index.update(entry("data/demo/function/a.mcfunction", "say a", generation = 3))
        index.invalidateWorkspace(4)

        val snapshot = index.snapshot()
        assertEquals(4, snapshot.workspaceGeneration)
        assertTrue(snapshot.files.isEmpty())
        assertEquals(IndexStatus.IDLE, snapshot.status)
    }

    @Test
    fun duplicateDeclarationsAcrossPacksArePreserved() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(
            entry(
                "data/demo/function/shared.mcfunction",
                "say pack a",
                pack = "pack_a",
            )
        )
        index.update(
            entry(
                "data/demo/function/shared.mcfunction",
                "say pack b",
                pack = "pack_b",
            )
        )
        val declarations = index.snapshot().declarations(SymbolId.function(id("demo:shared")))
        assertEquals(2, declarations.size)
        assertEquals(setOf("pack_a", "pack_b"), declarations.map { it.packId.value }.toSet())
    }

    @Test
    fun referenceResolutionReportsAmbiguityWithoutRuntimePackOrder() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/shared.mcfunction", "say a", pack = "pack_a"))
        index.update(entry("data/demo/function/shared.mcfunction", "say b", pack = "pack_b"))
        index.update(
            entry(
                "data/demo/tags/function/caller.json",
                """{"values":["demo:shared"]}""",
                pack = "pack_a"
            )
        )
        val snapshot = index.snapshot()
        val reference = snapshot.referencesByFile.getValue(
            workspacePath("data/demo/tags/function/caller.json", "pack_a")
        ).single()
        assertTrue(snapshot.referenceResolution(reference) is ReferenceResolution.Ambiguous)
    }

    @Test
    fun runtimePackOrderResolvesOverridesOnlyWhenSupplied() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/shared.mcfunction", "say a", pack = "pack_a"))
        index.update(entry("data/demo/function/shared.mcfunction", "say b", pack = "pack_b"))
        index.update(
            entry(
                "data/demo/tags/function/caller.json",
                """{"values":["demo:shared"]}""",
                pack = "pack_a"
            )
        )
        val snapshot = index.snapshot()
        val reference = snapshot.referencesByFile.getValue(
            workspacePath("data/demo/tags/function/caller.json", "pack_a")
        ).single()
        val resolved = snapshot.referenceResolution(
            reference,
            listOf(packId("pack_a"), packId("pack_b")),
        )
        assertTrue(resolved is ReferenceResolution.Resolved)
        assertEquals("pack_b", (resolved as ReferenceResolution.Resolved).declaration.packId.value)
    }

    @Test
    fun statusChangesArePublishedWithoutRebuildingFiles() {
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.update(entry("data/demo/function/a.mcfunction", "say a"))
        val before = index.snapshot().files

        index.setStatus(IndexStatus.INDEXING)
        assertEquals(IndexStatus.INDEXING, index.snapshot().status)
        assertEquals(before, index.snapshot().files)
    }

    private fun textOf(snapshot: IndexSnapshot, path: String): String =
        snapshot.files.getValue(workspacePath(path)).let { entry ->
            val text = entry.stamp.contentHash
            if (text == AnalysisStamp.contentHash("say new")) "say new" else "say old"
        }

    private fun entry(
        path: String,
        text: String,
        version: Long = 1,
        generation: Long = 1,
        pack: String = "pack",
        documentId: DocumentId? = DocumentId("doc:$path"),
    ): FileIndexEntry {
        val workspacePath = workspacePath(path, pack)
        val stamp = AnalysisStamp.of(
            text = text,
            path = workspacePath,
            documentId = documentId,
            documentVersion = version,
            workspaceGeneration = generation,
            runtimeGeneration = null,
            profile = MinecraftVersionProfile.CURRENT_26_1_2,
        )
        val descriptor = DataPackFileClassifier().classify(workspacePath)
        val analysis = analyzer.analyze(ParseRequest(stamp, descriptor, text))
        assertEquals(
            FileAnalysisStatus.PARSED,
            analysis.status,
            "analysis issues: ${analysis.issues}"
        )
        return analysis.fileEntry!!
    }

    private fun workspacePath(path: String, pack: String = "pack"): WorkspacePath =
        WorkspacePath.parse(requireNotNull(PackId.parse(pack)), path)!!

    private fun packId(value: String): PackId =
        requireNotNull(PackId.parse(value))

    private fun id(value: String) =
        requireNotNull(ResourceId.parse(value))

}
