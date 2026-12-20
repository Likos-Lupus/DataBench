package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.compat.currentScreen
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.client.widget.SearchResultList
import top.likoslupus.databench.client.widget.WheelSteps
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class SearchEverywhereScreen(
    private val viewModel: WorkbenchViewModel,
    mode: SearchMode,
    back: Screen,
) : IdeDialog(
    Component.translatable("screen.databench.search"),
    back,
    600,
    408,
    ActionIcon.SEARCH,
    30,
) {

    private lateinit var editBox: IdeField
    private lateinit var results: SearchResultList
    private var query = ""
    private var captureShortcut = false
    private var message: String? = null
    private var items: List<SearchResult> = emptyList()
    private var current = mode
    private val tabs = linkedMapOf<SearchMode, FlatButton>()
    private val tabWheel = WheelSteps()

    private val shortcutWidth get() = minOf(100, contentWidth / 3)

    override fun layoutPage() {
        super.layoutPage()
        tabs.clear()
        for (mode in SearchMode.entries) {
            val label = Component.translatable(mode.labelKey)
            tabs[mode] = addRenderableWidget(
                FlatButton(
                    contentX,
                    contentY,
                    font.width(label) + SpacingTokens.XXL,
                    BUTTON,
                    label,
                    font,
                    { select(mode) },
                    showBackground = false,
                    selected = { current == mode },
                )
            )
        }
        if (needsPaging()) {
            for (delta in listOf(-1, 1)) {
                val previous = delta < 0
                val left = if (previous) contentX else contentX + contentWidth - BUTTON
                val key = if (previous) {
                    "screen.databench.search.previous"
                } else {
                    "screen.databench.search.next"
                }
                addRenderableWidget(
                    FlatButton(
                        left,
                        contentY,
                        BUTTON,
                        BUTTON,
                        Component.translatable(key),
                        font,
                        { cycle(delta) },
                        showBackground = false,
                        icon = if (previous) ActionIcon.BACK else ActionIcon.FORWARD,
                    )
                )
            }
        }
        val fieldTop = contentY + BUTTON + SpacingTokens.M
        editBox = inputField(contentX, fieldTop, contentWidth, title, ActionIcon.SEARCH) {
            setMaxLength(256)
            setResponder {
                query = it
                this@SearchEverywhereScreen.message = null
                refreshResults()
            }
        }
        val resultsTop = fieldTop + IdeField.HEIGHT + SpacingTokens.M
        val resultsHeight = (contentY + contentHeight - resultsTop).coerceAtLeast(1)
        val initial = !::results.isInitialized
        if (initial) {
            results = SearchResultList(
                contentX,
                resultsTop,
                contentWidth,
                resultsHeight,
                { items },
                font,
                { appliedUiScale },
                ::activate,
            )
        }
        results.place(contentX, resultsTop, contentWidth, resultsHeight)
        addRenderableWidget(results)
        addRenderableWidget(
            FlatButton(
                contentX + contentWidth - shortcutWidth,
                footerY + SpacingTokens.S,
                shortcutWidth,
                BUTTON,
                Component.translatable("screen.databench.search.by_shortcut"),
                font,
                {
                    captureShortcut = !captureShortcut
                    message = null
                },
                selected = { captureShortcut },
                showBackground = false,
            )
        )
        if (initial) select(current)
        else {
            arrangeTabs()
            setInitialFocus(editBox)
        }
    }

    private fun tabWidth(tab: FlatButton) =
        font.width(tab.message) + SpacingTokens.XXL

    private fun needsPaging() =
        tabs.values.sumOf(::tabWidth) > contentWidth

    private fun arrangeTabs() {
        val inset = if (needsPaging()) BUTTON + SpacingTokens.XS else 0
        val budget = (contentWidth - inset * 2).coerceAtLeast(1)
        val sizes = tabs.values.map(::tabWidth)
        val visible = SearchTabWindow.fit(sizes, current.ordinal, budget)
        var left = contentX + inset
        tabs.values.forEachIndexed { index, tab ->
            tab.visible = index in visible
            if (tab.visible) {
                tab.x = left
                val width = minOf(sizes[index], budget)
                tab.setWidth((width - SpacingTokens.XS).coerceAtLeast(1))
                left += width
            }
        }
    }

    private fun cycle(delta: Int) {
        select(SearchMode.entries[Math.floorMod(current.ordinal + delta, SearchMode.entries.size)])
    }

    private fun select(mode: SearchMode) {
        current = mode
        arrangeTabs()
        captureShortcut = false
        message = null
        editBox.placeholder = Component.translatable(
            when (mode) {
                SearchMode.ACTIONS -> "screen.databench.search.actions"
                SearchMode.FILES -> "screen.databench.search.files"
                SearchMode.SYMBOLS -> "screen.databench.search.symbols"
                SearchMode.REGISTRY, SearchMode.RESOURCE_IDS, SearchMode.DATA_PACKS -> mode.labelKey
                SearchMode.RECENT -> "screen.databench.search.recent"
                SearchMode.ALL -> "screen.databench.search"
            }
        )
        refreshResults()
        setInitialFocus(editBox)
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        val selected = items.getOrNull(results.selectedIndex)
        val hint = message ?: when {
            captureShortcut ->
                Component.translatable("screen.databench.search.press_shortcut").string

            selected?.enabled == false -> selected.reason?.toComponent()?.string
            else -> Component.translatable("screen.databench.search.enter_hint").string
        }
        val hintWidth = contentWidth - shortcutWidth - SpacingTokens.M
        if (mouseX in contentX..<contentX + hintWidth &&
            mouseY in footerY..<panelY + panelHeight &&
            font.width(hint.orEmpty()) > hintWidth
        ) tooltip(extractor, Component.literal(hint.orEmpty()), mouseX, mouseY)
        label(
            extractor,
            hint.orEmpty(),
            contentX,
            footerY + (30 - font.lineHeight) / 2,
            hintWidth,
            if (captureShortcut) ColorTokens.LINK else ColorTokens.TEXT_SECONDARY,
        )
    }

    override fun pageClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.x() < panelX || event.x() >= panelX + panelWidth ||
            event.y() < panelY || event.y() >= panelY + panelHeight
        ) {
            onClose()
            return true
        }
        val handled = super.pageClicked(event, doubleClick)
        if (minecraft.currentScreen === this) setInitialFocus(editBox)
        return handled
    }

    override fun pageDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        results.mouseDragged(event, dragX, dragY) || super.pageDragged(event, dragX, dragY)

    override fun pageReleased(event: MouseButtonEvent): Boolean {
        val dragged = results.mouseReleased(event)
        return super.pageReleased(event) || dragged
    }

    override fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (mouseY.toInt() in contentY..<contentY + BUTTON &&
            mouseX.toInt() in contentX..<contentX + contentWidth
        ) {
            val delta = tabWheel.take(if (scrollY == 0.0) scrollX else -scrollY)
            if (delta != 0) cycle(delta)
            return true
        }
        return super.pageScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    override fun charTyped(event: CharacterEvent): Boolean =
        captureShortcut || super.charTyped(event)

    override fun keyPressed(event: KeyEvent): Boolean {
        if (captureShortcut) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                captureShortcut = false
                message = null
                return true
            }
            if (MinecraftShortcutAdapter.isModifier(event.key())) return true
            val gesture = MinecraftShortcutAdapter.toGesture(event.key(), event.modifiers())
            if (gesture == null) {
                message = Component.translatable("screen.databench.search.unsupported").string
                return true
            }
            val found = viewModel.search("", SearchMode.ACTIONS).filter {
                it.subtitle == gesture.displayName
            }
            if (found.isEmpty()) {
                message = Component.translatable(
                    "screen.databench.search.no_action",
                    gesture.displayName
                ).string
                return true
            }
            select(SearchMode.ACTIONS)
            editBox.value = ""
            message = gesture.displayName
            items = found
            results.reset()
            return true
        }
        if (event.key() == GLFW.GLFW_KEY_TAB) {
            cycle(if (event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0) -1 else 1)
            return true
        }
        return results.keyPressed(event) || super.keyPressed(event)
    }

    private fun refreshResults() {
        items = viewModel.search(query, current) { it.toComponent().string }
        results.reset(current)
    }

    private fun activate(result: SearchResult) {
        if (!result.enabled) {
            message = result.reason?.toComponent()?.string
                ?: Component.translatable("screen.databench.search.reason").string
            return
        }
        viewModel.executeSearchResult(result)
        onClose()
    }

}

internal object SearchTabWindow {

    fun fit(sizes: List<Int>, active: Int, budget: Int): IntRange {
        var first = active
        var last = active
        var remaining = budget - sizes[active]
        while (remaining > 0) {
            val left = sizes.getOrNull(first - 1)?.takeIf { it <= remaining }
            val right = sizes.getOrNull(last + 1)?.takeIf { it <= remaining }
            if (left != null && (right == null || active - first < last - active)) {
                first--
                remaining -= left
            } else if (right != null) {
                last++
                remaining -= right
            } else break
        }
        return first..last
    }
}
