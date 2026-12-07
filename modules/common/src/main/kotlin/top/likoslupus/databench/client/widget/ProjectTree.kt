package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.theme.UiMetrics
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.ProjectTreeUiState

class ProjectTree(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val state: () -> ProjectTreeUiState,
    private val font: Font,
    private val onSelect: (WorkspacePath?) -> Unit,
    private val onToggle: (WorkspacePath) -> Unit,
    private val onOpen: (WorkspacePath) -> Unit,
    private val onScroll: (Int) -> Unit,
    private val onFocusRequested: () -> Unit,
    private val onDeleteRequested: () -> Unit,
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.project"),
) {

    private val rowHeight = maxOf(UiMetrics.TREE_ROW_HEIGHT, font.lineHeight + 6)

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(
            x, y,
            x + width, y + height,
            DataBenchTheme.PANEL
        )
        val currentState = state()
        val rows = currentState.rows
        val visible = visibleCount()
        val scroll = currentState.scrollRow.coerceIn(0, (rows.size - visible).coerceAtLeast(0))
        val selected = currentState.selectedPath

        extractor.enableScissor(
            x, y,
            x + width, y + height
        )
        val end = minOf(rows.size, scroll + visible)
        for (index in scroll until end) {
            val row = rows[index]
            val top = y + (index - scroll) * rowHeight
            val isSelected = row.path != null && row.path == selected
            if (isSelected) {
                extractor.fill(
                    x,
                    top,
                    x + width,
                    top + rowHeight,
                    DataBenchTheme.SELECTION
                )
                extractor.fill(
                    x, top,
                    x + 2, top + rowHeight,
                    DataBenchTheme.ACCENT
                )
            } else if (isMouseOver(mouseX.toDouble(), mouseY.toDouble()) &&
                rowAt(mouseX.toDouble(), mouseY.toDouble(), rows) == index
            ) {
                extractor.fill(
                    x, top,
                    x + width, top + rowHeight,
                    DataBenchTheme.HOVER
                )
            }

            val textColor = when {
                row.path == null -> DataBenchTheme.TEXT
                row.readOnly -> DataBenchTheme.TEXT_MUTED
                else -> DataBenchTheme.TEXT
            }
            val indent = x + 8 + row.depth * UiMetrics.TREE_INDENT
            if (row.isDirectory) {
                val arrow = if (row.expanded) "v" else ">"
                extractor.text(
                    font,
                    arrow,
                    indent, top + 3,
                    DataBenchTheme.TEXT_MUTED
                )
            }
            val labelX = indent + 12
            val suffix = buildString {
                when {
                    row.isZip -> append("  ZIP / RO")
                    row.readOnly -> append("  RO")
                }
                row.problem?.let { append("  $it") }
            }
            val available = (x + width - labelX - 4).coerceAtLeast(1)
            val label = font.plainSubstrByWidth(
                row.label,
                available - font.width(suffix)
            )
            extractor.text(
                font,
                label,
                labelX, top + 3,
                textColor
            )
            if (
                suffix.isNotEmpty()
                && labelX + font.width(label) + font.width(suffix) <= x + width
            ) {
                extractor.text(
                    font,
                    suffix,
                    labelX + font.width(label),
                    top + 3,
                    DataBenchTheme.TEXT_DISABLED,
                )
            }
        }
        extractor.disableScissor()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        isFocused = true
        onFocusRequested()
        val rows = rows()
        val index = rowAt(event.x(), event.y(), rows) ?: return true
        val row = rows[index]
        val path = row.path ?: return true

        onSelect(path)
        if (row.isDirectory) {
            if (doubleClick || isOnChevron(event.x(), row.depth)) {
                onToggle(path)
            }
        } else if (doubleClick) {
            onOpen(path)
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val rows = rows()
        val current = rows.indexOfFirst { it.path != null && it.path == state().selectedPath }
        when (event.key()) {
            GLFW.GLFW_KEY_DOWN -> {
                val next = if (current < 0) 1 else current + 1
                selectRow(rows, next.coerceAtMost(rows.lastIndex))
                return true
            }

            GLFW.GLFW_KEY_UP -> {
                val previous = if (current < 0) rows.lastIndex else (current - 1).coerceAtLeast(0)
                selectRow(rows, previous)
                return true
            }

            GLFW.GLFW_KEY_RIGHT -> {
                val row = rows.getOrNull(current) ?: return false
                val path = row.path ?: return false
                if (row.isDirectory && !row.expanded) {
                    onToggle(path)
                }
                return true
            }

            GLFW.GLFW_KEY_LEFT -> {
                val row = rows.getOrNull(current) ?: return false
                val path = row.path ?: return false
                if (row.isDirectory && row.expanded) {
                    onToggle(path)
                } else {
                    path.parent()?.let(onSelect)
                }
                return true
            }

            GLFW.GLFW_KEY_ENTER -> {
                val row = rows.getOrNull(current) ?: return false
                val path = row.path ?: return false
                if (row.isDirectory) {
                    if (!row.expanded) onToggle(path)
                } else {
                    onOpen(path)
                }
                return true
            }

            GLFW.GLFW_KEY_DELETE -> {
                onDeleteRequested()
                return true
            }
        }
        return false
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val max = (rows().size - visibleCount()).coerceAtLeast(0)
        onScroll((state().scrollRow - scrollY.toInt() * 3).coerceIn(0, max))
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        state().selectedPath?.let {
            output.add(NarratedElementType.HINT, Component.literal(it.toString()))
        }
    }

    private fun rows(): List<TreeRow> = state().rows

    private fun visibleCount(): Int =
        (height / rowHeight).coerceAtLeast(1)

    private fun rowAt(
        mouseX: Double,
        mouseY: Double,
        rows: List<TreeRow>,
    ): Int? {
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height) return null
        val index = state().scrollRow + ((mouseY - y) / rowHeight).toInt()
        return index.takeIf { it in rows.indices }
    }

    private fun isOnChevron(mouseX: Double, depth: Int): Boolean {
        val indent = x + 8 + depth * UiMetrics.TREE_INDENT
        return mouseX in indent.toDouble()..(indent + 12).toDouble()
    }

    private fun selectRow(rows: List<TreeRow>, index: Int) {
        rows.getOrNull(index)?.path?.let(onSelect)
        val visible = visibleCount()
        val scroll = state().scrollRow
        when {
            index < scroll -> onScroll(index)
            index >= scroll + visible -> onScroll(index - visible + 1)
        }
    }

}
