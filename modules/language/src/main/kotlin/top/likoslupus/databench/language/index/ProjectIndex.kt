package top.likoslupus.databench.language.index

import top.likoslupus.databench.core.workspace.model.WorkspacePath

class ProjectIndex(
    initialWorkspaceGeneration: Long,
) {

    @Volatile
    private var current: IndexSnapshot = IndexSnapshot.of(
        revision = 0,
        workspaceGeneration = initialWorkspaceGeneration,
        files = emptyMap(),
        status = IndexStatus.IDLE,
    )

    @Synchronized
    fun snapshot(): IndexSnapshot =
        current

    @Synchronized
    fun setStatus(status: IndexStatus): IndexSnapshot {
        if (current.status == status) return current
        current = IndexSnapshot.of(
            revision = current.revision + 1,
            workspaceGeneration = current.workspaceGeneration,
            files = current.files,
            status = status,
        )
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

        val files = LinkedHashMap(current.files)
        files[entry.path] = entry
        val delta = if (previous == null) {
            IndexDelta.Added(entry)
        } else {
            IndexDelta.Replaced(previous, entry)
        }
        current = IndexSnapshot.of(
            revision = current.revision + 1,
            workspaceGeneration = current.workspaceGeneration,
            files = files,
            status = current.status,
        )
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
        val files = LinkedHashMap(current.files)
        files.remove(path)
        current = IndexSnapshot.of(
            revision = current.revision + 1,
            workspaceGeneration = current.workspaceGeneration,
            files = files,
            status = current.status,
        )
        return IndexUpdateResult.Applied(current, IndexDelta.Removed(previous))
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
