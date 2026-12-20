package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.ConfirmLinkScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.compat.currentScreen
import top.likoslupus.databench.client.compat.showScreen
import top.likoslupus.databench.client.editor.EditorFindBar
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.client.widget.*
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionScope
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeyToken
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.*

class DataBenchScreen(
    internal val viewModel: WorkbenchViewModel,
) : ScaledScreen(
    Component.translatable("screen.databench.editor"),
    zoom = { viewModel.state.uiScale }) {

    private val lookup = CompletionPopup(viewModel.intelligence)
    private var pointerX = -1
    private var pointerY = -1
    private lateinit var chrome: WorkbenchChrome
    private var projectTree: ProjectTree? = null
    private var projectFilter: IdeField? = null
    private lateinit var editorHost: WorkbenchEditorHost
    private var consoleTool: ConsoleToolWindow? = null
    private val toolLists = HashMap<ToolWindowZone, Pair<ToolWindowId, ToolWindowList>>()
    private val popups = ArrayList<PopupMenu>()
    private var popupOwner: GuiEventListener? = null
    private val zoomWheel = WheelSteps()
    private var lastToast: Long? = null
    private var toastBounds: IntArray? = null
    private var messageUntil = 0L

    private var statusMessage: UiMessage? = null
        set(value) {
            field = value
            messageUntil =
                System.currentTimeMillis() + if (value?.severity == MessageSeverity.ERROR)
                    8000
                else 3500
        }

    private var lastShiftPress: Long = 0L
    private var lastCaretDocument: DocumentId? = null
    private var lastCaretOffset: Int = -1
    private var pendingFocus: DocumentId? = null

    override fun layoutPage() {
        chrome = WorkbenchChrome(
            x = 0,
            y = 0,
            width = width,
            height = height,
            state = { viewModel.state },
            breadcrumbs = {
                WorkbenchContentBuilder.breadcrumbs(viewModel.state, viewModel.editorBreadcrumbs())
            },
            font = font,
            uiScale = { appliedUiScale },
            onAction = { viewModel.performAction(it) },
            onConsole = { control ->
                consoleTool?.let {
                    setInitialFocus(it)
                    it.perform(control)
                }
            },
            consoleActive = { consoleTool?.active(it) == true },
            onProblems = { command ->
                viewModel.intelligence.inspections.command(command)
                toolLists.values.firstOrNull { it.first == ToolWindowId.PROBLEMS }?.second?.let {
                    setInitialFocus(it)
                }
            },
            onToolWindow = { id ->
                viewModel.dispatch(
                    if (viewModel.state.layout.isVisible(id)) WorkbenchIntent.HideToolWindow(id)
                    else WorkbenchIntent.ShowToolWindow(id)
                )
                syncLayout()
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
            uiScale = { appliedUiScale },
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
        if (statusMessage != null && System.currentTimeMillis() >= messageUntil)
            statusMessage = null
        val notification = viewModel.state.notification
        if (notification != null && notification.id != lastToast) {
            lastToast = notification.id
            statusMessage = notification.message
        }
        viewModel.syncEditorState()
        val editor = editorHost.activeEditor()
        val editorFocused = editor?.isFocused == true &&
                !editorHost.isImeComposing() &&
                popups.isEmpty()
        val now = System.currentTimeMillis()
        viewModel.intelligence.tick(editorFocused, now)
        viewModel.updateStructure()
        lookup.hover(editor.takeIf { editorFocused }, pointerX, pointerY, now)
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
                editor.revealCaret()
                pendingFocus = null
            }
        }
    }

    override fun repositionPage() {
        closePopup()
        editorHost.endSplitDrag()
        syncLayout()
        if (focused !in children() && minecraft.currentScreen === this) {
            setInitialFocus(editorHost.activeEditor() ?: projectTree ?: chrome)
        }
        if (minecraft.currentScreen === this) processEffects()
    }

    private fun syncLayout() {
        chrome.setWidth(width)
        chrome.setHeight(height)
        val state = viewModel.state
        val rects = chrome.rects()

        editorHost.sync(rects.editor, state)

        syncProject(rects, state)
        syncZoneLists(rects, state)
        syncConsole(rects, state)
    }

    private fun syncConsole(rects: WorkbenchRects, state: WorkbenchUiState) {
        val id = ToolWindowId.CONSOLE
        val rect = state.layout.zoneOf(id)
                ?.takeIf { state.layout.isVisible(id) }
                ?.let(rects::zone)?.content
        val current = consoleTool
        if (rect == null || rect.isEmpty) {
            if (current == null) return
            val restore = focused === current
            removeWidget(current)
            consoleTool = null
            if (restore) setInitialFocus(editorHost.activeEditor() ?: projectTree ?: chrome)
            return
        }
        if (current != null) {
            current.place(rect)
            return
        }
        val widget =
            ConsoleToolWindow(this, font, viewModel, { appliedUiScale }, ::openPopup) { link ->
                minecraft.execute {
                    if (minecraft.currentScreen === this)
                        handleEffect(WorkbenchEffect.OpenCommandWiki(link))
                }
            }
        consoleTool = addRenderableWidget(widget)
        widget.place(rect)
        viewModel.intelligence.dismiss()
        if (popups.isEmpty()) setInitialFocus(widget)
    }

    private fun syncProject(rects: WorkbenchRects, state: WorkbenchUiState) {
        val projectZone = state.layout.zoneOf(ToolWindowId.PROJECT)?.let(rects::zone)
        val projectOpen = state.layout.isVisible(ToolWindowId.PROJECT)
        if (projectZone == null || !projectOpen) {
            projectTree?.let(::removeWidget)
            projectFilter?.let(::removeWidget)
            projectTree = null
            projectFilter = null
            return
        }
        val rect = projectZone.content
        val filterY = rect.y + SpacingTokens.XS
        val filterWidth = (rect.width - SpacingTokens.XXL).coerceAtLeast(1)
        val hint = Component.translatable("screen.databench.project.filter")
        val filter = projectFilter ?: IdeField(
            font,
            rect.x + SpacingTokens.L,
            filterY,
            filterWidth,
            hint,
            ActionIcon.SEARCH,
        ).also { box ->
            box.setMaxLength(120)
            box.placeholder = hint
            box.setResponder { viewModel.dispatch(WorkbenchIntent.SetProjectFilter(it)) }
            addRenderableWidget(box)
            projectFilter = box
        }
        if (filter.value != state.project.filter) filter.value = state.project.filter
        filter.place(rect.x + SpacingTokens.L, filterY, filterWidth)
        filter.visible = rect.height >= IdeField.HEIGHT + SizeTokens.TREE_ROW && rect.width >= 72
        val treeY = if (filter.visible) filterY + IdeField.HEIGHT + SpacingTokens.M else rect.y
        val tree = projectTree ?: ProjectTree(
            x = rect.x,
            y = treeY,
            width = rect.width,
            height = (rect.bottom - treeY).coerceAtLeast(1),
            state = { viewModel.state.project },
            workspaceName = { viewModel.state.workspaceName },
            uiScale = { appliedUiScale },
            font = font,
            onSelect = { path -> path?.let { viewModel.dispatch(WorkbenchIntent.SelectPath(it)) } },
            onToggle = { path -> viewModel.dispatch(WorkbenchIntent.ToggleDirectory(path)) },
            onOpen = { path -> viewModel.dispatch(WorkbenchIntent.OpenFile(path)) },
            onScroll = { row -> viewModel.dispatch(WorkbenchIntent.ScrollTree(row)) },
            onFocusRequested = {
                viewModel.focusProject()
                setInitialFocus(projectTree ?: chrome)
            },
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
            if (active == ToolWindowId.PROJECT || active == ToolWindowId.CONSOLE) return@forEach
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
                uiScale = { appliedUiScale },
                font = font,
                problemState =
                    if (active == ToolWindowId.PROBLEMS) ({ viewModel.state.problems }) else null,
                onProblems = viewModel.intelligence.inspections::command,
                onProblemGroup = viewModel.intelligence.inspections::toggle,
                onActivate = { row ->
                    row.id?.let { viewModel.dispatch(WorkbenchIntent.OpenProblem(it)) }
                    if (row.result != null) viewModel.executeSearchResult(row.result)
                    else row.actionId?.let { viewModel.performAction(it) }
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
        segment.target?.let {
            viewModel.openEditorBreadcrumb(it)
            return
        }
        viewModel.performAction(ActionIds.WORKSPACE_OPEN)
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

    private fun showLocations(effect: WorkbenchEffect.ShowLocations) {
        val (x, y) = editorHost.activeEditor()?.navigationPoint(effect.anchor)
            ?: (width / 2 to height / 2)
        val items = buildList {
            effect.results.forEach { result ->
                add(
                    PopupMenuItem(
                        UiText.literal(result.title),
                        shortcut = result.subtitle,
                        icon = result.icon,
                        reason = result.path?.let { UiText.literal(it.toString()) },
                        onSelected = { viewModel.executeSearchResult(result) },
                    )
                )
            }
            effect.findAll?.let { find ->
                add(
                    item(ActionIds.NAVIGATION_FIND_USAGES, viewModel.state, separatorBefore = true)
                            .copy(actionId = null, onSelected = find)
                )
            }
        }
        openPopup(x, y + 2, items, effect.title.toComponent().string, effect.findAll)
    }

    internal fun openPopup(
        x: Int,
        y: Int,
        items: List<PopupMenuItem>,
        title: String? = null,
        findAll: (() -> Unit)? = null,
    ) {
        closePopup()
        popupOwner = focused
        viewModel.intelligence.dismiss()
        openPopupAt(x, y, items, title, findAll)
    }

    private fun openPopupAt(
        x: Int,
        y: Int,
        items: List<PopupMenuItem>,
        title: String? = null,
        findAll: (() -> Unit)? = null,
    ) {
        val left = x.coerceIn(0, (width - 160).coerceAtLeast(0))
        val top = y.coerceIn(0, (height - 40).coerceAtLeast(0))
        lateinit var popup: PopupMenu
        popup = PopupMenu(
            x = left,
            y = top,
            items = items,
            font = font,
            title = title,
            onFindAll = findAll,
            maxHeight = minOf(
                (height - 8).coerceAtLeast(24),
                if (title == null) height else 10 * SizeTokens.TREE_ROW
            ),
            maxWidth = width,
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
        setInitialFocus(popup)
        if (popup.x + popup.width > width) {
            popup.x = (width - popup.width).coerceAtLeast(0)
        }
        if (popup.y + popup.height > height) {
            val above = y - popup.height - SizeTokens.TREE_ROW
            popup.y =
                if (title != null && above >= 0) above else (height - popup.height).coerceAtLeast(0)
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
            val owner = popupOwner?.takeIf { it in children() }
            popupOwner = null
            setInitialFocus(owner ?: editorHost.activeEditor() ?: projectTree ?: chrome)
        } else {
            setInitialFocus(popups.last())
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
                    editor.revealCaret()
                    pendingFocus = null
                } else if (viewModel.state.activeDocumentId == effect.documentId) {
                    pendingFocus = effect.documentId
                }
                Unit
            }

            is WorkbenchEffect.RequestConfirmation ->
                showConfirmation(effect.request)

            is WorkbenchEffect.OpenSearch ->
                openScreen { SearchEverywhereScreen(viewModel, effect.mode, this) }

            is WorkbenchEffect.OpenCommandWiki ->
                ConfirmLinkScreen.confirmLinkNow(
                    this,
                    effect.link.uri(minecraft.languageManager.selected),
                    false,
                )

            WorkbenchEffect.OpenNotifications -> {
                statusMessage = null
                openScreen { NotificationScreen(this, viewModel) }
            }

            WorkbenchEffect.OpenKeymap ->
                openScreen { SettingsScreen(viewModel, this, keymap = true) }

            WorkbenchEffect.ShowRefactorings -> showRefactorings()
            is WorkbenchEffect.Review -> openScreen { ReviewScreen(this, effect) }
            is WorkbenchEffect.Input -> openScreen { RefactoringInputScreen(this, effect) }
            is WorkbenchEffect.ShowLocations -> showLocations(effect)
            is WorkbenchEffect.Choose -> {
                val (x, y) = editorHost.activeEditor()?.caretPoint() ?: (width / 2 to height / 2)
                openPopup(
                    x,
                    y + 14,
                    effect.items.map { item ->
                        PopupMenuItem(
                            item.label,
                            icon = item.icon,
                            separatorBefore = item.separatorBefore,
                            onSelected = item.invoke,
                        )
                    },
                )
            }

            WorkbenchEffect.OpenSettings ->
                openScreen { SettingsScreen(viewModel, this) }

            WorkbenchEffect.OpenThemePreview ->
                openScreen { ThemePreviewScreen(this) }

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
        minecraft.execute { minecraft.showScreen(create()) }
    }

    private fun showConfirmation(request: ConfirmationRequest) {
        minecraft.showScreen(
            ConfirmActionScreen(
                back = this,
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
                            minecraft.execute { minecraft.showScreen(null) }
                        }

                        ConfirmationKind.DELETE_FILE -> {
                            request.path?.let {
                                viewModel.dispatch(WorkbenchIntent.ConfirmDeleteFile(it))
                            }
                            returnToWorkbench()
                        }
                    }
                },
                onSave = if (request.kind == ConfirmationKind.CLOSE_DOCUMENT ||
                    request.kind == ConfirmationKind.CLOSE_WORKBENCH
                ) {
                    {
                        returnToWorkbench()
                        viewModel.saveBeforeClose(request) {
                            if (request.kind == ConfirmationKind.CLOSE_WORKBENCH &&
                                minecraft.currentScreen === this
                            ) {
                                minecraft.showScreen(null)
                            }
                        }
                    }
                } else null,
                onCancel = { returnToWorkbench() },
            )
        )
    }

    private fun returnToWorkbench() {
        minecraft.execute { minecraft.showScreen(this) }
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        val state = viewModel.state
        if (editorHost.dividerX != null) {
            val rect = chrome.rects().editor
            val primary = requireNotNull(editorHost.dividerX) - rect.x
            if (mouseX in rect.x + primary - 3..rect.x + primary + SizeTokens.SPLITTER + 3 &&
                mouseY in rect.y..<rect.bottom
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
        if (popups.isEmpty() && minecraft.currentScreen === this) {
            lookup.render(extractor, font, editorHost.activeEditor(), width, height)
            if (viewModel.intelligence.items.isEmpty()) {
                for (group in EditorGroupId.entries) editorHost.editor(group)
                        ?.drawNavigationHint(extractor, width, height)
            }
            toastBounds = null
            statusMessage?.takeIf {
                (state.showNotifications || it.severity != MessageSeverity.INFO) &&
                        viewModel.intelligence.items.isEmpty()
            }?.let { message ->
                val status = chrome.rects().status
                val w = minOf(320, status.width - 52)
                val x = status.right - w - 42
                val label = font.split(message.toComponent(), w - 54).take(4)
                val h = maxOf(32, label.size * (font.lineHeight + 3) + 16)
                val y = status.y - h - 8
                toastBounds = intArrayOf(x, y, x + w, y + h)
                val icon = when (message.severity) {
                    MessageSeverity.INFO -> ActionIcon.INFO
                    MessageSeverity.WARNING -> ActionIcon.WARNING
                    MessageSeverity.ERROR -> ActionIcon.ERROR
                }
                val color = when (message.severity) {
                    MessageSeverity.INFO -> ColorTokens.INFO
                    MessageSeverity.WARNING -> ColorTokens.WARNING
                    MessageSeverity.ERROR -> ColorTokens.ERROR
                }
                extractor.fill(x + 3, y + 3, x + w + 3, y + h + 3, 0x66000000)
                extractor.fill(x, y, x + w, y + h, ColorTokens.PANEL)
                extractor.outline(x, y, w, h, ColorTokens.BORDER_STRONG)
                extractor.fill(x, y, x + 2, y + h, color)
                IconRenderer.draw(extractor, icon, x + 8, y + 8)
                IconRenderer.draw(extractor, ActionIcon.CLOSE, x + w - 20, y + 8)
                label.forEachIndexed { index, line ->
                    extractor.text(
                        font,
                        line,
                        x + 30,
                        y + 10 + index * (font.lineHeight + 3),
                        ColorTokens.TEXT_PRIMARY,
                        false,
                    )
                }
            }
            consoleTool?.renderSuggestions(extractor, mouseX, mouseY)
        }
    }

    override fun pageClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        if (popups.isNotEmpty()) {
            val hitPopup = popups.lastOrNull { it.isMouseOver(event.x(), event.y()) }
            if (hitPopup != null) {
                return hitPopup.mouseClicked(event, doubleClick)
            }
            closePopup()
            return true
        }

        if (consoleTool?.clickSuggestion(event) == true) return true
        toastBounds?.let { (left, top, right, bottom) ->
            if (statusMessage != null &&
                event.x() >= left &&
                event.x() < right &&
                event.y() >= top &&
                event.y() < bottom
            ) {
                statusMessage = null
                if (event.x() < right - 24 && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    viewModel.performAction(ActionIds.NOTIFICATIONS)
                }
                return true
            }
        }
        if (lookup.click(event.x().toInt(), event.y().toInt())) return true
        children().filterIsInstance<EditorFindBar>().firstOrNull {
            it.isMouseOver(event.x(), event.y())
        }?.let { bar ->
            setInitialFocus(bar)
            return bar.mouseClicked(event, doubleClick)
        }
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            editorHost.beginSplitDrag(event.x().toInt(), event.y().toInt(), chrome.rects().editor)
        ) {
            return true
        }

        if (chrome.beginResize(event, doubleClick)) return true
        if (super.pageClicked(event, doubleClick)) {
            popups.lastOrNull()?.let { setInitialFocus(it) }
            return true
        }
        return chrome.mouseClicked(event, doubleClick)
    }

    override fun pageMoved(mouseX: Double, mouseY: Double) {
        pointerX = mouseX.toInt()
        pointerY = mouseY.toInt()
        val hit = popups.lastOrNull { it.isMouseOver(mouseX, mouseY) }
        if (hit != null) {
            hit.mouseMoved(mouseX, mouseY)
        } else {
            super.pageMoved(mouseX, mouseY)
        }
    }

    override fun pageDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        if (popups.any { it.mouseDragged(event, dragX, dragY) }) return true
        if (chrome.mouseDragged(event, dragX, dragY)) return true
        if (editorHost.dragSplit(event.x().toInt(), chrome.rects().editor)) {
            return true
        }
        return super.pageDragged(
            event,
            dragX,
            dragY,
        )
    }

    override fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (popups.isNotEmpty()) {
            popups.lastOrNull { it.isMouseOver(mouseX, mouseY) }
                    ?.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
            return true
        }
        if (minecraft.hasControlDown() && !editorHost.isImeComposing()) {
            val steps = zoomWheel.take(scrollY).coerceIn(-15, 15)
            if (steps != 0) {
                val zoom = (kotlin.math.round(appliedZoom * 10) + steps) / 10
                viewModel.dispatch(WorkbenchIntent.SetUiScale(zoom))
            }
            return true
        }
        if (consoleTool?.scrollSuggestions(mouseX, mouseY, scrollY) == true) return true
        if (lookup.scroll(mouseX.toInt(), mouseY.toInt(), scrollY)) return true
        return super.pageScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun pageReleased(event: MouseButtonEvent): Boolean {
        if (popups.any { it.mouseReleased(event) }) return true
        if (chrome.mouseReleased(event)) return true
        if (editorHost.endSplitDrag()) return true
        return super.pageReleased(event)
    }

    override fun charTyped(event: CharacterEvent): Boolean =
        popups.isNotEmpty() || super.charTyped(event)

    private fun returnToEditor(): Boolean {
        val widget = editorHost.activeEditor() ?: return false
        viewModel.focusEditor(viewModel.state.activeGroup)
        setInitialFocus(widget)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        popups.lastOrNull()?.let { popup ->
            val stroke = MinecraftShortcutAdapter.strokeFor(event.key(), event.modifiers())
            val action = stroke?.let { viewModel.actionForGesture(KeyGesture.Chord(it)) }
            if (action == ActionIds.NAVIGATION_FIND_USAGES && popup.findAll()) return true
            return if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                closePopup(popup)
                true
            } else {
                popup.keyPressed(event)
                true
            }
        }

        val key = event.key()
        val escape = key == GLFW.GLFW_KEY_ESCAPE
        val gesture = MinecraftShortcutAdapter.toGesture(key, event.modifiers())
        val action = gesture?.let(viewModel::actionForGesture)
        if (action == ActionIds.CONSOLE && action in viewModel.state.actionStates) {
            val widget = consoleTool
            if (widget != null && focused !== widget) {
                viewModel.intelligence.dismiss()
                setInitialFocus(widget)
            } else {
                viewModel.performAction(action)
                syncLayout()
            }
            return true
        }
        val console = consoleTool
        val cycleTabs = key == GLFW.GLFW_KEY_TAB && event.modifiers() and GLFW.GLFW_MOD_CONTROL != 0
        if (console != null && focused === console && !cycleTabs) {
            if (console.keyPressed(event)) return true
            if (escape) {
                if (!returnToEditor()) {
                    viewModel.dispatch(WorkbenchIntent.HideToolWindow(ToolWindowId.CONSOLE))
                    syncLayout()
                }
                return true
            }
            if (action == null ||
                viewModel.state.actionStates[action]?.action?.scope == ActionScope.EDITOR
            )
                return true
        }
        if (editorHost.isImeComposing()) {
            if (escape) editorHost.cancelIme()
            return true
        }
        if (editorHost.activeEditor()?.isFocused == true && lookup.key(event)) return true
        if (escape) {
            if (focused === projectFilter && projectFilter?.value?.isNotEmpty() == true) {
                projectFilter?.value = ""
                return true
            }
            if (!editorHost.anyEditorFocused() && returnToEditor()) return true
            if (editorHost.handleEscape()) return true
        }

        if (key == GLFW.GLFW_KEY_F5 && (focused as? ToolWindowList)?.refreshProblems() == true)
            return true
        if (MinecraftShortcutAdapter.isShift(key)) {
            val now = System.currentTimeMillis()
            if (now - lastShiftPress in 50..350) {
                lastShiftPress = 0L
                viewModel.actionForGesture(KeyGesture.DoubleTap(KeyToken.SHIFT))?.let {
                    viewModel.performAction(it)
                    return true
                }
            }
            lastShiftPress = now
            return false
        }
        lastShiftPress = 0L
        if (cycleTabs) {
            viewModel.performAction(
                if (event.modifiers() and GLFW.GLFW_MOD_SHIFT == 0)
                    ActionIds.NEXT_TAB
                else ActionIds.PREVIOUS_TAB
            )
            return true
        }
        val field = focused is IdeField || focused is EditorFindBar
        if (field &&
            (action == null ||
                    viewModel.state.actionStates[action]?.action?.scope == ActionScope.EDITOR)
        ) {
            if (super.keyPressed(event)) return true
            return !escape
        }
        if (action != null) {
            val state = viewModel.state.actionStates[action]
            if (state?.action?.scope != ActionScope.EDITOR ||
                editorHost.activeEditor()?.isFocused == true
            ) {
                if (action == ActionIds.TOOLWINDOW_PROJECT) {
                    if (projectTree?.isFocused == true ||
                        focused === projectFilter && projectFilter != null
                    ) {
                        viewModel.dispatch(WorkbenchIntent.HideToolWindow(ToolWindowId.PROJECT))
                        returnToEditor()
                    } else {
                        viewModel.dispatch(WorkbenchIntent.ShowToolWindow(ToolWindowId.PROJECT))
                        syncLayout()
                        viewModel.focusProject()
                        projectTree?.let { setInitialFocus(it) }
                    }
                } else if (state?.action?.scope != ActionScope.EDITOR || state.enabled != true) {
                    viewModel.performAction(action)
                } else {
                    return editorHost.activeEditor()?.keyPressed(event) == true
                }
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

    override fun removed() {
        viewModel.intelligence.dismiss()
        super.removed()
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
