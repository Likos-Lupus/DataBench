package top.likoslupus.databench.client.session

import net.minecraft.SharedConstants
import top.likoslupus.databench.core.workspace.ProjectTreeModel
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.workspace.minecraft.WorkspaceHandle
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletionException
import java.util.concurrent.Executor

class EditorTab(
    var path: WorkspacePath,
    val session: EditorSession,
    var stamp: FileStamp,
    var readOnly: Boolean,
) {

    val name: String
        get() = path.fileName ?: path.packId.value

}

class WorkspaceSession(
    val handle: WorkspaceHandle,
    private val clientExecutor: Executor,
) {

    val backend
        get() = handle.backend

    val tree = ProjectTreeModel()

    val tabs = ArrayList<EditorTab>()

    var activeIndex: Int = -1
        private set

    @Volatile
    var valid: Boolean = true
        private set

    var treeScrollRow: Int = 0
    var statusMessage: String? = null

    val activeTab: EditorTab?
        get() = tabs.getOrNull(activeIndex)

    val hasDirtyTabs: Boolean
        get() = tabs.any { it.session.isDirty }

    fun loadRoot(onResult: (WorkspaceError?) -> Unit = {}) {
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }
        handle.backend.listRoot().whenComplete { entries, error ->
            onClient {
                if (!valid) {
                    onResult(WorkspaceError.WorkspaceClosed())
                    return@onClient
                }
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    onResult(failure)
                } else {
                    tree.setRoot(entries)
                    tree.select(tree.selectedPath)
                    onResult(null)
                }
            }
        }
    }

    fun requestChildren(path: WorkspacePath, onResult: (WorkspaceError?) -> Unit = {}) {
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }
        tree.setLoading(path, true)
        handle.backend.list(path).whenComplete { entries, error ->
            onClient {
                if (!valid) {
                    tree.setLoading(path, false)
                    onResult(WorkspaceError.WorkspaceClosed())
                    return@onClient
                }
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    tree.setLoading(path, false)
                    onResult(failure)
                } else {
                    tree.setChildren(path, entries)
                    onResult(null)
                }
            }
        }
    }

    fun openFile(path: WorkspacePath, onResult: (WorkspaceError?) -> Unit = {}) {
        val existing = tabs.indexOfFirst { it.path == path }
        if (existing >= 0) {
            activeIndex = existing
            tree.select(path)
            onResult(null)
            return
        }
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }
        if (!WorkspacePathRules.isEditableTextFile(path)) {
            onResult(WorkspaceError.NotAFile("unsupported text file: $path"))
            return
        }

        handle.backend.read(path).whenComplete { content, error ->
            onClient {
                if (!valid) {
                    onResult(WorkspaceError.WorkspaceClosed())
                    return@onClient
                }
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    onResult(failure)
                } else {
                    val index = tabs.indexOfFirst { it.path == path }
                    if (index >= 0) {
                        activeIndex = index
                    } else {
                        val tab = EditorTab(
                            path = path,
                            session = EditorSession(content.text),
                            stamp = content.stamp,
                            readOnly = content.readOnly,
                        )
                        tabs += tab
                        activeIndex = tabs.lastIndex
                    }
                    tree.select(path)
                    onResult(null)
                }
            }
        }
    }

    fun activate(index: Int) {
        if (index !in tabs.indices) return
        activeIndex = index
        tree.select(tabs[index].path)
    }

    fun closeTab(index: Int): Boolean {
        if (index !in tabs.indices) return false
        tabs.removeAt(index)
        when {
            tabs.isEmpty() -> activeIndex = -1
            activeIndex > index -> activeIndex--
            activeIndex >= tabs.size -> activeIndex = tabs.lastIndex
        }
        if (activeIndex >= 0) tree.select(tabs[activeIndex].path)
        return true
    }

    fun discardAll() {
        tabs.forEach { it.session.discard() }
    }

    fun saveActive(onResult: (WorkspaceError?) -> Unit = {}) {
        val tab = activeTab ?: run {
            onResult(WorkspaceError.NotAFile("no active document"))
            return
        }
        if (tab.readOnly || !valid) {
            onResult(WorkspaceError.ReadOnly())
            return
        }

        val text = tab.session.controller.snapshot().text
        val content = text.toByteArray(StandardCharsets.UTF_8)
        handle.backend.write(tab.path, content, tab.stamp).whenComplete { result, error ->
            onClient {
                if (tabs.none { it === tab }) {
                    onResult(null)
                    return@onClient
                }
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    onResult(failure)
                    return@onClient
                }
                when (result) {
                    is WriteResult.Success -> {
                        tab.stamp = result.stamp
                        tab.session.markSaved(text)
                        onResult(null)
                    }

                    is WriteResult.Conflict -> onResult(WorkspaceError.Conflict("file changed on disk"))
                    is WriteResult.Failure -> onResult(result.error)
                    null -> onResult(WorkspaceError.Io("empty write result"))
                }
            }
        }
    }

    fun reloadActive(onResult: (WorkspaceError?) -> Unit = {}) {
        val tab = activeTab ?: run {
            onResult(WorkspaceError.NotAFile("no active document"))
            return
        }
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }
        handle.backend.read(tab.path).whenComplete { content, error ->
            onClient {
                if (tabs.none { it === tab }) {
                    onResult(null)
                    return@onClient
                }
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    onResult(failure)
                } else {
                    tab.session.reload(content.text)
                    tab.stamp = content.stamp
                    tab.readOnly = content.readOnly
                    onResult(null)
                }
            }
        }
    }

    fun createFile(
        packId: PackId,
        relativePath: String,
        onResult: (WorkspaceError?) -> Unit = {},
    ) {
        val path = WorkspacePath.parse(packId, relativePath)
            ?: run {
                onResult(WorkspaceError.PathRejected("invalid path: $relativePath"))
                return
            }
        WorkspacePathRules.validateNewFile(path)?.let {
            onResult(WorkspaceError.PathRejected(it))
            return
        }
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }

        val content = templateFor(path).toByteArray(StandardCharsets.UTF_8)
        handle.backend.create(path, content).whenComplete { result, error ->
            onClient {
                val failure = error.workspaceErrorOrNull()
                if (failure != null) {
                    onResult(failure)
                    return@onClient
                }
                when (result) {
                    is WriteResult.Success -> {
                        refreshParent(path)
                        openFile(path, onResult)
                    }

                    is WriteResult.Conflict -> onResult(WorkspaceError.AlreadyExists("file already exists"))
                    is WriteResult.Failure -> onResult(result.error)
                    null -> onResult(WorkspaceError.Io("empty create result"))
                }
            }
        }
    }

    fun rename(
        source: WorkspacePath,
        targetRelativePath: String,
        onResult: (WorkspaceError?) -> Unit = {},
    ) {
        val target = WorkspacePath.parse(source.packId, targetRelativePath)
            ?: run {
                onResult(WorkspaceError.PathRejected("invalid path: $targetRelativePath"))
                return
            }
        WorkspacePathRules.validateRename(target)?.let {
            onResult(WorkspaceError.PathRejected(it))
            return
        }
        WorkspacePathRules.validateNewFile(target)?.let {
            onResult(WorkspaceError.PathRejected(it))
            return
        }
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }

        handle.backend.read(source).whenComplete { content, readError ->
            val failure = readError.workspaceErrorOrNull()
            if (failure != null) {
                onClient { onResult(failure) }
                return@whenComplete
            }
            handle.backend.rename(source, target, content.stamp).whenComplete { result, error ->
                onClient {
                    val renameFailure = error.workspaceErrorOrNull()
                    if (renameFailure != null) {
                        onResult(renameFailure)
                        return@onClient
                    }
                    when (result) {
                        is WriteResult.Success -> {
                            tabs.firstOrNull { it.path == source }?.path = target
                            refreshParent(source)
                            refreshParent(target)
                            tree.select(target)
                            onResult(null)
                        }

                        is WriteResult.Conflict -> onResult(WorkspaceError.Conflict("file changed on disk"))
                        is WriteResult.Failure -> onResult(result.error)
                        null -> onResult(WorkspaceError.Io("empty rename result"))
                    }
                }
            }
        }
    }

    fun delete(
        path: WorkspacePath,
        onResult: (WorkspaceError?) -> Unit = {},
    ) {
        if (!valid) {
            onResult(WorkspaceError.WorkspaceClosed())
            return
        }
        handle.backend.read(path).whenComplete { content, readError ->
            val failure = readError.workspaceErrorOrNull()
            if (failure != null) {
                onClient { onResult(failure) }
                return@whenComplete
            }
            handle.backend.delete(path, content.stamp).whenComplete { result, error ->
                onClient {
                    val deleteFailure = error.workspaceErrorOrNull()
                    if (deleteFailure != null) {
                        onResult(deleteFailure)
                        return@onClient
                    }
                    when (result) {
                        is WriteResult.Success -> {
                            tabs.indexOfFirst { it.path == path }
                                    .takeIf { it >= 0 }
                                    ?.let { closeTab(it) }
                            tree.remove(path)
                            refreshParent(path)
                            onResult(null)
                        }

                        is WriteResult.Conflict -> onResult(WorkspaceError.Conflict("file changed on disk"))
                        is WriteResult.Failure -> onResult(result.error)
                        null -> onResult(WorkspaceError.Io("empty delete result"))
                    }
                }
            }
        }
    }

    fun invalidate() {
        if (!valid) return
        valid = false
        tabs.forEach { it.readOnly = true }
    }

    fun selectedEntry() = tree.selectedPath?.let(tree::entry)

    private fun refreshParent(path: WorkspacePath) {
        path.parent()?.let { requestChildren(it) } ?: loadRoot()
    }

    private fun templateFor(path: WorkspacePath): String {
        val name = path.fileName ?: ""
        return when (WorkspacePathRules.extension(name)) {
            "mcfunction" -> ""

            "json" -> "{}\n"

            "mcmeta" -> /* language=JSON */ """
            {
              "pack": {
                "pack_format": ${SharedConstants.DATA_PACK_FORMAT_MAJOR},
                "description": "DataBench"
              }
            }
            """.trimIndent()

            else -> ""
        }
    }

    private fun onClient(action: () -> Unit) {
        clientExecutor.execute(action)
    }

    private fun Throwable?.workspaceErrorOrNull(): WorkspaceError? =
        when {
            this == null -> null
            else -> (when (this) {
                is CompletionException if this.cause != null -> this.cause!!
                else -> this
            }).asWorkspaceError()
        }

}
