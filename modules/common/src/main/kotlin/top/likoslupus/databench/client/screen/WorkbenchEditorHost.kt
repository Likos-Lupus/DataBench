package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.AbstractWidget
import top.likoslupus.databench.client.editor.EditorFindBar
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.widget.CodeEditorWidget
import top.likoslupus.databench.client.widget.TabStrip
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionScope
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel
import top.likoslupus.databench.presentation.workbench.navigateEditor

internal class WorkbenchEditorHost(
    private val viewModel: WorkbenchViewModel,
    private val uiScale: () -> Float,
    private val font: Font,
    private val addWidget: (AbstractWidget) -> Unit,
    private val removeWidget: (AbstractWidget) -> Unit,
    private val requestFocus: (AbstractWidget) -> Unit,
    private val onTabContext: (DocumentId, Int, Int) -> Unit,
    private val onTabOverflow: (EditorGroupId, Int, Int) -> Unit,
    private val onEditorContext: (Int, Int) -> Unit,
) {

    private val tabStrips = HashMap<EditorGroupId, TabStrip>()
    private val editors = HashMap<EditorGroupId, Pair<DocumentId, CodeEditorWidget>>()
    private val findBars = HashMap<EditorGroupId, Pair<EditorViewModel, EditorFindBar>>()

    var dividerX: Int? = null
        private set

    private var draggingSplit = false
    private var splitStartX = 0
    private var splitStartFraction = 0.5

    fun reset() {
        tabStrips.clear()
        editors.clear()
        findBars.clear()
        draggingSplit = false
    }

    fun sync(editorRect: WorkbenchRect, state: WorkbenchUiState) {
        val split = state.editorSplitEnabled &&
                editorRect.width >= MIN_GROUP * 2 + SizeTokens.SPLITTER
        val groups = if (split) EditorGroupId.entries else listOf(state.activeGroup)
        val usable = editorRect.width - SizeTokens.SPLITTER
        val primaryWidth = if (split) {
            (usable * state.editorSplitFraction).toInt().coerceIn(MIN_GROUP, usable - MIN_GROUP)
        } else editorRect.width
        dividerX = if (split) editorRect.x + primaryWidth else null
        if (!split) draggingSplit = false

        tabStrips.keys.filter { it !in groups }.toList().forEach { group ->
            tabStrips.remove(group)?.let(removeWidget)
            editors.remove(group)?.second?.let(removeWidget)
            findBars.remove(group)?.second?.let(removeWidget)
        }
        groups.forEach { group ->
            val rect = when {
                !split -> editorRect
                group == EditorGroupId.PRIMARY -> editorRect.copy(width = primaryWidth)
                else ->
                    editorRect.copy(
                        x = editorRect.x + primaryWidth + SizeTokens.SPLITTER,
                        width = usable - primaryWidth,
                    )
            }
            if (state.tabs.isNotEmpty()) ensureTabStrip(group, rect)
            else tabStrips.remove(group)?.let(removeWidget)
            ensureEditor(group, rect, state)
            ensureFindBar(group, rect)
        }
    }

    fun editor(group: EditorGroupId): CodeEditorWidget? =
        editors[group]?.second

    fun activeEditor(): CodeEditorWidget? =
        editor(viewModel.state.activeGroup)

    fun isImeComposing(): Boolean =
        editors.values.any { it.second.isImeComposing }

    fun anyEditorFocused(): Boolean =
        editors.values.any { it.second.isFocused } ||
                findBars.values.any { it.second.isFocused }

    fun handleEscape(): Boolean {
        findBars.entries.firstOrNull {
            it.key == viewModel.state.activeGroup && it.value.first.search.visible
        }?.let { (group, pair) ->
            val (view, bar) = pair
            view.apply(EditorIntent.CloseFind)
            findBars.remove(group)
            removeWidget(bar)
            viewModel.syncEditorState()
            viewModel.refreshStatus()
            requestFocus(editor(group) ?: bar)
            return true
        }

        val activeGroup = viewModel.state.activeGroup
        val widget = editor(activeGroup)
        if (widget != null && widget.isImeComposing) {
            widget.cancelIme()
            return true
        }

        val active = viewModel.activeEditor
        if (active != null && viewModel.intelligence.cancelSnippet(active)) return true
        if (active != null && active.controller.selections.selections.size > 1) {
            active.execute(top.likoslupus.databench.core.editor.EditorCommand.ClearSecondaryCarets)
            viewModel.syncEditorState()
            viewModel.refreshStatus()
            return true
        }

        return false
    }

    fun cancelIme(): Boolean =
        activeEditor().let {
            when {
                it == null -> false
                !it.isImeComposing -> false
                else -> {
                    it.cancelIme()
                    true
                }
            }
        }

    fun editorDocument(group: EditorGroupId): DocumentId? =
        editors[group]?.first

    fun beginSplitDrag(
        mouseX: Int,
        mouseY: Int,
        editorRect: WorkbenchRect
    ): Boolean {
        val state = viewModel.state
        if (!state.editorSplitEnabled) return false
        val divider = dividerX ?: return false
        if (mouseX !in divider - 3..divider + 3) return false
        if (mouseY !in editorRect.y..<editorRect.bottom) return false
        draggingSplit = true
        splitStartX = mouseX
        splitStartFraction = (divider - editorRect.x).toDouble() /
                (editorRect.width - SizeTokens.SPLITTER).coerceAtLeast(1)
        return true
    }

    fun dragSplit(mouseX: Int, editorRect: WorkbenchRect): Boolean =
        when {
            !draggingSplit -> false
            else -> {
                viewModel.dispatch(
                    WorkbenchIntent.SetEditorSplitFraction(
                        splitStartFraction + (mouseX - splitStartX).toDouble() /
                                (editorRect.width - SizeTokens.SPLITTER).coerceAtLeast(1)
                    )
                )
                true
            }
        }

    fun endSplitDrag(): Boolean =
        when {
            !draggingSplit -> false
            else -> {
                draggingSplit = false
                true
            }
        }

    private fun ensureTabStrip(group: EditorGroupId, rect: WorkbenchRect) {
        val strip = tabStrips.getOrPut(group) {
            TabStrip(
                x = rect.x,
                y = rect.y,
                width = rect.width,
                height = SizeTokens.TAB,
                group = group,
                uiScale = uiScale,
                state = { viewModel.state },
                font = font,
                onSelect = {
                    viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                    viewModel.dispatch(WorkbenchIntent.ActivateDocument(it))
                },
                onClose = { documentId ->
                    viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                    viewModel.dispatch(WorkbenchIntent.CloseDocument(documentId))
                },
                onContextMenu = { id, x, y ->
                    viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                    onTabContext(id, x, y)
                },
                onOverflow = { x, y -> onTabOverflow(group, x, y) },
            ).also(addWidget)
        }
        strip.x = rect.x
        strip.y = rect.y
        strip.setWidth(rect.width)
        strip.setHeight(SizeTokens.TAB)
    }

    private fun ensureEditor(
        group: EditorGroupId,
        rect: WorkbenchRect,
        state: WorkbenchUiState,
    ) {
        val groupState = state.editorGroups.firstOrNull { it.id == group }
        val documentId = groupState?.activeDocumentId
        if (documentId == null) {
            editors.remove(group)?.second?.let(removeWidget)
            findBars.remove(group)?.second?.let(removeWidget)
            return
        }

        val existing = editors[group]
        if (existing != null && existing.first == documentId) {
            existing.second.x = rect.x
            existing.second.y = rect.y + SizeTokens.TAB
            existing.second.setWidth(rect.width)
            existing.second.setHeight((rect.height - SizeTokens.TAB).coerceAtLeast(1))
            return
        }

        existing?.second?.let(removeWidget)
        val editor = viewModel.editorFor(documentId, group)
            ?: return

        lateinit var widget: CodeEditorWidget
        widget = CodeEditorWidget(
            x = rect.x,
            y = rect.y + SizeTokens.TAB,
            width = rect.width,
            height = (rect.height - SizeTokens.TAB).coerceAtLeast(1),
            viewModel = editor,
            intelligence = viewModel.intelligence,
            font = font,
            onFocusRequested = {
                viewModel.focusEditor(group)
                requestFocus(widget)
            },
            onContextMenu = onEditorContext,
            onChanged = {
                viewModel.syncEditorState()
                viewModel.refreshStatus()
            },
            editorActionFor = { gesture -> editorAction(gesture) },
            onAction = { viewModel.performAction(it) },
            onNavigate = viewModel::navigateEditor,
        )
        editor.controller.readOnly =
            viewModel.refactoring.applying || editor.documentSession.readOnly
                    || state.tabs.firstOrNull { it.documentId == documentId }?.readOnly == true
        editors[group] = documentId to widget
        addWidget(widget)
    }

    private fun ensureFindBar(group: EditorGroupId, rect: WorkbenchRect) {
        val groupState = viewModel.state.editorGroups.firstOrNull { it.id == group }
        val documentId = groupState?.activeDocumentId
        val view = documentId?.let { viewModel.editorFor(it, group) }
        if (view == null || !view.search.visible) {
            findBars.remove(group)?.second?.let(removeWidget)
            return
        }

        val barWidth = minOf(460, (rect.width - 16).coerceAtLeast(1))
        val barX = rect.x + rect.width - barWidth - 8
        val barY = rect.y + SizeTokens.TAB + 6
        val existing = findBars[group]
        if (existing != null && existing.first === view) {
            existing.second.x = barX
            existing.second.y = barY
            existing.second.setWidth(barWidth)
            existing.second.syncSize()
            return
        }

        existing?.second?.let(removeWidget)
        findBars.remove(group)

        lateinit var bar: EditorFindBar
        bar = EditorFindBar(
            uiScale = uiScale,
            x = barX,
            y = barY,
            width = barWidth,
            viewModel = view,
            font = font,
            onClose = {
                view.apply(EditorIntent.CloseFind)
                findBars.remove(group)?.second?.let(removeWidget)
                viewModel.syncEditorState()
                viewModel.refreshStatus()
                requestFocus(editor(group) ?: bar)
            },
            onChanged = {
                viewModel.syncEditorState()
                viewModel.refreshStatus()
            },
        )
        findBars[group] = view to bar
        addWidget(bar)
        requestFocus(bar)
    }

    private fun editorAction(gesture: KeyGesture): top.likoslupus.databench.presentation.action.ActionId? {
        val action = viewModel.actionForGesture(gesture) ?: return null
        val state = viewModel.state.actionStates[action] ?: return null
        return when (state.action.scope) {
            ActionScope.EDITOR -> action
            else -> null
        }
    }

    private companion object {

        const val MIN_GROUP = 160

    }

}
