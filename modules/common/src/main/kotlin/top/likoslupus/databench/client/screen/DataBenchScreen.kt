package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.theme.ThemePreviewScreen
import top.likoslupus.databench.client.widget.*
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionScope
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.*
import kotlin.math.roundToInt

class DataBenchScreen(
    internal val viewModel: WorkbenchViewModel,
) : Screen(Component.translatable("screen.databench.editor")) {

    private lateinit var chrome: WorkbenchChrome
    private var projectTree: ProjectTree? = null
    private var projectFilter: EditBox? = null
    private lateinit var editorHost: WorkbenchEditorHost
    private val toolLists = HashMap<ToolWindowZone, Pair<ToolWindowId, ToolWindowList>>()
    private val popups = ArrayList<PopupMenu>()
    private var statusMessage: UiMessage? = null
    private var lastShiftPress: Long = 0L
    private var lastCaretDocument: DocumentId? = null
    private var lastCaretOffset: Int = -1
    private var pendingFocus: DocumentId? = null
    private var physicalWidth = 0
    private var physicalHeight = 0
    private var physicalInitialized = false
    private var appliedUiScale = 1f

    override fun init() {
        if (!physicalInitialized) {
            physicalWidth = width
            physicalHeight = height
            physicalInitialized = true
        }
        appliedUiScale = viewModel.state.uiScale.coerceIn(0.5f, 2f)
        width = (physicalWidth / appliedUiScale).roundToInt().coerceAtLeast(1)
        height = (physicalHeight / appliedUiScale).roundToInt().coerceAtLeast(1)
        clearWidgets()
        popups.clear()
        projectTree = null
        projectFilter = null
        toolLists.clear()

        chrome = WorkbenchChrome(
            x = 0,
            y = 0,
            width = width,
            height = height,
            state = { viewModel.state },
            breadcrumbs = { WorkbenchContentBuilder.breadcrumbs(viewModel.state) },
            font = font,
            uiScale = { appliedUiScale },
            onAction = { viewModel.performAction(it) },
            onToolWindow = { id ->
                viewModel.dispatch(
                    if (viewModel.state.layout.isVisible(id)) WorkbenchIntent.HideToolWindow(id)
                    else WorkbenchIntent.ShowToolWindow(id)
                )
            },
            onHideZone = { viewModel.dispatch(WorkbenchIntent.HideToolWindowZone(it)) },
            onToggleMaximized = { viewModel.dispatch(WorkbenchIntent.ToggleToolWindowMaximized(it)) },
            onTogglePin = { viewModel.dispatch(WorkbenchIntent.ToggleToolWindowPin(it)) },
            onSetFraction = { zone, fraction ->
                viewModel.dispatch(WorkbenchIntent.SetZoneFraction(zone, fraction))
            },
            onSetSplitFraction = { zone, fraction ->
                viewModel.dispatch(WorkbenchIntent.SetZoneSplitFraction(zone, fraction))
            },
            onSetSideSplitFraction = { fraction ->
                viewModel.dispatch(WorkbenchIntent.SetSideSplitFraction(fraction))
            },
            onStripeMenu = ::showStripeMenu,
            onBreadcrumb = ::openBreadcrumb,
            onMainMenu = ::showMainMenu,
        )
        addRenderableOnly(chrome)
        editorHost = WorkbenchEditorHost(
            viewModel = viewModel,
            font = font,
            addWidget = { addRenderableWidget(it) },
            removeWidget = { removeWidget(it) },
            requestFocus = { setInitialFocus(it) },
            onTabContext = ::showTabContext,
            onTabOverflow = ::showTabOverflow,
            onEditorContext = ::showEditorContext,
        )
        syncLayout()
        setInitialFocus(
            editorHost.editor(viewModel.state.activeGroup)
                ?: projectTree
                ?: chrome
        )
        processEffects()
    }

    override fun tick() {
        super.tick()
        val scale = viewModel.state.uiScale.coerceIn(0.5f, 2f)
        val expectedWidth = (physicalWidth / scale).roundToInt().coerceAtLeast(1)
        val expectedHeight = (physicalHeight / scale).roundToInt().coerceAtLeast(1)
        if (scale != appliedUiScale || width != expectedWidth || height != expectedHeight) {
            val oldExpectedWidth = (physicalWidth / appliedUiScale).roundToInt().coerceAtLeast(1)
            val oldExpectedHeight = (physicalHeight / appliedUiScale).roundToInt().coerceAtLeast(1)
            if (scale != appliedUiScale &&
                (width != oldExpectedWidth || height != oldExpectedHeight)
            ) {
                physicalWidth = width
                physicalHeight = height
            } else if (scale == appliedUiScale) {
                physicalWidth = width
                physicalHeight = height
            }
            init()
            return
        }
        viewModel.syncEditorState()
        val activeEditor = viewModel.activeEditor
        val activeId = viewModel.state.activeDocumentId
        val caret = activeEditor?.controller?.selection?.caret
        if (caret != null && (activeId != lastCaretDocument || caret != lastCaretOffset)) {
            lastCaretDocument = activeId
            lastCaretOffset = caret
            viewModel.refreshStatus()
        }
        processEffects()
        syncLayout()
        pendingFocus?.let { documentId ->
            val group = viewModel.state.activeGroup
            val editor = editorHost.editor(group)
            if (editor != null && editorHost.editorDocument(group) == documentId) {
                setInitialFocus(editor)
                pendingFocus = null
            }
        }
        updateFocusDocument()
    }

    override fun resize(width: Int, height: Int) {
        physicalWidth = width
        physicalHeight = height
        physicalInitialized = true
        init()
    }

    private fun syncLayout() {
        chrome.setWidth(width)
        chrome.setHeight(height)
        val state = viewModel.state
        val rects = chrome.rects()

        editorHost.sync(rects.editor, state)

        syncProject(rects, state)
        syncZoneLists(rects, state)
    }

    private fun syncProject(rects: WorkbenchRects, state: WorkbenchUiState) {
        val projectZone = rects.zone(ToolWindowZone.LEFT_TOP)
        val projectOpen = state.layout.zone(ToolWindowZone.LEFT_TOP).open == ToolWindowId.PROJECT
        if (projectZone == null || !projectOpen) {
            projectTree?.let(::removeWidget)
            projectFilter?.let(::removeWidget)
            projectTree = null
            projectFilter = null
            return
        }
        val rect = projectZone.content
        val filterY = rect.y + SpacingTokens.XS

        val filter = projectFilter ?: EditBox(
            font,
            rect.x + SpacingTokens.S,
            filterY,
            (rect.width - SpacingTokens.L).coerceAtLeast(40),
            14,
            Component.translatable("screen.databench.project.filter"),
        ).also { box ->
            box.setMaxLength(120)
            box.isBordered = false
            box.setTextColor(ColorTokens.TEXT_PRIMARY)
            box.setHint(Component.translatable("screen.databench.project.filter"))
            box.setResponder {
                viewModel.dispatch(WorkbenchIntent.SetProjectFilter(it))
            }
            addRenderableWidget(box)
        }
        if (filter.value != state.project.filter) filter.value = state.project.filter
        projectFilter = filter
        filter.x = rect.x + SpacingTokens.S
        filter.y = filterY
        filter.setWidth((rect.width - SpacingTokens.L).coerceAtLeast(40))
        filter.setHeight(14)

        val treeY = filterY + 18
        val tree = projectTree ?: ProjectTree(
            x = rect.x,
            y = treeY,
            width = rect.width,
            height = (rect.bottom - treeY).coerceAtLeast(1),
            state = { viewModel.state.project },
            font = font,
            onSelect = { path -> path?.let { viewModel.dispatch(WorkbenchIntent.SelectPath(it)) } },
            onToggle = { path -> viewModel.dispatch(WorkbenchIntent.ToggleDirectory(path)) },
            onOpen = { path -> viewModel.dispatch(WorkbenchIntent.OpenFile(path)) },
            onScroll = { row -> viewModel.dispatch(WorkbenchIntent.ScrollTree(row)) },
            onFocusRequested = { setInitialFocus(projectTree ?: chrome) },
            onDeleteRequested = {
                viewModel.selectedEntry()?.path?.let { path ->
                    viewModel.dispatch(WorkbenchIntent.SelectPath(path))
                    viewModel.performAction(ActionIds.FILE_DELETE)
                }
            },
            onContextMenu = ::showProjectContext,
        ).also(::addRenderableWidget)
        projectTree = tree
        tree.x = rect.x
        tree.y = treeY
        tree.setWidth(rect.width)
        tree.setHeight((rect.bottom - treeY).coerceAtLeast(1))
    }

    private fun syncZoneLists(rects: WorkbenchRects, state: WorkbenchUiState) {
        val live = HashSet<ToolWindowZone>()
        rects.zones.forEach { (zone, zoneRects) ->
            val layout = state.layout.zone(zone)
            val active = layout.open ?: return@forEach
            if (active == ToolWindowId.PROJECT) return@forEach
            live += zone
            val content = zoneRects.content
            val existing = toolLists[zone]
            if (existing != null && existing.first == active) {
                existing.second.x = content.x
                existing.second.y = content.y
                existing.second.setWidth(content.width)
                existing.second.setHeight(content.height.coerceAtLeast(1))
                return@forEach
            }
            existing?.second?.let(::removeWidget)
            val list = ToolWindowList(
                x = content.x,
                y = content.y,
                width = content.width,
                height = content.height.coerceAtLeast(1),
                rowsProvider = { WorkbenchContentBuilder.contentRows(active, viewModel.state) },
                emptyText = WorkbenchContentBuilder.emptyText(active),
                font = font,
                onActivate = { row ->
                    row.id?.let { viewModel.dispatch(WorkbenchIntent.OpenProblem(it)) }
                    row.actionId?.let { viewModel.performAction(it) }
                },
            )
            toolLists[zone] = active to list
            addRenderableWidget(list)
        }
        toolLists.keys.filter { it !in live }.toList().forEach { zone ->
            toolLists.remove(zone)?.second?.let(::removeWidget)
        }
    }

    private fun openBreadcrumb(segment: BreadcrumbSegment) {
        val path = segment.path ?: run {
            viewModel.dispatch(WorkbenchIntent.ScrollTree(0))
            return
        }

        val row = viewModel.state.project.rows.firstOrNull { it.path == path }
        when {
            segment.isFile -> viewModel.dispatch(WorkbenchIntent.OpenFile(path))
            row?.isDirectory == true -> {
                viewModel.dispatch(WorkbenchIntent.SelectPath(path))
                if (row.expanded.not()) {
                    viewModel.dispatch(WorkbenchIntent.ToggleDirectory(path))
                }
            }

            else -> viewModel.dispatch(WorkbenchIntent.SelectPath(path))
        }
    }

    internal fun openPopup(x: Int, y: Int, items: List<PopupMenuItem>) {
        closePopup()
        openPopupAt(x, y, items)
    }

    private fun openPopupAt(x: Int, y: Int, items: List<PopupMenuItem>) {
        val left = x.coerceIn(0, (width - 160).coerceAtLeast(0))
        val top = y.coerceIn(0, (height - 40).coerceAtLeast(0))
        lateinit var popup: PopupMenu
        popup = PopupMenu(
            x = left,
            y = top,
            items = items,
            font = font,
            maxHeight = (height - top - 8).coerceAtLeast(60),
            uiScale = { appliedUiScale },
            onAction = {
                closePopup()
                viewModel.performAction(it)
            },
            onDismiss = { closePopup(popup) },
            onSubmenu = { submenu, submenuX, submenuY ->
                openSubmenu(submenu, submenuX, submenuY)
            },
        )
        popups += popup
        addRenderableWidget(popup)
        if (popup.x + popup.width > width) {
            popup.x = (width - popup.width).coerceAtLeast(0)
        }
        if (popup.y + popup.height > height) {
            popup.y = (height - popup.height).coerceAtLeast(0)
        }
    }

    private fun openSubmenu(items: List<PopupMenuItem>, x: Int, y: Int) {
        while (popups.size > 1) closePopup(popups.last())
        val maxX = (width - 160).coerceAtLeast(0)
        val targetX = if (x > maxX) (x - 170).coerceAtLeast(0) else x
        openPopupAt(targetX, y, items)
    }

    private fun closePopup(popup: PopupMenu) {
        popups.remove(popup)
        removeWidget(popup)
        if (popups.isEmpty()) {
            setInitialFocus(editorHost.editor(viewModel.state.activeGroup) ?: projectTree ?: chrome)
        }
    }

    internal fun closePopup() {
        popups.toList().forEach(::closePopup)
    }

    private fun processEffects() {
        viewModel.pollEffects().forEach(::handleEffect)
    }

    private fun handleEffect(effect: WorkbenchEffect) =
        when (effect) {
            is WorkbenchEffect.ShowMessage ->
                statusMessage = effect.message

            is WorkbenchEffect.FocusDocument -> {
                val group = viewModel.state.activeGroup
                val editor = editorHost.editor(group)
                if (editor != null && editorHost.editorDocument(group) == effect.documentId) {
                    setInitialFocus(editor)
                    pendingFocus = null
                } else {
                    pendingFocus = effect.documentId
                }
            }

            is WorkbenchEffect.RequestConfirmation ->
                showConfirmation(effect.request)

            is WorkbenchEffect.OpenSearch ->
                openScreen { SearchEverywhereScreen(viewModel, effect.mode, this) }

            WorkbenchEffect.OpenSettings ->
                openScreen { SettingsScreen(viewModel, this) }

            WorkbenchEffect.OpenThemePreview ->
                openScreen { ThemePreviewScreen() }

            WorkbenchEffect.OpenActionInspector ->
                openScreen { ActionInspectorScreen(viewModel, this) }

            WorkbenchEffect.OpenNewDataPack ->
                openScreen { NewDataPackScreen(viewModel, this) }

            is WorkbenchEffect.OpenNewFile ->
                openScreen {
                    PathInputScreen(
                        mode = PathInputScreen.Mode.NEW,
                        packId = effect.packId,
                        initial = effect.initialPath,
                        back = this,
                        onSubmit = { raw, callback ->
                            viewModel.createFile(effect.packId, raw, callback)
                        },
                    )
                }

            is WorkbenchEffect.OpenPathInput ->
                openScreen {
                    PathInputScreen(
                        mode = if (effect.mode == PathInputMode.MOVE) {
                            PathInputScreen.Mode.MOVE
                        } else {
                            PathInputScreen.Mode.RENAME
                        },
                        packId = effect.path.packId,
                        initial = effect.path.relativeString(),
                        source = effect.path,
                        back = this,
                        onSubmit = { raw, callback ->
                            viewModel.renameFile(
                                effect.path,
                                raw,
                                callback
                            )
                        },
                    )
                }

            is WorkbenchEffect.CopyToClipboard ->
                statusMessage = UiMessage(effect.message)
        }

    private fun openScreen(create: () -> Screen) {
        minecraft.execute { minecraft.setScreen(create()) }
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

                        ConfirmationKind.DELETE_FILE -> {
                            request.path?.let {
                                viewModel.dispatch(WorkbenchIntent.ConfirmDeleteFile(it))
                            }
                            returnToWorkbench()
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

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(
            0, 0,
            physicalWidth.coerceAtLeast(width),
            physicalHeight.coerceAtLeast(height),
            ColorTokens.BACKGROUND
        )
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val scale = appliedUiScale
        val logicalMouseX = (mouseX / scale).roundToInt()
        val logicalMouseY = (mouseY / scale).roundToInt()
        val pose = extractor.pose()
        pose.pushMatrix()
        pose.scale(scale, scale)
        try {
            super.extractRenderState(extractor, logicalMouseX, logicalMouseY, partialTick)
            val state = viewModel.state
            if (state.editorSplitEnabled) {
                val rect = chrome.rects().editor
                val primary = (rect.width * state.editorSplitFraction).toInt()
                if (logicalMouseX in rect.x + primary - 3..rect.x + primary + SizeTokens.SPLITTER + 3 &&
                    logicalMouseY in rect.y..<rect.bottom
                ) {
                    extractor.requestCursor(com.mojang.blaze3d.platform.cursor.CursorTypes.RESIZE_EW)
                }
                extractor.fill(
                    rect.x + primary,
                    rect.y,
                    rect.x + primary + SizeTokens.SPLITTER,
                    rect.bottom,
                    ColorTokens.BORDER,
                )
            }
            if (state.tabs.isEmpty()) {
                val rect = chrome.rects().editor
                val hint = when (val workspace = state.workspace) {
                    WorkspaceUiState.Loading -> Component.translatable("screen.databench.workspace.loading")
                    is WorkspaceUiState.Failed -> WorkspaceMessages.error(workspace.error)
                            .toComponent()

                    else -> Component.translatable("screen.databench.no_file.hint")
                }
                extractor.centeredText(
                    font,
                    hint,
                    rect.x + rect.width / 2, rect.y + 56,
                    if (state.workspace is WorkspaceUiState.Failed) ColorTokens.ERROR else ColorTokens.TEXT_DISABLED,
                )
            }
            state.dataPack?.metadataError?.let { error ->
                if (!state.busy) {
                    extractor.text(
                        font,
                        error,
                        chrome.rects().editor.x + SpacingTokens.L, chrome.rects().editor.y + 6,
                        ColorTokens.ERROR,
                    )
                }
            }
            statusMessage?.let { message ->
                val rect = chrome.rects().status
                extractor.text(
                    font,
                    message.toComponent(),
                    chrome.rects().editor.x + SpacingTokens.L, rect.y - font.lineHeight - 2,
                    when (message.severity) {
                        MessageSeverity.INFO -> ColorTokens.TEXT_SECONDARY
                        MessageSeverity.WARNING -> ColorTokens.WARNING
                        MessageSeverity.ERROR -> ColorTokens.ERROR
                    },
                )
            }
        } finally {
            pose.popMatrix()
        }
    }

    override fun mouseClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        val scaled = logicalEvent(event)
        if (popups.isNotEmpty()) {
            val hitPopup = popups.lastOrNull { it.isMouseOver(scaled.x(), scaled.y()) }
            if (hitPopup != null) {
                return hitPopup.mouseClicked(scaled, doubleClick)
            }
            closePopup()
            return true
        }

        if (scaled.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            editorHost.beginSplitDrag(scaled.x().toInt(), scaled.y().toInt(), chrome.rects().editor)
        ) {
            return true
        }

        if (super.mouseClicked(scaled, doubleClick)) return true
        return chrome.mouseClicked(scaled, doubleClick)
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        val x = mouseX / appliedUiScale
        val y = mouseY / appliedUiScale
        val hit = popups.lastOrNull { it.isMouseOver(x, y) }
        if (hit != null) {
            hit.mouseMoved(x, y)
        } else {
            super.mouseMoved(x, y)
        }
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        val scaled = logicalEvent(event)
        if (chrome.mouseDragged(scaled, dragX / appliedUiScale, dragY / appliedUiScale)) return true
        if (editorHost.dragSplit(scaled.x().toInt(), chrome.rects().editor)) {
            return true
        }
        return super.mouseDragged(
            scaled,
            dragX / appliedUiScale,
            dragY / appliedUiScale,
        )
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean =
        super.mouseScrolled(
            mouseX / appliedUiScale,
            mouseY / appliedUiScale,
            scrollX,
            scrollY,
        )

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val scaled = logicalEvent(event)
        if (chrome.mouseReleased(scaled)) return true
        if (editorHost.endSplitDrag()) return true
        return super.mouseReleased(scaled)
    }

    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean =
        super.isMouseOver(mouseX / appliedUiScale, mouseY / appliedUiScale)

    private fun logicalEvent(event: MouseButtonEvent): MouseButtonEvent =
        MouseButtonEvent(
            event.x() / appliedUiScale,
            event.y() / appliedUiScale,
            event.buttonInfo(),
        )

    override fun keyPressed(event: KeyEvent): Boolean {
        popups.lastOrNull()?.let { popup ->
            return if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                closePopup(popup)
                true
            } else {
                popup.keyPressed(event)
            }
        }

        if (event.key() == GLFW.GLFW_KEY_ESCAPE && editorHost.handleEscape()) {
            return true
        }

        val imeActive = editorHost.isImeComposing()
        if (MinecraftShortcutAdapter.isShift(event.key()) && !imeActive) {
            val now = System.currentTimeMillis()
            if (now - lastShiftPress in 50..350) {
                lastShiftPress = 0L
                viewModel.performAction(ActionIds.NAVIGATION_SEARCH_EVERYWHERE)
                return true
            }
            lastShiftPress = now
            return false
        }

        val gesture = MinecraftShortcutAdapter.toGesture(event.key(), event.modifiers())
        if (gesture != null) {
            val action = viewModel.actionForGesture(gesture)
            val actionState = action?.let { viewModel.state.actionStates[it] }
            if (
                action != null &&
                (actionState?.enabled != true || actionState.action.scope != ActionScope.EDITOR)
            ) {
                viewModel.performAction(action)
                return true
            }
        }

        if (event.key() == GLFW.GLFW_KEY_F5) {
            viewModel.dispatch(WorkbenchIntent.RefreshWorkspace)
            return true
        }

        val handled = super.keyPressed(event)
        if (!handled && editorHost.anyEditorFocused()) {
            if (event.key() != GLFW.GLFW_KEY_ESCAPE && event.key() != GLFW.GLFW_KEY_F11) {
                return true
            }
        }

        return handled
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

    private companion object {

        private fun updateFocusDocument() {
            // Focus is routed explicitly by widgets; this hook keeps the selected editor group
            // aligned with the screen's initial focus after layout rebuilds.
        }

    }

}
