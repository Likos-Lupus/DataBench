package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.session.WorkspaceSession
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.theme.UiMetrics
import top.likoslupus.databench.client.widget.CodeEditorWidget
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.ProjectTree
import top.likoslupus.databench.client.widget.TabStrip
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.EntryKind
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class DataBenchScreen(
    private val session: WorkspaceSession,
) : Screen(Component.translatable("screen.databench.editor")) {

    private lateinit var tree: ProjectTree
    private lateinit var tabStrip: TabStrip
    private var editor: CodeEditorWidget? = null

    private lateinit var newButton: FlatButton
    private lateinit var renameButton: FlatButton
    private lateinit var deleteButton: FlatButton
    private lateinit var saveButton: FlatButton
    private lateinit var reloadButton: FlatButton
    private lateinit var refreshButton: FlatButton

    private val treeWidth = UiMetrics.TREE_DEFAULT_WIDTH
    private val treeX = UiMetrics.OUTER
    private val contentX = treeX + treeWidth + UiMetrics.OUTER
    private val contentWidth: Int
        get() = (width - contentX - UiMetrics.OUTER).coerceAtLeast(80)
    private val toolbarY = 0
    private val tabsY = UiMetrics.TOOLBAR_HEIGHT
    private val breadcrumbY = tabsY + UiMetrics.TAB_HEIGHT
    private val editorY = breadcrumbY + 18
    private val statusY: Int
        get() = height - UiMetrics.STATUS_HEIGHT
    private val treeY = tabsY + UiMetrics.HEADER_HEIGHT

    override fun init() {
        tree = ProjectTree(
            x = treeX,
            y = treeY,
            width = treeWidth,
            height = (statusY - treeY).coerceAtLeast(20),
            session = session,
            font = font,
            onOpen = ::openFile,
            onRequestChildren = { path ->
                session.requestChildren(path) { error ->
                    if (error != null) session.statusMessage = describe(error)
                }
            },
            onRenameRequested = ::requestRename,
            onDeleteRequested = ::requestDelete,
        )
        addRenderableWidget(tree)

        tabStrip = TabStrip(
            x = contentX,
            y = tabsY,
            width = contentWidth,
            height = UiMetrics.TAB_HEIGHT,
            session = session,
            font = font,
            onSelect = { index ->
                session.activate(index)
                minecraft.setScreen(DataBenchScreen(session))
            },
            onClose = ::requestCloseTab,
        )
        addRenderableWidget(tabStrip)

        editor = session.activeTab?.let { tab ->
            CodeEditorWidget(
                x = contentX,
                y = editorY,
                width = contentWidth,
                height = (statusY - editorY).coerceAtLeast(40),
                session = tab.session,
                font = font,
                readOnly = tab.readOnly || !session.valid,
            )
        }?.also(::addRenderableWidget)

        createButtons()
        setInitialFocus(editor ?: tree)
    }

    private fun createButtons() {
        var x = UiMetrics.OUTER
        newButton = FlatButton(
            x, toolbarY + 3, 52, 20,
            Component.translatable("screen.databench.new_file"),
            font,
            onPress = ::requestNew,
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 56

        renameButton = FlatButton(
            x, toolbarY + 3, 64, 20,
            Component.translatable("screen.databench.rename"),
            font,
            onPress = ::requestRename,
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 68

        deleteButton = FlatButton(
            x, toolbarY + 3, 56, 20,
            Component.translatable("screen.databench.delete"),
            font,
            onPress = ::requestDelete,
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 68

        saveButton = FlatButton(
            x, toolbarY + 3, 48, 20,
            Component.translatable("screen.databench.save"),
            font,
            onPress = ::saveActive,
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 52

        reloadButton = FlatButton(
            x, toolbarY + 3, 58, 20,
            Component.translatable("screen.databench.reload"),
            font,
            onPress = ::reloadActive,
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 64

        refreshButton = FlatButton(
            x, toolbarY + 3, 60, 20,
            Component.translatable("screen.databench.refresh"),
            font,
            onPress = {
                session.loadRoot { error ->
                    if (error != null) session.statusMessage = describe(error)
                }
            },
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
    }

    override fun tick() {
        super.tick()
        updateButtons()
    }

    private fun updateButtons() {
        editor?.readOnly = session.activeTab?.let { it.readOnly || !session.valid } ?: true
        val tab = session.activeTab
        val entry = selectedEntry()
        val writable = tab != null && !tab.readOnly && session.valid
        newButton.active = session.valid && writablePack() != null
        renameButton.active = session.valid && entry?.kind == EntryKind.FILE &&
                !entry.readOnly &&
                WorkspacePathRules.validateRename(entry.path) == null
        deleteButton.active = session.valid && entry?.kind == EntryKind.FILE &&
                !entry.readOnly &&
                WorkspacePathRules.validateDelete(entry.path) == null
        saveButton.active = writable
        reloadButton.active = tab != null && session.valid
        refreshButton.active = session.valid
    }

    private fun openFile(path: WorkspacePath) {
        session.openFile(path) { error ->
            if (error != null) {
                showError(error)
            } else {
                minecraft.setScreen(DataBenchScreen(session))
            }
        }
    }

    private fun saveActive() {
        session.saveActive { error ->
            if (error != null) {
                showError(error)
            } else {
                session.statusMessage = "Saved"
            }
        }
    }

    private fun reloadActive() {
        val tab = session.activeTab ?: return
        if (tab.session.isDirty) {
            minecraft.setScreen(
                ConfirmActionScreen(
                    title = Component.translatable("screen.databench.reload"),
                    message = Component.translatable("screen.databench.reload.confirm", tab.name),
                    confirmLabel = Component.translatable("screen.databench.reload"),
                    dangerous = true,
                    onConfirm = {
                        session.reloadActive { error ->
                            if (error != null) showError(error) else minecraft.setScreen(
                                DataBenchScreen(session)
                            )
                        }
                    },
                    onCancel = { minecraft.setScreen(DataBenchScreen(session)) },
                )
            )
        } else {
            session.reloadActive { error ->
                if (error != null) showError(error) else minecraft.setScreen(DataBenchScreen(session))
            }
        }
    }

    private fun requestNew() {
        val pack = writablePack() ?: return
        val initial = initialNewPath()
        minecraft.setScreen(
            PathInputScreen(
                session = session,
                mode = PathInputScreen.Mode.NEW,
                packId = pack.path.packId,
                initial = initial,
                back = DataBenchScreen(session),
            )
        )
    }

    private fun requestRename() {
        val entry = selectedEntry()
        if (entry == null || entry.kind != EntryKind.FILE ||
            entry.readOnly || WorkspacePathRules.validateRename(entry.path) != null
        ) {
            return
        }
        minecraft.setScreen(
            PathInputScreen(
                session = session,
                mode = PathInputScreen.Mode.RENAME,
                packId = entry.path.packId,
                initial = entry.path.relativeString(),
                source = entry.path,
                back = DataBenchScreen(session),
            )
        )
    }

    private fun requestDelete() {
        val entry = selectedEntry()
        if (entry == null || entry.kind != EntryKind.FILE ||
            entry.readOnly || WorkspacePathRules.validateDelete(entry.path) != null
        ) {
            return
        }
        minecraft.setScreen(
            ConfirmActionScreen(
                title = Component.translatable("screen.databench.delete.title"),
                message = Component.translatable(
                    "screen.databench.delete.message",
                    entry.path.toString()
                ),
                confirmLabel = Component.translatable("screen.databench.delete"),
                dangerous = true,
                onConfirm = {
                    session.delete(entry.path) { error ->
                        if (error != null) {
                            showError(error)
                        } else {
                            minecraft.setScreen(DataBenchScreen(session))
                        }
                    }
                },
                onCancel = { minecraft.setScreen(DataBenchScreen(session)) },
            )
        )
    }

    private fun requestCloseTab(index: Int) {
        val tab = session.tabs.getOrNull(index) ?: return
        if (!tab.session.isDirty) {
            session.closeTab(index)
            minecraft.setScreen(DataBenchScreen(session))
            return
        }
        minecraft.setScreen(
            ConfirmActionScreen(
                title = Component.translatable("screen.databench.unsaved"),
                message = Component.translatable("screen.databench.unsaved.message", tab.name),
                confirmLabel = Component.translatable("screen.databench.unsaved.discard"),
                dangerous = true,
                onConfirm = {
                    session.closeTab(index)
                    minecraft.setScreen(DataBenchScreen(session))
                },
                onCancel = { minecraft.setScreen(DataBenchScreen(session)) },
            )
        )
    }

    private fun selectedEntry(): FileEntry? =
        session.selectedEntry()

    private fun writablePack(): FileEntry? {
        val selected = session.selectedEntry()
        if (selected != null) {
            val root = session.tree.entry(WorkspacePath.packRoot(selected.path.packId))
            if (root != null && !root.readOnly) return root
        }
        session.activeTab?.let { tab ->
            val root = session.tree.entry(WorkspacePath.packRoot(tab.path.packId))
            if (root != null && !root.readOnly) return root
        }
        return session.tree.rows()
                .asSequence()
                .mapNotNull { it.path }
                .filter { it.isPackRoot }
                .mapNotNull(session.tree::entry)
                .firstOrNull { !it.readOnly }
    }

    private fun initialNewPath(): String {
        val selected = session.selectedEntry()
        if (selected != null) {
            val base = if (selected.isDirectory) selected.path.relative else selected.path.relative.dropLast(
                1
            )
            val prefix = base.joinToString("/")
            return if (prefix.isEmpty()) {
                "data/example/function/new.mcfunction"
            } else {
                "$prefix/new.mcfunction"
            }
        }
        return "data/example/function/new.mcfunction"
    }

    private fun showError(error: WorkspaceError) {
        minecraft.setScreen(
            WorkspaceMessageScreen(
                title = Component.translatable("screen.databench.error"),
                message = Component.literal(describe(error)),
                back = DataBenchScreen(session),
            )
        )
    }

    private fun describe(error: WorkspaceError): String =
        error.detail ?: when (error) {
            is WorkspaceError.PathRejected -> "The path is not valid."
            is WorkspaceError.NotFound -> "The file no longer exists."
            is WorkspaceError.AlreadyExists -> "That path already exists."
            is WorkspaceError.NotAFile -> "This is not an editable file."
            is WorkspaceError.NotADirectory -> "That is not a directory."
            is WorkspaceError.ReadOnly -> "This pack is read-only."
            is WorkspaceError.TooLarge -> "The file is too large."
            is WorkspaceError.InvalidUtf8 -> "The file is not valid UTF-8."
            is WorkspaceError.PermissionDenied -> "Permission denied."
            is WorkspaceError.InsufficientSpace -> "There is not enough disk space."
            is WorkspaceError.Conflict -> "The file changed on disk."
            is WorkspaceError.WorkspaceClosed -> "The workspace is no longer available."
            is WorkspaceError.Io -> "The file operation failed."
        }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, DataBenchTheme.BACKGROUND)
        extractor.fill(0, toolbarY, width, UiMetrics.TOOLBAR_HEIGHT, DataBenchTheme.PANEL)
        extractor.fill(treeX, tabsY, treeX + treeWidth, treeY, DataBenchTheme.PANEL)
        extractor.fill(0, statusY, width, height, DataBenchTheme.PANEL)
        extractor.fill(
            0,
            UiMetrics.TOOLBAR_HEIGHT - 1,
            width,
            UiMetrics.TOOLBAR_HEIGHT,
            DataBenchTheme.BORDER
        )
        extractor.fill(
            treeX + treeWidth + 3,
            tabsY,
            treeX + treeWidth + 4,
            statusY,
            DataBenchTheme.BORDER
        )
        extractor.fill(0, statusY, width, statusY + 1, DataBenchTheme.BORDER)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)

        extractor.text(
            font,
            Component.translatable("screen.databench.project"),
            treeX + 4,
            tabsY + (UiMetrics.HEADER_HEIGHT - font.lineHeight) / 2,
            DataBenchTheme.TEXT_MUTED,
        )
        extractor.text(
            font,
            Component.literal("DataBench"),
            width - 72,
            (UiMetrics.TOOLBAR_HEIGHT - font.lineHeight) / 2,
            DataBenchTheme.TEXT_DISABLED,
        )

        if (session.tree.rows().size <= 1 && session.valid) {
            extractor.text(
                font,
                Component.translatable("screen.databench.project.empty"),
                treeX + 8,
                treeY + UiMetrics.TREE_ROW_HEIGHT + 8,
                DataBenchTheme.TEXT_DISABLED,
            )
        }

        val tab = session.activeTab
        if (tab != null) {
            val path = tab.path.segments.joinToString("  >  ")
            val visible = font.plainSubstrByWidth(path, contentWidth - 8)
            extractor.text(font, visible, contentX, breadcrumbY + 4, DataBenchTheme.TEXT_MUTED)
        }

        val status = if (!session.valid) {
            Component.translatable("screen.databench.workspace.disconnected")
        } else {
            tab?.let { Component.literal(it.path.toString()) }
                ?: Component.translatable("screen.databench.no_file")
        }
        val statusText = font.plainSubstrByWidth(status.string, (width / 2).coerceAtLeast(1))
        extractor.text(font, statusText, UiMetrics.OUTER, statusY + 6, DataBenchTheme.TEXT_MUTED)

        if (tab != null) {
            val index = tab.session.controller.lineIndex()
            val caret = tab.session.controller.selection.caret
            val line = index.lineOf(caret) + 1
            val column = index.columnOf(caret) + 1
            val lineText = "Ln $line, Col $column"
            val ro = if (tab.readOnly) "  RO" else ""
            val suffix = "$lineText  UTF-8$ro"
            extractor.text(
                font,
                suffix,
                width - UiMetrics.OUTER - font.width(suffix),
                statusY + 6,
                DataBenchTheme.TEXT_MUTED,
            )
        }

        if (tab == null) {
            extractor.centeredText(
                font,
                Component.translatable("screen.databench.no_file.hint"),
                contentX + contentWidth / 2,
                editorY + 40,
                DataBenchTheme.TEXT_DISABLED,
            )
        }

        session.statusMessage?.let { message ->
            extractor.text(
                font,
                message,
                contentX,
                height - UiMetrics.STATUS_HEIGHT - 2 - font.lineHeight,
                DataBenchTheme.WARNING,
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val control = event.modifiers() and GLFW.GLFW_MOD_CONTROL != 0
        val alt = event.modifiers() and GLFW.GLFW_MOD_ALT != 0
        if (control && event.key() == GLFW.GLFW_KEY_S) {
            saveActive()
            return true
        }
        if (control && event.key() == GLFW.GLFW_KEY_W) {
            session.activeIndex.takeIf { it >= 0 }?.let(::requestCloseTab)
            return true
        }
        if (alt && event.key() == GLFW.GLFW_KEY_1) {
            setInitialFocus(tree)
            return true
        }
        return super.keyPressed(event)
    }

    override fun onClose() {
        if (!session.hasDirtyTabs) {
            super.onClose()
            return
        }
        minecraft.setScreen(
            ConfirmActionScreen(
                title = Component.translatable("screen.databench.unsaved"),
                message = Component.translatable("screen.databench.unsaved.all"),
                confirmLabel = Component.translatable("screen.databench.unsaved.discard_all"),
                dangerous = true,
                onConfirm = {
                    session.discardAll()
                    minecraft.setScreen(null)
                },
                onCancel = { minecraft.setScreen(DataBenchScreen(session)) },
            )
        )
    }

    override fun isPauseScreen(): Boolean =
        false

}
