package top.likoslupus.databench.language.index

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class ProjectIndex(
    initialWorkspaceGeneration: Long,
) {

    private val baselines = HashMap<WorkspacePath, FileIndexEntry>()

    @Volatile
    private var current: IndexSnapshot = IndexSnapshot.of(
        revision = 0,
        workspaceGeneration = initialWorkspaceGeneration,
        files = emptyMap(),
        status = IndexStatus.IDLE,
    )

    fun snapshot(): IndexSnapshot =
        current

    @Synchronized
    fun setStatus(status: IndexStatus): IndexSnapshot {
        if (current.status == status) return current
        current = current.withStatus(status)
        return current
    }

    @Synchronized
    fun update(entry: FileIndexEntry): IndexUpdateResult {
        if (entry.stamp.workspaceGeneration != current.workspaceGeneration) {
            return IndexUpdateResult.Rejected(
                IndexRejection.STALE_WORKSPACE,
                "entry belongs to workspace generation ${entry.stamp.workspaceGeneration}, " +
                        "current generation is ${current.workspaceGeneration}",
            )
        }

        val previous = current.files[entry.path]
        if (previous != null) {
            staleReason(previous, entry)?.let { message ->
                return IndexUpdateResult.Rejected(IndexRejection.STALE_DOCUMENT, message)
            }
        }

        if (previous == entry) {
            return IndexUpdateResult.Applied(current, IndexDelta.Unchanged)
        }

        if (entry.isEditorBacked && previous != null && !previous.isEditorBacked) {
            baselines[entry.path] = previous
        } else if (!entry.isEditorBacked) {
            baselines.remove(entry.path)
        }
        current = current.change(previous, entry)
        val delta =
            if (previous == null) IndexDelta.Added(entry) else IndexDelta.Replaced(previous, entry)
        return IndexUpdateResult.Applied(current, delta)
    }

    @Synchronized
    fun remove(
        path: WorkspacePath,
        workspaceGeneration: Long? = null,
    ): IndexUpdateResult {
        if (workspaceGeneration != null && workspaceGeneration != current.workspaceGeneration) {
            return IndexUpdateResult.Rejected(
                IndexRejection.STALE_WORKSPACE,
                "removal belongs to workspace generation $workspaceGeneration, " +
                        "current generation is ${current.workspaceGeneration}",
            )
        }
        val previous = current.files[path]
            ?: return IndexUpdateResult.Applied(current, IndexDelta.Unchanged)
        baselines.remove(path)
        current = current.change(previous, null)
        return IndexUpdateResult.Applied(current, IndexDelta.Removed(previous))
    }

    @Synchronized
    fun closeEditor(path: WorkspacePath, id: DocumentId) {
        val editor = current.files[path] ?: return
        if (editor.stamp.documentId != id) return
        current = current.change(editor, baselines.remove(path))
    }

    @Synchronized
    fun publishDisk(
        entries: Collection<FileIndexEntry>,
        generation: Long,
        status: IndexStatus,
    ): IndexSnapshot? {
        if (generation != current.workspaceGeneration) return null
        val merged = entries.associateByTo(LinkedHashMap()) { it.path }
        require(merged.values.all { !it.isEditorBacked && it.stamp.workspaceGeneration == generation })
        baselines.clear()
        for ((path, file) in current.files) {
            if (!file.isEditorBacked) continue
            merged.put(path, file)?.let { baselines[path] = it }
        }
        val removed = current.files.keys.filterNot { it in merged }
        val changes = merged.values.filter { current.files[it.path] != it }
        if (removed.size + changes.size > 16) {
            current = IndexSnapshot.of(current.revision + 1, generation, merged, status)
        } else {
            var next = current
            for (path in removed)
                next = next.change(next.files.getValue(path), null)
            for (entry in changes)
                next = next.change(next.files[entry.path], entry)
            if (next.status != status) next = next.withStatus(status)
            current = next
        }
        return current
    }

    @Synchronized
    fun rebuild(
        entries: Iterable<FileIndexEntry>,
        workspaceGeneration: Long = current.workspaceGeneration,
        status: IndexStatus = IndexStatus.READY,
    ): IndexUpdateResult {
        val accepted = LinkedHashMap<WorkspacePath, FileIndexEntry>()
        var rejected = false
        entries.forEach { entry ->
            if (entry.stamp.workspaceGeneration == workspaceGeneration) {
                accepted[entry.path] = entry
            } else {
                rejected = true
            }
        }
        baselines.clear()
        current = IndexSnapshot.of(
            revision = current.revision + 1,
            workspaceGeneration = workspaceGeneration,
            files = accepted,
            status = if (rejected && status == IndexStatus.READY) IndexStatus.PARTIAL else status,
        )
        return IndexUpdateResult.Applied(current, IndexDelta.Unchanged)
    }

    @Synchronized
    fun invalidateWorkspace(workspaceGeneration: Long): IndexSnapshot {
        baselines.clear()
        current = IndexSnapshot.of(
            revision = current.revision + 1,
            workspaceGeneration = workspaceGeneration,
            files = emptyMap(),
            status = IndexStatus.IDLE,
        )
        return current
    }

    private fun staleReason(previous: FileIndexEntry, entry: FileIndexEntry): String? {
        val sameEditorDocument = previous.stamp.documentId != null
                && previous.stamp.documentId == entry.stamp.documentId
        if (sameEditorDocument) {
            if (entry.documentVersion < previous.documentVersion) {
                return "document version ${entry.documentVersion} is older than " +
                        "${previous.documentVersion}"
            }
            if (entry.documentVersion == previous.documentVersion &&
                entry.contentHash != previous.contentHash
            ) {
                return "document version ${entry.documentVersion} changed without a version bump"
            }
        }

        if (previous.isEditorBacked && !entry.isEditorBacked &&
            previous.contentHash != entry.contentHash
        ) {
            return "a disk-backed contribution cannot overwrite a newer editor buffer"
        }

        return null
    }

}
