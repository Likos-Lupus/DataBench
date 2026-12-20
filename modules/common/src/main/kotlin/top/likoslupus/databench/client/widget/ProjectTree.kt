package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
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
    private val uiScale: () -> Float = { 1f },
    private val workspaceName: () -> String = { state().rows.firstOrNull()?.label.orEmpty() },
) : AbstractWidget(x, y, width, height, Component.translatable("screen.databench.project")) {

    private val rowHeight = maxOf(SizeTokens.TREE_ROW, font.lineHeight + SpacingTokens.L)

    private val visibleCount get() = ((height - SpacingTokens.S) / rowHeight).coerceAtLeast(1)

    private val drag = ScrollDrag()
    private val hint = HoverHint()
    private val wheel = WheelSteps()
    private var typeAhead = ""
    private var typedAt = 0L

    private fun track(tree: ProjectTreeUiState) =
        ScrollTrack(
            x + width,
            y,
            height,
            visibleCount,
            tree.rows.size,
            tree.scrollRow.coerceIn(0, (tree.rows.size - visibleCount).coerceAtLeast(0)),
        )

    private fun indent(depth: Int): Int {
        val step = if (width >= 220) SpacingTokens.XXL else SpacingTokens.XL
        return x + SpacingTokens.L + minOf(depth * step, (width - 96).coerceAtLeast(0))
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val tree = state()
        val track = track(tree)
        val hovered = rowAt(mouseX, mouseY, track)
        var tooltip: String? = null
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        extractor.enableScissor(x, y, x + width, y + height)
        for (index in track.offset until minOf(tree.rows.size, track.offset + visibleCount)) {
            val row = tree.rows[index]
            val top = y + SpacingTokens.XS + (index - track.offset) * rowHeight
            val selected = row.path != null && row.path == tree.selectedPath
            val background = when {
                selected -> if (isFocused) ColorTokens.SELECTION else ColorTokens.INACTIVE_SELECTION
                index == hovered && !row.loading -> ColorTokens.HOVER
                else -> null
            }
            if (background != null) {
                Surface.fill(
                    extractor,
                    x + SpacingTokens.S,
                    top,
                    width - SpacingTokens.L,
                    rowHeight,
                    background,
                )
            }
            val left = indent(row.depth)
            val iconY = top + (rowHeight - SizeTokens.ICON_NORMAL) / 2
            if (row.isDirectory && row.path != null) {
                val chevron =
                    if (row.expanded) ActionIcon.CHEVRON_DOWN else ActionIcon.CHEVRON_RIGHT
                IconRenderer.draw(extractor, chevron, left, iconY)
            }
            val icon = when {
                row.loading -> ActionIcon.REFRESH
                row.path == null -> ActionIcon.WORKSPACE
                row.path?.isPackRoot == true ->
                    if (row.isZip) ActionIcon.ZIP else ActionIcon.DATAPACK

                row.isDirectory -> ActionIcon.FOLDER
                else -> IconRenderer.fileIcon(row.label)
            }
            val iconX = left + if (row.depth == 0) 0 else SizeTokens.ICON_NORMAL
            IconRenderer.draw(extractor, icon, iconX, iconY)
            val label = when {
                row.loading && row.path == null ->
                    Component.translatable("screen.databench.working").string

                row.path == null -> workspaceName()
                else -> row.label
            }
            val textX = iconX + SizeTokens.ICON_NORMAL + SpacingTokens.S
            var right = x + width - SpacingTokens.XL
            if (row.readOnly) {
                right -= SizeTokens.ICON_SMALL
                IconRenderer.draw(
                    extractor,
                    ActionIcon.LOCK,
                    right,
                    top + (rowHeight - SizeTokens.ICON_SMALL) / 2,
                    SizeTokens.ICON_SMALL,
                )
                right -= SpacingTokens.S
            }
            if (row.problem != null) {
                right -= SizeTokens.ICON_NORMAL
                IconRenderer.draw(
                    extractor,
                    if (row.problem == "INVALID") ActionIcon.ERROR else ActionIcon.WARNING,
                    right,
                    iconY,
                )
                right -= SpacingTokens.S
            }
            val color = when {
                row.loading -> ColorTokens.TEXT_DISABLED
                row.problem == "INVALID" -> ColorTokens.ERROR
                row.problem != null -> ColorTokens.WARNING
                else -> ColorTokens.TEXT_PRIMARY
            }
            val clipped = font.ellipsize(label, right - textX)
            extractor.text(
                font,
                clipped,
                textX,
                top + (rowHeight - font.lineHeight) / 2,
                color,
                false,
            )
            if (index == hovered && !row.loading) {
                tooltip = buildList {
                    add(row.path?.toString() ?: label)
                    if (row.readOnly)
                        add(Component.translatable("screen.databench.readonly").string)
                    if (row.problem != null) {
                        val key = if (row.problem == "INVALID") "invalid" else "incompatible"
                        add(Component.translatable("screen.databench.project.$key").string)
                    }
                }.joinToString("  ")
            }
        }
        if (tree.rows.size <= 1) {
            val key = if (tree.filter.isNotBlank()) {
                "screen.databench.project.no_match"
            } else {
                "screen.databench.project.empty"
            }
            val label =
                font.ellipsize(Component.translatable(key).string, width - SpacingTokens.XXL)
            extractor.text(
                font,
                label,
                x + SpacingTokens.L,
                y + rowHeight + SpacingTokens.L,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        track.draw(extractor, track.contains(mouseX, mouseY))
        extractor.disableScissor()
        hint.show(extractor, font, tooltip, mouseX, mouseY, uiScale())
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val leftClick = event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT
        if (!leftClick && event.button() != GLFW.GLFW_MOUSE_BUTTON_RIGHT) return false
        if (!isMouseOver(event.x(), event.y())) return false
        typeAhead = ""
        val mx = event.x().toInt()
        val my = event.y().toInt()
        val tree = state()
        val track = track(tree)
        onFocusRequested()
        if (leftClick && drag.start(track, mx, my, onScroll)) return true
        val row = rowAt(mx, my, track)?.let { tree.rows[it] }
        val path = row?.path
        if (path != null) onSelect(path)
        if (!leftClick) {
            onContextMenu(path, mx, my)
        } else if (row != null && path != null) {
            val chevronX = indent(row.depth)
            val onChevron = mx in chevronX..<chevronX + SizeTokens.ICON_NORMAL
            when {
                row.isDirectory && onChevron != doubleClick -> toggle(row, path)
                !row.isDirectory && doubleClick -> onOpen(path)
            }
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val tree = state()
        val rows = tree.rows
        val current = rows.indexOfFirst { it.path != null && it.path == tree.selectedPath }
        val row = rows.getOrNull(current)
        val path = row?.path
        val track = track(tree)
        fun select(index: Int, direction: Int) {
            val next = TreeNavigation.nearest(rows, index, direction) ?: return
            this.select(tree, next)
        }
        when (event.key()) {
            GLFW.GLFW_KEY_HOME -> select(0, 1)
            GLFW.GLFW_KEY_END -> select(rows.lastIndex, -1)
            GLFW.GLFW_KEY_DOWN -> select(current + 1, 1)
            GLFW.GLFW_KEY_UP -> select(if (current < 0) rows.lastIndex else current - 1, -1)
            GLFW.GLFW_KEY_PAGE_DOWN -> select(current + visibleCount, 1)
            GLFW.GLFW_KEY_PAGE_UP -> select(current - visibleCount, -1)
            GLFW.GLFW_KEY_RIGHT, GLFW.GLFW_KEY_KP_ADD -> {
                if (path == null) select(0, 1)
                else if (row.isDirectory && !row.loading) {
                    if (!row.expanded) toggle(row, path)
                    else if (event.key() == GLFW.GLFW_KEY_RIGHT &&
                        rows.getOrNull(current + 1)?.path?.parent() == path
                    ) {
                        select(current + 1, 1)
                    }
                }
            }

            GLFW.GLFW_KEY_LEFT, GLFW.GLFW_KEY_KP_SUBTRACT -> if (path != null) {
                if (row.isDirectory && row.expanded) onToggle(path)
                else if (event.key() == GLFW.GLFW_KEY_LEFT) path.parent()?.let { parent ->
                    val parentIndex = rows.indexOfFirst { it.path == parent }
                    if (parentIndex >= 0) select(parentIndex, -1)
                }
            }

            GLFW.GLFW_KEY_SPACE, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> if (path != null) {
                if (row.isDirectory) toggle(row, path) else onOpen(path)
            }

            GLFW.GLFW_KEY_DELETE -> if (path != null) onDeleteRequested()
            GLFW.GLFW_KEY_F10, GLFW.GLFW_KEY_MENU -> {
                if (event.key() == GLFW.GLFW_KEY_F10 &&
                    event.modifiers() and GLFW.GLFW_MOD_SHIFT == 0
                )
                    return false
                val top = y + (current - track.offset).coerceIn(0, visibleCount - 1) * rowHeight
                onContextMenu(path, x + width / 2, top + rowHeight / 2)
            }

            else -> return false
        }
        typeAhead = ""
        return true
    }

    private fun toggle(row: TreeRow, path: WorkspacePath) {
        onToggle(path)
        if (row.expanded || visibleCount <= 1) return
        val tree = state()
        val index = tree.rows.indexOfFirst { it.path == path }
        val track = track(tree)
        if (index >= track.offset + visibleCount - 1 && index < tree.rows.lastIndex) {
            onScroll(index - visibleCount + 2)
        }
    }

    private fun select(tree: ProjectTreeUiState, index: Int) {
        val path = tree.rows.getOrNull(index)?.path ?: return
        val track = track(tree)
        onSelect(path)
        when {
            index < track.offset -> onScroll(index)
            index >= track.offset + visibleCount -> onScroll(index - visibleCount + 1)
        }
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val text = TextBoundaries.fromCodePoint(event.codepoint())?.takeUnless { it.isBlank() }
            ?: return false
        val now = System.nanoTime()
        if (now - typedAt > 900_000_000L) typeAhead = ""
        typedAt = now
        val tree = state()
        val current = tree.rows.indexOfFirst { it.path != null && it.path == tree.selectedPath }
        val query = typeAhead + text
        val index = TreeNavigation.prefix(tree.rows, current, query)
        if (index != null) {
            typeAhead = query
            select(tree, index)
        } else {
            typeAhead = text
            TreeNavigation.prefix(tree.rows, current, text)?.let { select(tree, it) }
        }
        return true
    }

    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        if (!focused) {
            drag.end()
            typeAhead = ""
        }
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double) =
        drag.move(track(state()), event.y().toInt(), onScroll)

    override fun mouseReleased(event: MouseButtonEvent) =
        drag.end()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val track = track(state())
        val next = (track.offset - wheel.take(scrollY * 3)).coerceIn(0, track.maximum)
        if (next != track.offset) onScroll(next)
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        state().selectedPath?.let {
            output.add(NarratedElementType.HINT, Component.literal(it.toString()))
        }
    }

    private fun rowAt(mouseX: Int, mouseY: Int, track: ScrollTrack): Int? {
        val firstY = y + SpacingTokens.XS
        if (mouseX !in x..<x + width ||
            mouseY !in firstY..<y + height ||
            track.contains(mouseX, mouseY)
        )
            return null
        val row = (mouseY - firstY) / rowHeight
        return (track.offset + row).takeIf { row < visibleCount && it < track.total }
    }

}

internal object TreeNavigation {

    fun nearest(rows: List<TreeRow>, index: Int, direction: Int): Int? {
        if (rows.isEmpty()) return null
        val start = index.coerceIn(rows.indices)
        var next = start
        while (next in rows.indices && rows[next].path == null) next += direction
        if (next in rows.indices) return next
        next = start - direction
        while (next in rows.indices && rows[next].path == null) next -= direction
        return next.takeIf { it in rows.indices }
    }

    fun prefix(rows: List<TreeRow>, current: Int, query: String): Int? {
        val start = if (query.codePointCount(0, query.length) == 1) {
            current + 1
        } else {
            current.coerceAtLeast(0)
        }
        for (step in rows.indices) {
            val index = (start + step) % rows.size
            val row = rows[index]
            if (row.path != null && row.label.startsWith(query, ignoreCase = true)) return index
        }
        return null
    }

}
