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
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.search.SearchRows

class SearchResultList(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val results: () -> List<SearchResult>,
    private val font: Font,
    private val uiScale: () -> Float = { 1f },
    private val onActivate: (SearchResult) -> Unit,
) : AbstractWidget(x, y, width, height, Component.translatable("screen.databench.search.results")) {

    var selectedIndex: Int = 0
        private set
    private var scroll = 0
    private val drag = ScrollDrag()
    private val wheel = WheelSteps()
    private var mode: SearchMode? = null
    private var cachedItems: List<SearchResult>? = null
    private var cachedCapacity = -1
    private lateinit var layout: SearchRows
    private val hint = HoverHint()

    private val rowHeight get() = if (width < 300) 20 else SizeTokens.TREE_ROW

    internal val selectedTop get() = y + (selectedIndex - scroll) * rowHeight

    internal val selectedBottom get() = selectedTop + rowHeight

    private val capacity get() = (height / rowHeight).coerceAtLeast(1)

    private fun rows(): SearchRows {
        val items = results()
        if (items !== cachedItems || cachedCapacity != capacity) {
            cachedItems = items
            cachedCapacity = capacity
            layout = SearchRows(items, mode, capacity)
        }
        return layout
    }

    private val track get() = ScrollTrack(right, y, height, capacity, rows().size, scroll)

    private val SearchResult.label get() = displayLabel?.toComponent()?.string ?: title

    fun place(left: Int, top: Int, availableWidth: Int, availableHeight: Int) {
        drag.end()
        x = left
        y = top
        setWidth(availableWidth)
        setHeight(availableHeight.coerceAtLeast(1))
        clampSelection()
    }

    fun select(index: Int) {
        selectedIndex = index
        clampSelection()
    }

    fun clampSelection() {
        selectedIndex = selectedIndex.coerceIn(0, results().lastIndex.coerceAtLeast(0))
        scroll = rows().reveal(selectedIndex, scroll)
    }

    fun reset(grouping: SearchMode? = null) {
        mode = grouping
        cachedItems = null
        drag.end()
        scroll = 0
        selectedIndex = 0
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val items = results()
        val scrollbar = track
        scroll = scroll.coerceIn(0, scrollbar.maximum)
        extractor.enableScissor(x, y, right, bottom)
        if (items.isEmpty()) {
            val empty = Component.translatable("screen.databench.search.no_results")
            extractor.text(
                font,
                empty,
                x + (width - font.width(empty)) / 2,
                y + (height - font.lineHeight) / 2,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        var tooltip: String? = null
        val rows = rows()
        for (row in scroll until minOf(rows.size, scroll + capacity)) {
            val top = y + (row - scroll) * rowHeight
            val header = rows.heading(row)
            if (header != null) {
                val title = font.ellipsize(header.toComponent().string, width - SpacingTokens.XXL)
                val rightEdge = x + SpacingTokens.M + font.width(title) + SpacingTokens.L
                val mid = top + rowHeight / 2
                extractor.text(
                    font,
                    title,
                    x + SpacingTokens.M,
                    mid - font.lineHeight / 2,
                    ColorTokens.TEXT_SECONDARY,
                    false,
                )
                if (rightEdge < right - SpacingTokens.L) {
                    extractor.fill(
                        rightEdge,
                        mid,
                        right - SpacingTokens.L,
                        mid + 1,
                        ColorTokens.BORDER_STRONG,
                    )
                }
                continue
            }
            val index = rows.item(row) ?: continue
            val item = items[index]
            val selected = index == selectedIndex
            val hovered = active &&
                    mouseX in x..<right &&
                    mouseY in top..<top + rowHeight &&
                    !scrollbar.contains(mouseX, mouseY)
            val end = right - if (scrollbar.active) SpacingTokens.XL else SpacingTokens.L
            if (selected || hovered) {
                val color = if (selected) ColorTokens.SELECTION else ColorTokens.HOVER
                Surface.fill(extractor, x, top, width - SpacingTokens.S, rowHeight, color)
            }
            val icon = item.icon ?: when (item.kind) {
                SearchResultKind.RECENT -> ActionIcon.RECENT
                SearchResultKind.ACTION -> ActionIcon.SEARCH
                else -> IconRenderer.fileIcon(item.title)
            }
            val iconX = x + SpacingTokens.M
            IconRenderer.draw(
                extractor,
                icon,
                iconX,
                top + (rowHeight - SizeTokens.ICON_NORMAL) / 2,
                tint = if (item.enabled) -1 else ColorTokens.DISABLED_ICON,
            )
            val textX = iconX + SizeTokens.ICON_NORMAL + SpacingTokens.M
            val textY = top + (rowHeight - font.lineHeight) / 2
            val fullTitle = item.label
            val fullDetail = item.reason?.toComponent()?.string ?: item.subtitle.orEmpty()
            val space = end - textX
            val detailWidth = when {
                item.kind == SearchResultKind.ACTION -> space * 3 / 5
                else ->
                    (space - minOf(
                        space * 2 / 3,
                        font.width(fullTitle)
                    ) - SpacingTokens.L).coerceAtLeast(0)
            }
            val detail = font.ellipsize(fullDetail, detailWidth)
            val detailX = end - font.width(detail)
            val title = font.ellipsize(fullTitle, detailX - textX - SpacingTokens.M)
            val titleColor =
                if (item.enabled) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_DISABLED
            extractor.text(font, title, textX, textY, titleColor, false)
            extractor.text(font, detail, detailX, textY, ColorTokens.TEXT_SECONDARY, false)
            if (hovered && (fullTitle != title || fullDetail != detail))
                tooltip = "$fullTitle  $fullDetail"
        }
        extractor.disableScissor()
        scrollbar.draw(extractor, scrollbar.contains(mouseX, mouseY))
        hint.show(extractor, font, tooltip, mouseX, mouseY, uiScale())
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(event.x(), event.y()))
            return false
        if (drag.start(track, event.x().toInt(), event.y().toInt()) { scroll = it }) return true
        val row = ((event.y() - y) / rowHeight).toInt()
        if (row >= capacity) return true
        val index = rows().item(scroll + row) ?: return true
        val item = results().getOrNull(index) ?: return true
        selectedIndex = index
        onActivate(item)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        drag.move(track, event.y().toInt()) { scroll = it }

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        drag.end()

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.key()) {
            GLFW.GLFW_KEY_DOWN -> selectedIndex++
            GLFW.GLFW_KEY_UP -> selectedIndex--
            GLFW.GLFW_KEY_PAGE_DOWN -> selectedIndex = rows().pageFrom(selectedIndex, 1)
            GLFW.GLFW_KEY_PAGE_UP -> selectedIndex = rows().pageFrom(selectedIndex, -1)
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER ->
                results().getOrNull(selectedIndex)?.let(onActivate)

            else -> return false
        }
        clampSelection()
        return true
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        scroll = (scroll - wheel.take(scrollY * 3)).coerceIn(0, track.maximum)
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        results().getOrNull(selectedIndex)?.let {
            output.add(NarratedElementType.USAGE, Component.literal(it.label))
        }
    }

}
