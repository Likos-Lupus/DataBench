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
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind

class SearchResultList(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val results: () -> List<SearchResult>,
    private val font: Font,
    private val onActivate: (SearchResult) -> Unit,
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.search.results"),
) {

    var selectedIndex: Int = 0
        private set

    private var scroll = 0
    private val rowHeight = 30

    fun clampSelection() {
        selectedIndex = selectedIndex.coerceIn(0, (results().size - 1).coerceAtLeast(0))
        ensureVisible()
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        val items = results()
        if (items.isEmpty()) {
            extractor.text(
                font,
                Component.translatable("screen.databench.search.empty"),
                x + SpacingTokens.L,
                y + SpacingTokens.L,
                ColorTokens.TEXT_DISABLED,
            )
            return
        }
        val visible = (height / rowHeight).coerceAtLeast(1)
        clampSelection()
        scroll = scroll.coerceIn(0, (items.size - visible).coerceAtLeast(0))
        extractor.enableScissor(x, y, x + width, y + height)
        items.drop(scroll).take(visible).forEachIndexed { index, item ->
            val absolute = scroll + index
            val top = y + index * rowHeight
            val selected = absolute == selectedIndex
            if (selected) {
                extractor.fill(x, top, x + width, top + rowHeight, ColorTokens.SELECTION)
                extractor.fill(x, top, x + 2, top + rowHeight, ColorTokens.ACCENT)
            } else if (mouseY in top..<top + rowHeight && mouseX in x..<x + width) {
                extractor.fill(x, top, x + width, top + rowHeight, ColorTokens.HOVER)
            }
            val icon = item.icon ?: when (item.kind) {
                SearchResultKind.ACTION -> ActionIcon.SEARCH
                SearchResultKind.FILE -> ActionIcon.FILE
                SearchResultKind.RECENT -> ActionIcon.REVERT
            }
            IconRenderer.draw(
                extractor,
                icon,
                x + SpacingTokens.M,
                top + 7,
                SizeTokens.ICON_NORMAL,
            )
            val color = if (item.enabled) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_DISABLED
            extractor.text(
                font,
                font.plainSubstrByWidth(
                    item.displayLabel?.toComponent()?.string ?: item.title,
                    width - 120
                ),
                x + 28,
                top + 4,
                color,
            )
            item.subtitle?.let {
                extractor.text(
                    font,
                    font.plainSubstrByWidth(it, width - 120),
                    x + 28,
                    top + 16,
                    ColorTokens.TEXT_SECONDARY,
                )
            }
            if (!item.enabled) {
                val reason = item.reason?.toComponent()?.string ?: "Unavailable"
                extractor.text(
                    font,
                    font.plainSubstrByWidth(reason, 110),
                    x + width - 116,
                    top + 10,
                    ColorTokens.TEXT_DISABLED,
                )
            }
        }
        extractor.disableScissor()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false
        }

        if (event.x() < x || event.x() >= x + width || event.y() < y || event.y() >= y + height) {
            return false
        }

        val index = scroll + ((event.y() - y) / rowHeight).toInt()
        val item = results().getOrNull(index)
            ?: return true

        selectedIndex = index
        onActivate(item)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        when (event.key()) {
            GLFW.GLFW_KEY_DOWN -> {
                selectedIndex = (selectedIndex + 1).coerceAtMost(results().lastIndex.coerceAtLeast(0))
                ensureVisible()
                true
            }

            GLFW.GLFW_KEY_UP -> {
                selectedIndex = (selectedIndex - 1).coerceAtLeast(0)
                ensureVisible()
                true
            }

            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                results().getOrNull(selectedIndex)?.let(onActivate)
                true
            }

            else -> false
        }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val visible = (height / rowHeight).coerceAtLeast(1)
        scroll = (scroll - scrollY.toInt() * 2)
                .coerceIn(0, (results().size - visible).coerceAtLeast(0))
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    private fun ensureVisible() {
        val visible = (height / rowHeight).coerceAtLeast(1)
        when {
            selectedIndex < scroll -> scroll = selectedIndex
            selectedIndex >= scroll + visible -> scroll = selectedIndex - visible + 1
        }
    }

}
