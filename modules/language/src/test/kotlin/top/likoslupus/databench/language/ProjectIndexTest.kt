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
    fun replacingOneOfSeveralTagContributionsPreservesOtherPacksAndPriorSnapshots() {
        val path = "data/demo/tags/function/tick.json"
        val first = entry(path, """{"values":["demo:a"]}""", pack = "one")
        val other = entry(path, """{"values":["demo:b"]}""", pack = "two")
        val changed = entry(path, """{"values":["demo:c","demo:d"]}""", version = 2, pack = "one")
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.rebuild(listOf(other, first))
        val before = index.snapshot()
        index.update(changed)
        val after = index.snapshot()
        val rebuilt = IndexSnapshot.of(0, 1, mapOf(other.path to other, changed.path to changed))
        assertTrue(after.isEquivalentTo(rebuilt))
        assertEquals(listOf(first.path, other.path), after.files.keys.toList())
        assertEquals(first.references, before.referencesByFile.getValue(first.path))
        assertEquals(changed.references, after.referencesByFile.getValue(first.path))
        assertEquals(
            listOf(first, other).flatMap { it.declarations },
            before.declarationsById.values.flatten()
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
    fun usageCountsFollowPackPriorityAndKeepAmbiguousCandidatesWhenOrderIsUnknown() {
        val path = "data/demo/function/shared.mcfunction"
        val base = entry(path, "say base", pack = "base")
        val overlay = entry(path, "say override", pack = "override")
        val caller = entry(
            "data/demo/tags/function/caller.json",
            """{"values":["demo:shared","#demo:shared"]}"""
        )
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.rebuild(listOf(caller, base, overlay))
        val snapshot = index.snapshot()
        val order = listOf(base.packId, overlay.packId)
        val low = base.declarations.single()
        val high = overlay.declarations.single()
        assertEquals(1, snapshot.usageCount(low))
        assertEquals(1, snapshot.usageCount(high))
        assertEquals(0, snapshot.usageCount(low, order))
        assertTrue(snapshot.usages(low, order).isEmpty())
        assertEquals(listOf(caller.references.first()), snapshot.usages(high, order))
        assertEquals(1, snapshot.usageCount(low, order.reversed()))
        assertEquals(0, snapshot.usageCount(high, order.reversed()))
    }

    @Test
    fun usageLocationsStayOrderedAndBoundedAfterEditingOneCaller() {
        val target = entry("data/demo/function/a.mcfunction", "say hi")
        val symbol = target.declarations.single()
        val callers = listOf("first", "middle", "third").map {
            entry("data/demo/tags/function/$it.json", """{"values":["demo:a"]}""")
        }
        val index = ProjectIndex(initialWorkspaceGeneration = 1)
        index.rebuild(callers.reversed() + target)
        val before = index.snapshot()
        val changed = entry(
            "data/demo/tags/function/middle.json",
            """{"values":["demo:a","demo:a"]}""",
            version = 2,
        )
        index.update(changed)
        val after = index.snapshot()
        val expected = callers.first().references + changed.references + callers.last().references
        assertEquals(4, after.usageCount(symbol))
        assertEquals(expected, after.usages(symbol))
        assertEquals(expected.take(2), after.usages(symbol, limit = 2))
        assertEquals(callers.flatMap { it.references }, before.usages(symbol))

        index.update(
            entry("data/demo/tags/function/middle.json", """{"values":["demo:b"]}""", version = 3)
        )
        assertEquals(
            callers.first().references + callers.last().references,
            index.snapshot().usages(symbol)
        )
        assertEquals(4, after.usageCount(symbol))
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
            profile = MinecraftVersionProfile.current,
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

    @Test
    fun diskRefreshRetainsTheOpenEditorAndRestoresTheNewestDiskVersionOnClose() {
        val index = ProjectIndex(1)
        val path = "data/demo/function/test.mcfunction"
        val first = entry(path, "say first", documentId = null)
        val saved = entry(path, "say saved", documentId = null)
        val edited = entry(path, "say unsaved", version = 3)
        index.update(first)
        index.update(edited)
        index.publishDisk(listOf(saved), 1, IndexStatus.READY)
        val snapshot = index.snapshot()
        index.closeEditor(first.path, DocumentId("other"))
        assertSame(edited, index.snapshot().files[first.path])
        index.closeEditor(first.path, requireNotNull(edited.stamp.documentId))
        assertSame(saved, index.snapshot().files[first.path])
        assertSame(edited, snapshot.files[first.path])
    }

    @Test
    fun changingTheKeySetAcrossIndexPartitionsKeepsIterationAndUsagesStable() {
        val entries = (0 until 540).map { i ->
            entry("data/demo/function/f$i.mcfunction", "say $i")
        }
        val index = ProjectIndex(1)
        index.rebuild(entries.reversed())
        val earlier = index.snapshot()
        val files = entries.associateByTo(mutableMapOf()) { it.path }
        for (i in 0 until 540 step 13) {
            val file = entries[i]
            index.remove(file.path)
            files.remove(file.path)
            val tag = entry("data/demo/tags/function/t$i.json", """{"values":["demo:f1"]}""")
            index.update(tag)
            files[tag.path] = tag
        }
        val now = index.snapshot()
        val full = IndexSnapshot.of(0, 1, files)
        val target = entries[1].declarations.single()
        assertTrue(now.isEquivalentTo(full))
        assertEquals(full.files.keys.toList(), now.files.keys.toList())
        assertEquals(full.declarationsById.keys.toList(), now.declarationsById.keys.toList())
        assertEquals(full.usages(target), now.usages(target))
        assertEquals(540, earlier.files.size)
        assertTrue(earlier.usages(target).isEmpty())
    }

}
