package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.theme.UiMetrics
import top.likoslupus.databench.client.widget.CodeEditorWidget
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.ProjectTree
import top.likoslupus.databench.client.widget.TabStrip
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.*

class DataBenchScreen(
    private val viewModel: WorkbenchViewModel,
) : Screen(Component.translatable("screen.databench.editor")) {

    private lateinit var tree: ProjectTree
    private lateinit var tabStrip: TabStrip
    private var editor: CodeEditorWidget? = null
    private var editorId: DocumentId? = null

    private lateinit var newButton: FlatButton
    private lateinit var renameButton: FlatButton
    private lateinit var deleteButton: FlatButton
    private lateinit var saveButton: FlatButton
    private lateinit var revertButton: FlatButton
    private lateinit var refreshButton: FlatButton

    private var statusMessage: UiMessage? = null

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
        editor = null
        editorId = null
        tree = ProjectTree(
            x = treeX,
            y = treeY,
            width = treeWidth,
            height = (statusY - treeY).coerceAtLeast(20),
            state = { viewModel.state.project },
            font = font,
            onSelect = { path -> path?.let { viewModel.dispatch(WorkbenchIntent.SelectPath(it)) } },
            onToggle = { path -> viewModel.dispatch(WorkbenchIntent.ToggleDirectory(path)) },
            onOpen = { path -> viewModel.dispatch(WorkbenchIntent.OpenFile(path)) },
            onScroll = { row -> viewModel.dispatch(WorkbenchIntent.ScrollTree(row)) },
            onFocusRequested = { setInitialFocus(tree) },
            onDeleteRequested = ::requestDelete,
        )
        addRenderableWidget(tree)

        tabStrip = TabStrip(
            x = contentX,
            y = tabsY,
            width = contentWidth,
            height = UiMetrics.TAB_HEIGHT,
            state = { viewModel.state },
            font = font,
            onSelect = { id -> viewModel.dispatch(WorkbenchIntent.ActivateDocument(id)) },
            onClose = { id -> viewModel.dispatch(WorkbenchIntent.CloseDocument(id)) },
        )
        addRenderableWidget(tabStrip)

        createButtons()
        syncEditorWidget()
        setInitialFocus(editor ?: tree)
        processEffects()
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
            x, toolbarY + 3, 64, 20,
            Component.translatable("screen.databench.save_all"),
            font,
            onPress = { viewModel.dispatch(WorkbenchIntent.SaveAll) },
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 68

        revertButton = FlatButton(
            x, toolbarY + 3, 68, 20,
            Component.translatable("screen.databench.revert"),
            font,
            onPress = {
                activeDocumentId()?.let {
                    viewModel.dispatch(
                        WorkbenchIntent.RevertDocument(
                            it
                        )
                    )
                }
            },
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
        x += 72

        refreshButton = FlatButton(
            x, toolbarY + 3, 96, 20,
            Component.translatable("screen.databench.refresh"),
            font,
            onPress = { viewModel.dispatch(WorkbenchIntent.RefreshWorkspace) },
            centered = false,
            showBackground = false,
        ).also { addRenderableWidget(it) }
    }

    override fun tick() {
        super.tick()
        viewModel.syncEditorState()
        syncEditorWidget()
        updateButtons()
        processEffects()
    }

    private fun syncEditorWidget() {
        val state = viewModel.state
        val targetId = state.activeDocumentId
        if (targetId == editorId && editor != null) {
            editor?.readOnly = activeTab(state)?.readOnly ?: true
            return
        }
        editor?.let(::removeWidget)
        editor = null
        editorId = targetId
        val tab = activeTab(state) ?: return
        val session = viewModel.activeEditor ?: return
        lateinit var widget: CodeEditorWidget
        widget = CodeEditorWidget(
            x = contentX,
            y = editorY,
            width = contentWidth,
            height = (statusY - editorY).coerceAtLeast(40),
            session = session,
            font = font,
            onFocusRequested = { setInitialFocus(widget) },
            readOnly = tab.readOnly || state.workspace is WorkspaceUiState.Invalidated,
        )
        editor = widget
        addRenderableWidget(widget)
        setInitialFocus(widget)
    }

    private fun updateButtons() {
        val state = viewModel.state
        val actions = state.actions
        newButton.active = actions.canCreateFile
        renameButton.active = actions.canRename
        deleteButton.active = actions.canDelete
        saveButton.active = actions.canSaveAll
        revertButton.active = actions.canRevert
        refreshButton.active = actions.canRefresh
    }

    private fun processEffects() {
        viewModel.pollEffects().forEach(::handleEffect)
    }

    private fun handleEffect(effect: WorkbenchEffect) {
        when (effect) {
            is WorkbenchEffect.ShowMessage -> {
                statusMessage = effect.message
            }

            is WorkbenchEffect.FocusDocument -> {
                if (effect.documentId == editorId) {
                    editor?.let(::setInitialFocus)
                }
            }

            is WorkbenchEffect.RequestConfirmation -> {
                showConfirmation(effect.request)
            }
        }
    }

    private fun showConfirmation(request: ConfirmationRequest) {
        minecraft.setScreen(
            ConfirmActionScreen(
                title = request.title.toComponent(),
                message = request.message.toComponent(),
                confirmLabel = request.confirmLabel.toComponent(),
                dangerous = request.dangerous,
                onConfirm = {
                    when (request.kind) {
                        ConfirmationKind.CLOSE_DOCUMENT -> {
                            request.documentId?.let {
                                viewModel.dispatch(WorkbenchIntent.ConfirmCloseDocument(it))
                            }
                            returnToWorkbench()
                        }

                        ConfirmationKind.REVERT_DOCUMENT -> {
                            request.documentId?.let {
                                viewModel.dispatch(WorkbenchIntent.ConfirmRevertDocument(it))
                            }
                            returnToWorkbench()
                        }

                        ConfirmationKind.CLOSE_WORKBENCH -> {
                            viewModel.dispatch(WorkbenchIntent.DiscardAll)
                            minecraft.execute { minecraft.setScreen(null) }
                        }
                    }
                },
                onCancel = { returnToWorkbench() },
            )
        )
    }

    private fun returnToWorkbench() {
        minecraft.execute { minecraft.setScreen(this) }
    }

    private fun requestNew() {
        if (!viewModel.state.actions.canCreateFile) return
        val pack = viewModel.writablePackId() ?: return
        minecraft.setScreen(
            PathInputScreen(
                mode = PathInputScreen.Mode.NEW,
                packId = pack,
                initial = initialNewPath(),
                back = this,
                onSubmit = { raw, callback ->
                    viewModel.createFile(pack, raw, callback)
                },
            )
        )
    }

    private fun requestRename() {
        if (!viewModel.state.actions.canRename) return
        val entry = viewModel.selectedEntry() ?: return
        minecraft.setScreen(
            PathInputScreen(
                mode = PathInputScreen.Mode.RENAME,
                packId = entry.path.packId,
                initial = entry.path.relativeString(),
                source = entry.path,
                back = this,
                onSubmit = { raw, callback ->
                    viewModel.renameFile(entry.path, raw, callback)
                },
            )
        )
    }

    private fun requestDelete() {
        if (!viewModel.state.actions.canDelete) return
        val entry = viewModel.selectedEntry() ?: return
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
                    viewModel.deleteFile(entry.path) { message ->
                        if (message != null) statusMessage = message
                    }
                    returnToWorkbench()
                },
                onCancel = { returnToWorkbench() },
            )
        )
    }

    private fun activeDocumentId(): DocumentId? =
        viewModel.state.activeDocumentId

    private fun activeTab(state: WorkbenchUiState) =
        state.tabs.firstOrNull { it.documentId == state.activeDocumentId }

    private fun initialNewPath(): String {
        val selected = viewModel.selectedEntry()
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
        val state = viewModel.state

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

        if (state.workspace is WorkspaceUiState.Ready && state.project.rows.size <= 1) {
            extractor.text(
                font,
                Component.translatable("screen.databench.project.empty"),
                treeX + 8,
                treeY + UiMetrics.TREE_ROW_HEIGHT + 8,
                DataBenchTheme.TEXT_DISABLED,
            )
        }

        val active = activeTab(state)
        if (active != null) {
            val path = active.path.segments.joinToString("  >  ")
            val visible = font.plainSubstrByWidth(path, contentWidth - 8)
            extractor.text(font, visible, contentX, breadcrumbY + 4, DataBenchTheme.TEXT_MUTED)
        }

        val status = when {
            state.workspace is WorkspaceUiState.Invalidated ->
                Component.translatable("screen.databench.workspace.disconnected")

            state.workspace is WorkspaceUiState.Failed ->
                Component.literal("Workspace failed")

            active != null -> Component.literal(active.path.toString())
            else -> Component.translatable("screen.databench.no_file")
        }
        val statusText = font.plainSubstrByWidth(status.string, (width / 2).coerceAtLeast(1))
        extractor.text(font, statusText, UiMetrics.OUTER, statusY + 6, DataBenchTheme.TEXT_MUTED)

        val editorSession = viewModel.activeEditor
        if (editorSession != null) {
            val index = editorSession.controller.lineIndex()
            val caret = editorSession.controller.selection.caret
            val line = index.lineOf(caret) + 1
            val column = index.columnOf(caret) + 1
            val ro = if (active?.readOnly == true) "  RO" else ""
            val busy = if (state.busy) "  Working" else ""
            val suffix = "Ln $line, Col $column  UTF-8$ro$busy"
            extractor.text(
                font,
                suffix,
                width - UiMetrics.OUTER - font.width(suffix),
                statusY + 6,
                DataBenchTheme.TEXT_MUTED,
            )
        }

        if (active == null) {
            extractor.centeredText(
                font,
                Component.translatable("screen.databench.no_file.hint"),
                contentX + contentWidth / 2,
                editorY + 40,
                DataBenchTheme.TEXT_DISABLED,
            )
        }

        statusMessage?.let { message ->
            extractor.text(
                font,
                message.toComponent(),
                contentX,
                height - UiMetrics.STATUS_HEIGHT - 2 - font.lineHeight,
                when (message.severity) {
                    MessageSeverity.INFO -> DataBenchTheme.TEXT_MUTED
                    MessageSeverity.WARNING -> DataBenchTheme.WARNING
                    MessageSeverity.ERROR -> DataBenchTheme.ERROR
                },
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val control = event.modifiers() and GLFW.GLFW_MOD_CONTROL != 0
        val alt = event.modifiers() and GLFW.GLFW_MOD_ALT != 0
        val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        if (shift && event.key() == GLFW.GLFW_KEY_F6) {
            requestRename()
            return true
        }
        if (control && event.key() == GLFW.GLFW_KEY_S) {
            viewModel.dispatch(WorkbenchIntent.SaveAll)
            return true
        }
        if (event.key() == GLFW.GLFW_KEY_F5) {
            viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
            return true
        }
        if (control && event.key() == GLFW.GLFW_KEY_W) {
            activeDocumentId()?.let {
                viewModel.dispatch(WorkbenchIntent.CloseDocument(it))
            }
            return true
        }
        if (alt && event.key() == GLFW.GLFW_KEY_1) {
            setInitialFocus(tree)
            return true
        }
        return super.keyPressed(event)
    }

    override fun onClose() {
        if (viewModel.state.tabs.any { it.dirty }) {
            viewModel.requestCloseWorkbench()
            return
        }
        super.onClose()
    }

    override fun isPauseScreen(): Boolean =
        false

}
