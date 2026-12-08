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
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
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
    private val onContextMenu: (WorkspacePath?, Int, Int) -> Unit = { _, _, _ -> },
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.project"),
) {

    private val rowHeight = maxOf(SizeTokens.TREE_ROW, font.lineHeight + 6)

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(
            x, y,
            x + width, y + height,
            ColorTokens.PANEL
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
                    x, top,
                    x + width, top + rowHeight,
                    ColorTokens.SELECTION
                )
                extractor.fill(
                    x, top,
                    x + 2, top + rowHeight,
                    ColorTokens.ACCENT
                )
            } else if (rowAt(mouseX.toDouble(), mouseY.toDouble(), rows) == index) {
                extractor.fill(
                    x, top,
                    x + width, top + rowHeight,
                    ColorTokens.HOVER
                )
            }

            val textColor = when {
                row.loading -> ColorTokens.TEXT_DISABLED
                row.path == null -> ColorTokens.TEXT_SECONDARY
                row.readOnly -> ColorTokens.TEXT_SECONDARY
                else -> ColorTokens.TEXT_PRIMARY
            }
            val indent = x + SpacingTokens.M + row.depth * SpacingTokens.XL
            if (row.path == null) {
                IconRenderer.draw(
                    extractor,
                    ActionIcon.WORKSPACE,
                    indent + 16,
                    top + (rowHeight - SizeTokens.ICON_NORMAL) / 2,
                )
            } else {
                IconRenderer.drawTreeIcon(
                    extractor,
                    isDirectory = row.isDirectory,
                    isZip = row.isZip,
                    expanded = row.expanded,
                    x = indent,
                    y = top + (rowHeight - SizeTokens.ICON_NORMAL) / 2,
                )
            }
            val labelX = indent + 36
            val suffix = buildString {
                when {
                    row.isZip -> append("  ZIP / RO")
                    row.readOnly -> append("  RO")
                }
                row.problem?.let { append("  $it") }
            }
            val available = (x + width - labelX - SpacingTokens.S).coerceAtLeast(1)
            val label = font.plainSubstrByWidth(
                row.label,
                (available - font.width(suffix)).coerceAtLeast(1),
            )
            extractor.text(
                font,
                label,
                labelX,
                top + (rowHeight - font.lineHeight) / 2,
                textColor,
            )
            if (
                suffix.isNotEmpty() &&
                labelX + font.width(label) + font.width(suffix) <= x + width
            ) {
                extractor.text(
                    font,
                    suffix,
                    labelX + font.width(label),
                    top + (rowHeight - font.lineHeight) / 2,
                    if (row.problem != null) ColorTokens.ERROR else ColorTokens.TEXT_DISABLED,
                )
            }
        }
        extractor.disableScissor()
        if (rows.size <= 1) {
            extractor.text(
                font,
                Component.translatable(
                    if (currentState.filter.isNotEmpty()) {
                        "screen.databench.project.no_match"
                    } else {
                        "screen.databench.project.empty"
                    }
                ),
                x + SpacingTokens.L,
                y + rowHeight + SpacingTokens.L,
                ColorTokens.TEXT_DISABLED,
            )
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            val rows = rows()
            val index = rowAt(event.x(), event.y(), rows)
                ?: return false
            val row = rows[index]
            if (row.path != null) onSelect(row.path)
            onFocusRequested()
            onContextMenu(row.path, event.x().toInt(), event.y().toInt())
            return true
        }

        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        isFocused = true
        onFocusRequested()
        val rows = rows()
        val index = rowAt(event.x(), event.y(), rows) ?: return true
        val row = rows[index]
        val path = row.path
            ?: return true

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
        val current = rows.indexOfFirst {
            it.path != null && it.path == state().selectedPath
        }
        when (event.key()) {
            GLFW.GLFW_KEY_DOWN -> {
                selectRow(rows, if (current < 0) 1 else current + 1)
                return true
            }

            GLFW.GLFW_KEY_UP -> {
                selectRow(rows, if (current < 0) rows.lastIndex else current - 1)
                return true
            }

            GLFW.GLFW_KEY_RIGHT -> {
                val row = rows.getOrNull(current)
                    ?: return false
                val path = row.path
                    ?: return false
                if (row.isDirectory && !row.expanded) onToggle(path)
                return true
            }

            GLFW.GLFW_KEY_LEFT -> {
                val row = rows.getOrNull(current)
                    ?: return false
                val path = row.path
                    ?: return false
                if (row.isDirectory && row.expanded) onToggle(path) else path.parent()
                        ?.let(onSelect)
                return true
            }

            GLFW.GLFW_KEY_ENTER -> {
                val row = rows.getOrNull(current)
                    ?: return false
                val path = row.path
                    ?: return false
                if (row.isDirectory && !row.expanded) onToggle(path) else onOpen(path)
                return true
            }

            GLFW.GLFW_KEY_DELETE -> {
                onDeleteRequested()
                return true
            }

            GLFW.GLFW_KEY_F10 -> {
                if (event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0) {
                    val path = state().selectedPath
                    onContextMenu(path, x + width / 2, y + (current.coerceAtLeast(0) * rowHeight))
                    return true
                }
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

    private fun rows(): List<TreeRow> =
        state().rows

    private fun visibleCount(): Int =
        (height / rowHeight).coerceAtLeast(1)

    private fun rowAt(
        mouseX: Double,
        mouseY: Double,
        rows: List<TreeRow>,
    ): Int? {
        if (mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= y + height)
            return null
        val index = state().scrollRow + ((mouseY - y) / rowHeight).toInt()
        return index.takeIf { it in rows.indices }
    }

    private fun isOnChevron(mouseX: Double, depth: Int): Boolean {
        val indent = x + SpacingTokens.M + depth * SpacingTokens.XL + 10
        return mouseX in indent.toDouble()..(indent + 12).toDouble()
    }

    private fun selectRow(rows: List<TreeRow>, index: Int) {
        val safe = index.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
        rows.getOrNull(safe)?.path?.let(onSelect)
        val visible = visibleCount()
        val scroll = state().scrollRow
        when {
            safe < scroll -> onScroll(safe)
            safe >= scroll + visible -> onScroll(safe - visible + 1)
        }
    }

}
