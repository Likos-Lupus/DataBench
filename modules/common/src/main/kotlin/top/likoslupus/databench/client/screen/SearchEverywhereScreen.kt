package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.SearchResultList
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class SearchEverywhereScreen(
    private val viewModel: WorkbenchViewModel,
    private val mode: SearchMode,
    private val back: Screen,
) : Screen(Component.translatable("screen.databench.search")) {

    private lateinit var editBox: EditBox
    private lateinit var results: SearchResultList
    private var query: String = ""
    private var captureShortcut = false
    private var message: String? = null
    private var items: List<SearchResult> = emptyList()

    override fun init() {
        val boxWidth = (width - SpacingTokens.XXL * 2).coerceAtLeast(120)
        val boxX = SpacingTokens.XXL
        val boxY = 36
        editBox = EditBox(font, boxX, boxY, boxWidth, 20, Component.empty())
        editBox.setMaxLength(256)
        editBox.isBordered = true
        editBox.setTextColor(ColorTokens.TEXT_PRIMARY)
        editBox.setResponder {
            query = it
            message = null
            refreshResults()
        }
        addRenderableWidget(editBox)

        results = SearchResultList(
            x = SpacingTokens.XXL,
            y = boxY + 30,
            width = boxWidth,
            height = (height - boxY - 76).coerceAtLeast(40),
            results = { items },
            font = font,
            onActivate = ::activate,
        )
        addRenderableWidget(results)

        addRenderableWidget(
            FlatButton(
                x = width - 150,
                y = height - 28,
                width = 120,
                height = 20,
                label = Component.translatable("screen.databench.search.by_shortcut"),
                font = font,
                onPress = {
                    captureShortcut = true
                    message = Component.translatable("screen.databench.search.press_shortcut").string
                },
            )
        )
        setInitialFocus(editBox)
        refreshResults()
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, ColorTokens.BACKGROUND)
        extractor.fill(0, 0, width, 30, ColorTokens.PANEL)
        extractor.fill(0, 30, width, 31, ColorTokens.BORDER)
        extractor.fill(0, height - 34, width, height, ColorTokens.PANEL_SECONDARY)
        extractor.fill(0, height - 34, width, height - 33, ColorTokens.BORDER)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.text(
            font,
            titleText(),
            SpacingTokens.XXL,
            10,
            ColorTokens.TEXT_PRIMARY,
        )
        val hint = message ?: when {
            captureShortcut -> Component.translatable("screen.databench.search.press_shortcut").string
            items.isEmpty() -> Component.translatable("screen.databench.search.no_results").string
            else -> Component.translatable("screen.databench.search.enter_hint").string
        }
        extractor.text(
            font,
            hint,
            SpacingTokens.XXL,
            height - 22,
            ColorTokens.TEXT_SECONDARY,
        )
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (captureShortcut) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                captureShortcut = false
                message = null
                return true
            }

            if (MinecraftShortcutAdapter.isModifier(event.key()))
                return true

            val gesture = MinecraftShortcutAdapter.toGesture(event.key(), event.modifiers())
            if (gesture == null) {
                message = Component.translatable("screen.databench.search.unsupported").string
                return true
            }

            val action = viewModel.actionForGesture(gesture)
            if (action == null) {
                message = Component.translatable(
                    "screen.databench.search.no_action",
                    gesture.displayName
                ).string
                return true
            }

            captureShortcut = false
            viewModel.performAction(action)
            close()
            return true
        }

        return when (event.key()) {
            GLFW.GLFW_KEY_ESCAPE -> {
                close()
                true
            }

            GLFW.GLFW_KEY_DOWN,
            GLFW.GLFW_KEY_UP,
            GLFW.GLFW_KEY_ENTER,
            GLFW.GLFW_KEY_KP_ENTER -> results.keyPressed(event)

            else -> super.keyPressed(event)
        }
    }

    override fun onClose() {
        close()
    }

    override fun isPauseScreen(): Boolean =
        false


    private fun refreshResults() {
        items = viewModel.search(query, mode)
        results.clampSelection()
    }

    private fun activate(result: SearchResult) {
        if (!result.enabled) {
            message = result.reason?.toComponent()?.string
                ?: Component.translatable("screen.databench.search.reason").string
            return
        }

        viewModel.executeSearchResult(result)
        close()
    }

    private fun close() {
        minecraft.execute { minecraft.setScreen(back) }
    }

    private fun titleText(): Component =
        Component.translatable(
            when (mode) {
                SearchMode.ALL -> "screen.databench.search"
                SearchMode.ACTIONS -> "screen.databench.search.actions"
                SearchMode.FILES -> "screen.databench.search.files"
                SearchMode.RECENT -> "screen.databench.search.recent"
            }
        )

}
