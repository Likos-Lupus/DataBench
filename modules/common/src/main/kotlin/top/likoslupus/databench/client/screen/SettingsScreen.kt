package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.ToolWindowList
import top.likoslupus.databench.client.widget.ToolWindowRow
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.NavigationBarPosition
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class SettingsScreen(
    private val viewModel: WorkbenchViewModel,
    private val back: Screen,
) : Screen(Component.translatable("screen.databench.settings")) {

    private enum class Page(val labelKey: String) {
        APPEARANCE("screen.databench.settings.appearance.page"),
        KEYMAP("screen.databench.settings.keymap.page"),
        EDITOR("screen.databench.settings.editor.page"),
    }

    private lateinit var search: EditBox
    private lateinit var keymapList: ToolWindowList
    private var page = Page.APPEARANCE
    private var query = ""
    private var captureAction: ActionId? = null
    private var message: String? = null
    private var keymapReset: FlatButton? = null
    private var initialShowNames = true
    private var initialNavigation = NavigationBarPosition.STATUS

    private val panelWidth: Int
        get() = minOf(820, width - 16).coerceAtLeast(240)
    private val panelHeight: Int
        get() = minOf(560, height - 16).coerceAtLeast(160)
    private val panelX: Int
        get() = (width - panelWidth) / 2
    private val panelY: Int
        get() = (height - panelHeight) / 2
    private val leftWidth: Int
        get() = minOf(210, panelWidth / 3).coerceAtLeast(110)
    private val titleHeight = 32
    private val footerHeight = 44
    private val contentX: Int
        get() = panelX + leftWidth
    private val contentY: Int
        get() = panelY + titleHeight
    private val contentWidth: Int
        get() = panelWidth - leftWidth
    private val contentHeight: Int
        get() = panelHeight - titleHeight - footerHeight

    override fun init() {
        initialShowNames = viewModel.state.layout.showStripeLabels
        initialNavigation = viewModel.state.layout.navigationBar
        search = EditBox(
            font,
            panelX + SpacingTokens.L,
            panelY + titleHeight + 36,
            leftWidth - SpacingTokens.XL,
            16,
            Component.translatable("screen.databench.settings.search"),
        ).also {
            it.setMaxLength(120)
            it.isBordered = false
            it.setTextColor(ColorTokens.TEXT_PRIMARY)
            it.setHint(Component.translatable("screen.databench.settings.search"))
            it.setResponder { value ->
                query = value
                refreshKeymap()
            }
            addRenderableWidget(it)
        }

        keymapList = ToolWindowList(
            x = contentX + SpacingTokens.XL,
            y = contentY + 52,
            width = contentWidth - SpacingTokens.XXL,
            height = (contentHeight - 94).coerceAtLeast(40),
            rowsProvider = ::keymapRows,
            emptyText = UiText("screen.databench.keymap.empty"),
            font = font,
            onActivate = { row ->
                row.actionId?.let { action ->
                    captureAction = action
                    message = Component.translatable(
                        "screen.databench.settings.press_for",
                        row.label.toComponent().string,
                    ).string
                }
            },
        ).also { addRenderableWidget(it) }
        keymapList.visible = false

        val resetKeymap = FlatButton(
            x = contentX + SpacingTokens.XL,
            y = panelY + panelHeight - footerHeight - 26,
            width = 120,
            height = 18,
            label = Component.translatable("screen.databench.keymap.reset_all"),
            font = font,
            onPress = {
                viewModel.resetAllKeymap()
                message = Component.translatable("screen.databench.settings.keymap_reset").string
            },
        )
        addRenderableWidget(resetKeymap)
        resetKeymap.visible = false
        keymapReset = resetKeymap

        val buttonY = panelY + panelHeight - 32
        addRenderableWidget(
            FlatButton(
                x = panelX + panelWidth - 300,
                y = buttonY,
                width = 90,
                height = 20,
                label = Component.translatable("gui.ok"),
                font = font,
                onPress = { finish(commit = true) },
            )
        )
        addRenderableWidget(
            FlatButton(
                x = panelX + panelWidth - 204,
                y = buttonY,
                width = 90,
                height = 20,
                label = Component.translatable("gui.cancel"),
                font = font,
                onPress = { finish(commit = false) },
            )
        )
        addRenderableWidget(
            FlatButton(
                x = panelX + panelWidth - 108,
                y = buttonY,
                width = 90,
                height = 20,
                label = Component.translatable("screen.databench.settings.apply"),
                font = font,
                onPress = {
                    message = Component.translatable("screen.databench.settings.applied").string
                },
            )
        )
        refreshKeymap()
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, 0x99000000.toInt())
        extractor.fill(
            panelX,
            panelY,
            panelX + panelWidth,
            panelY + panelHeight,
            ColorTokens.BACKGROUND
        )
        extractor.fill(panelX, panelY, panelX + panelWidth, panelY + titleHeight, ColorTokens.PANEL)
        extractor.fill(
            panelX,
            panelY + titleHeight - 1,
            panelX + panelWidth,
            panelY + titleHeight,
            ColorTokens.BORDER
        )
        extractor.fill(
            panelX,
            panelY + titleHeight,
            panelX + leftWidth,
            panelY + panelHeight - footerHeight,
            ColorTokens.PANEL_SECONDARY
        )
        extractor.fill(
            panelX + leftWidth,
            panelY + titleHeight,
            panelX + leftWidth + 1,
            panelY + panelHeight,
            ColorTokens.BORDER
        )
        extractor.fill(
            panelX,
            panelY + panelHeight - footerHeight,
            panelX + panelWidth,
            panelY + panelHeight,
            ColorTokens.PANEL
        )
        extractor.fill(
            panelX,
            panelY + panelHeight - footerHeight,
            panelX + panelWidth,
            panelY + panelHeight - footerHeight + 1,
            ColorTokens.BORDER
        )
        extractor.fill(
            panelX + SpacingTokens.L,
            panelY + titleHeight + 36,
            panelX + leftWidth - SpacingTokens.S,
            panelY + titleHeight + 52,
            ColorTokens.PANEL,
        )
        extractor.outline(
            panelX + SpacingTokens.L,
            panelY + titleHeight + 36,
            leftWidth - SpacingTokens.XL,
            16,
            ColorTokens.BORDER,
        )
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
            Component.translatable("screen.databench.settings.title"),
            panelX + SpacingTokens.L,
            panelY + 11,
            ColorTokens.TEXT_PRIMARY,
        )
        IconRenderer.draw(
            extractor,
            ActionIcon.CLOSE,
            panelX + panelWidth - 22,
            panelY + 8,
            SizeTokens.ICON_SMALL,
        )

        Page.entries.forEachIndexed { index, entry ->
            val y = categoryY(index)
            val selected = entry == page
            if (selected) {
                extractor.fill(panelX + 1, y - 3, panelX + leftWidth, y + 16, ColorTokens.SELECTION)
                extractor.fill(panelX, y - 3, panelX + 2, y + 16, ColorTokens.ACCENT)
            }
            extractor.text(
                font,
                Component.translatable(entry.labelKey),
                panelX + SpacingTokens.L,
                y,
                if (selected) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
            )
        }

        val breadcrumb = Component.translatable(
            if (page == Page.APPEARANCE) "screen.databench.settings.appearance.breadcrumb"
            else if (page == Page.KEYMAP) "screen.databench.settings.keymap.breadcrumb"
            else "screen.databench.settings.editor.breadcrumb"
        ).string
        extractor.text(
            font,
            font.plainSubstrByWidth(breadcrumb, contentWidth - SpacingTokens.XL * 2),
            contentX + SpacingTokens.XL,
            contentY + 14,
            ColorTokens.TEXT_PRIMARY,
        )

        when (page) {
            Page.APPEARANCE -> drawAppearance(extractor, mouseX, mouseY)
            Page.EDITOR -> extractor.text(
                font,
                Component.translatable("screen.databench.settings.editor.placeholder"),
                contentX + SpacingTokens.XL,
                contentY + 70,
                ColorTokens.TEXT_DISABLED,
            )

            Page.KEYMAP -> drawKeymapStatus(extractor)
        }

        message?.let {
            extractor.text(
                font,
                it,
                contentX + SpacingTokens.XL,
                panelY + panelHeight - 74,
                ColorTokens.TEXT_SECONDARY,
            )
        }
    }

    private fun drawAppearance(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        val rows = listOf(
            "screen.databench.settings.theme" to
                    Component.translatable("screen.databench.settings.theme.value").string,
            "screen.databench.settings.show_names" to
                    if (viewModel.state.layout.showStripeLabels) "✓" else "",
            "screen.databench.settings.navigation" to
                    Component.translatable(navigationKey()).string,
            "screen.databench.settings.reset_layout" to "",
        )
        rows.forEachIndexed { index, (label, value) ->
            val y = appearanceRowY(index)
            if (index < 3 && mouseX in contentX + SpacingTokens.XL..<contentX + contentWidth - 12 &&
                mouseY in y - 3..<y + 16
            ) {
                extractor.fill(
                    contentX + SpacingTokens.L,
                    y - 3,
                    contentX + contentWidth - SpacingTokens.M,
                    y + 16,
                    ColorTokens.HOVER,
                )
            }
            if (index == 3 && mouseX in contentX + SpacingTokens.XL..<contentX + contentWidth - 12 &&
                mouseY in y - 3..<y + 16
            ) {
                extractor.fill(
                    contentX + SpacingTokens.L,
                    y - 3,
                    contentX + contentWidth - SpacingTokens.M,
                    y + 16,
                    ColorTokens.HOVER,
                )
            }
            extractor.text(
                font,
                Component.translatable(label),
                contentX + SpacingTokens.XL,
                y,
                ColorTokens.TEXT_PRIMARY,
            )
            if (value.isNotEmpty()) {
                extractor.text(
                    font,
                    value,
                    contentX + contentWidth - SpacingTokens.XL - font.width(value),
                    y,
                    ColorTokens.TEXT_SECONDARY,
                )
            }
        }
    }

    private fun drawKeymapStatus(extractor: GuiGraphicsExtractor) {
        val conflicts = viewModel.state.actionStates.values
                .filter { it.shortcut != null }
                .groupBy { it.shortcut }
                .filterValues { it.size > 1 }
        val status = when {
            captureAction != null -> message
                ?: Component.translatable("screen.databench.settings.press").string

            conflicts.isNotEmpty() -> Component.translatable(
                "screen.databench.settings.conflicts",
                conflicts.entries.joinToString(", ") { "${it.key} (${it.value.size})" },
            ).string

            else -> Component.translatable("screen.databench.settings.click_to_assign").string
        }
        extractor.text(
            font,
            status,
            contentX + SpacingTokens.XL,
            contentY + 40,
            if (conflicts.isNotEmpty()) ColorTokens.ERROR else ColorTokens.TEXT_SECONDARY,
        )
    }

    override fun mouseClicked(
        event: MouseButtonEvent,
        doubleClick: Boolean,
    ): Boolean {
        if (super.mouseClicked(event, doubleClick)) return true
        val mx = event.x().toInt()
        val my = event.y().toInt()

        Page.entries.forEachIndexed { index, entry ->
            if (mx in panelX..<panelX + leftWidth && my in categoryY(index) - 3..<categoryY(index) + 16) {
                setPage(entry)
                return true
            }
        }

        if (page == Page.APPEARANCE) {
            val index = (0..3).firstOrNull { my in appearanceRowY(it) - 3..<appearanceRowY(it) + 16 }
            when (index) {
                1 -> viewModel.dispatch(
                    WorkbenchIntent.SetStripeLabels(!viewModel.state.layout.showStripeLabels)
                )

                2 -> viewModel.dispatch(
                    WorkbenchIntent.SetNavigationBar(nextNavigation())
                )

                3 -> viewModel.resetLayout()
            }
            if (index != null) return true
        }

        if (mx in panelX + panelWidth - 22..<panelX + panelWidth - 6 &&
            my in panelY + 4..<panelY + 28
        ) {
            finish(commit = false)
            return true
        }
        return false
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val action = captureAction
        if (action != null) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                captureAction = null
                message = null
                return true
            }
            if (MinecraftShortcutAdapter.isModifier(event.key())) return true
            val gesture = MinecraftShortcutAdapter.toGesture(event.key(), event.modifiers())
            if (gesture == null) {
                message = Component.translatable("screen.databench.settings.unsupported").string
                return true
            }
            viewModel.setKeymapBinding(action, gesture)
            captureAction = null
            message = Component.translatable(
                "screen.databench.settings.assigned",
                gesture.displayName,
            ).string
            return true
        }
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            finish(commit = false)
            return true
        }
        return super.keyPressed(event)
    }

    override fun onClose() {
        finish(commit = false)
    }

    override fun isPauseScreen(): Boolean =
        false

    private fun setPage(next: Page) {
        page = next
        keymapList.visible = next == Page.KEYMAP
        keymapReset?.visible = next == Page.KEYMAP
        captureAction = null
        message = null
        if (next == Page.KEYMAP) refreshKeymap()
    }

    private fun refreshKeymap() {
        keymapList.setRowsProvider(::keymapRows)
    }

    private fun keymapRows(): List<ToolWindowRow> {
        val conflicts = viewModel.state.actionStates.values
                .filter { it.shortcut != null }
                .groupBy { it.shortcut }
                .filterValues { it.size > 1 }
                .keys
        return viewModel.state.actionStates.values
                .filter {
                    query.isBlank() ||
                            it.action.label.toComponent().string.contains(
                                query,
                                ignoreCase = true
                            ) ||
                            it.id.value.contains(query, ignoreCase = true)
                }
                .sortedBy { it.action.label.key }
                .map { action ->
                    val conflict = action.shortcut != null && action.shortcut in conflicts
                    ToolWindowRow(
                        label = action.action.label,
                        detail = action.shortcut
                            ?: Component.translatable("screen.databench.settings.unassigned").string,
                        icon = action.action.icon,
                        enabled = true,
                        actionId = action.id,
                        severity = if (conflict) {
                            top.likoslupus.databench.presentation.state.MessageSeverity.ERROR
                        } else {
                            top.likoslupus.databench.presentation.state.MessageSeverity.INFO
                        },
                    )
                }
    }

    private fun categoryY(index: Int): Int =
        panelY + titleHeight + 70 + index * 24

    private fun appearanceRowY(index: Int): Int =
        contentY + 48 + index * 24

    private fun navigationKey(): String =
        when (viewModel.state.layout.navigationBar) {
            NavigationBarPosition.STATUS -> "screen.databench.settings.navigation.status"
            NavigationBarPosition.TOP -> "screen.databench.settings.navigation.top"
            NavigationBarPosition.HIDDEN -> "screen.databench.settings.navigation.hidden"
        }

    private fun nextNavigation(): NavigationBarPosition =
        when (viewModel.state.layout.navigationBar) {
            NavigationBarPosition.STATUS -> NavigationBarPosition.TOP
            NavigationBarPosition.TOP -> NavigationBarPosition.HIDDEN
            NavigationBarPosition.HIDDEN -> NavigationBarPosition.STATUS
        }

    private fun finish(commit: Boolean) {
        if (!commit) {
            if (viewModel.state.layout.showStripeLabels != initialShowNames) {
                viewModel.dispatch(WorkbenchIntent.SetStripeLabels(initialShowNames))
            }
            if (viewModel.state.layout.navigationBar != initialNavigation) {
                viewModel.dispatch(WorkbenchIntent.SetNavigationBar(initialNavigation))
            }
        }
        minecraft.execute { minecraft.setScreen(back) }
    }

}
