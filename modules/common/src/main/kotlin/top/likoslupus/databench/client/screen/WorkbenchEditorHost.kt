package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.AbstractWidget
import top.likoslupus.databench.client.editor.EditorFindBar
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.widget.CodeEditorWidget
import top.likoslupus.databench.client.widget.TabStrip
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionScope
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

internal class WorkbenchEditorHost(
    private val viewModel: WorkbenchViewModel,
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
        val groups = if (state.editorSplitEnabled) {
            listOf(EditorGroupId.PRIMARY, EditorGroupId.SECONDARY)
        } else {
            listOf(EditorGroupId.PRIMARY)
        }

        val primaryWidth = if (state.editorSplitEnabled) {
            val maximum = (editorRect.width - 80).coerceAtLeast(1)
            val minimum = minOf(120, maximum)
            (editorRect.width * state.editorSplitFraction).toInt().coerceIn(minimum, maximum)
        } else {
            editorRect.width
        }

        val groupRects = mapOf(
            EditorGroupId.PRIMARY to editorRect.copy(width = primaryWidth),
            EditorGroupId.SECONDARY to editorRect.copy(
                x = editorRect.x + primaryWidth + SizeTokens.SPLITTER,
                width = (editorRect.width - primaryWidth - SizeTokens.SPLITTER)
                        .coerceAtLeast(1),
            ),
        )

        tabStrips.keys.filter { it !in groups }.toList().forEach { group ->
            tabStrips.remove(group)?.let(removeWidget)
            editors.remove(group)?.second?.let(removeWidget)
            findBars.remove(group)?.second?.let(removeWidget)
        }
        groups.forEach { group ->
            val rect = groupRects.getValue(group)
            ensureTabStrip(group, rect)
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
        findBars.entries.firstOrNull { it.value.first.search.visible }?.let { (group, pair) ->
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
        val divider = editorRect.x + (editorRect.width * state.editorSplitFraction).toInt()
        if (mouseX !in divider - 3..divider + 3) return false
        if (mouseY !in editorRect.y..<editorRect.bottom) return false
        draggingSplit = true
        splitStartX = mouseX
        splitStartFraction = state.editorSplitFraction
        return true
    }

    fun dragSplit(mouseX: Int, editorRect: WorkbenchRect): Boolean =
        when {
            !draggingSplit -> false
            else -> {
                viewModel.dispatch(
                    WorkbenchIntent.SetEditorSplitFraction(
                        splitStartFraction + (mouseX - splitStartX) / editorRect.width.toDouble()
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
                state = { viewModel.state },
                font = font,
                onSelect = {
                    viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                    viewModel.dispatch(WorkbenchIntent.ActivateDocument(it))
                },
                onClose = { documentId ->
                    viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                    viewModel.dispatch(WorkbenchIntent.ActivateDocument(documentId))
                    viewModel.performAction(ActionIds.TAB_CLOSE)
                },
                onContextMenu = { id, x, y -> onTabContext(id, x, y) },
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
        )
        editor.controller.readOnly = editor.documentSession.readOnly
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

        val barWidth = minOf(390, (rect.width - 16).coerceAtLeast(180))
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

}
