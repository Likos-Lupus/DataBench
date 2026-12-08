package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.AbstractWidget
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.widget.CodeEditorWidget
import top.likoslupus.databench.client.widget.TabStrip
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.editor.EditorGroupId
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

    private var draggingSplit = false
    private var splitStartX = 0
    private var splitStartFraction = 0.5

    fun reset() {
        tabStrips.clear()
        editors.clear()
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
        }
        groups.forEach { group ->
            val rect = groupRects.getValue(group)
            ensureTabStrip(group, rect)
            ensureEditor(group, rect, state)
        }
    }

    fun editor(group: EditorGroupId): CodeEditorWidget? =
        editors[group]?.second

    fun activeEditor(): CodeEditorWidget? =
        editor(viewModel.state.activeGroup)

    fun isImeComposing(): Boolean =
        editors.values.any { it.second.isImeComposing }

    fun anyEditorFocused(): Boolean =
        editors.values.any { it.second.isFocused }

    fun editorDocument(group: EditorGroupId): DocumentId? =
        editors[group]?.first

    fun beginSplitDrag(mouseX: Int, mouseY: Int, editorRect: WorkbenchRect): Boolean {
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

    fun dragSplit(mouseX: Int, editorRect: WorkbenchRect): Boolean {
        if (!draggingSplit) return false
        val fraction = splitStartFraction +
                (mouseX - splitStartX) / editorRect.width.toDouble()
        viewModel.dispatch(WorkbenchIntent.SetEditorSplitFraction(fraction))
        return true
    }

    fun endSplitDrag(): Boolean {
        if (!draggingSplit) return false
        draggingSplit = false
        return true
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
            return
        }
        val existing = editors[group]
        if (existing != null && existing.first == documentId) {
            existing.second.x = rect.x
            existing.second.y = rect.y + SizeTokens.TAB
            existing.second.setWidth(rect.width)
            existing.second.setHeight((rect.height - SizeTokens.TAB).coerceAtLeast(1))
            existing.second.readOnly = state.tabs.firstOrNull {
                it.documentId == documentId
            }?.readOnly ?: true
            return
        }
        existing?.second?.let(removeWidget)
        val session = viewModel.editorFor(documentId, group) ?: return
        lateinit var widget: CodeEditorWidget
        widget = CodeEditorWidget(
            x = rect.x,
            y = rect.y + SizeTokens.TAB,
            width = rect.width,
            height = (rect.height - SizeTokens.TAB).coerceAtLeast(1),
            session = session,
            font = font,
            onFocusRequested = {
                viewModel.focusEditor(group)
                requestFocus(widget)
            },
            onContextMenu = onEditorContext,
            readOnly = state.tabs.firstOrNull { it.documentId == documentId }?.readOnly ?: true,
        )
        editors[group] = documentId to widget
        addWidget(widget)
    }

}
