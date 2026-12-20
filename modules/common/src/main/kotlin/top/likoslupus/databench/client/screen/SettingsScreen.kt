package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.screen.PluginPreferences.Status
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.*
import top.likoslupus.databench.core.editor.IndentationMode
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeymapDefaults
import top.likoslupus.databench.presentation.plugin.PluginInfo
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.NavigationBarPosition
import top.likoslupus.databench.presentation.workbench.ToolWindowLayoutState
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel
import kotlin.math.roundToInt

class SettingsScreen(
    private val viewModel: WorkbenchViewModel,
    back: Screen,
    keymap: Boolean = false,
) : IdeDialog(
    Component.translatable("screen.databench.settings.title"),
    back,
    760,
    480,
    ActionIcon.SETTINGS,
) {

    private enum class Page(val id: String) {

        APPEARANCE("appearance"),
        EDITOR("editor"),
        KEYMAP("keymap"),
        PLUGINS("plugins"),

    }

    private data class Option(
        val id: String,
        val value: String,
        val icon: ActionIcon,
        val choices: List<String> = emptyList(),
        val selected: Int = 0,
        val change: ((Int) -> Unit)?,
    )

    private var page = if (keymap) Page.KEYMAP else Page.APPEARANCE
    private var query = ""
    private var editor = viewModel.state.editor
    private var layout = viewModel.state.layout
    private var zoom = viewModel.state.uiScale.takeIf(Float::isFinite) ?: 1f
    private var showNotifications = viewModel.state.showNotifications
    private val preferences = PluginPreferences(viewModel.plugins)
    private var plugins = emptyMap<String, PluginInfo>()
    private var resetLayout = false
    private var resetKeymap = false
    private val changedBindings = mutableMapOf<ActionId, KeyGesture?>()
    private var capture: ActionId? = null
    private var picker: PopupMenu? = null
    private var notice: String? = null
    private var items = emptyList<SearchResult>()
    private var options = emptyMap<String, Option>()
    private var conflicts = emptySet<String>()
    private lateinit var search: IdeField
    private lateinit var list: SearchResultList
    private lateinit var reset: FlatButton

    private val sidebar get() = (panelWidth / 4).coerceIn(86, 176)

    private val mainX get() = panelX + sidebar + SpacingTokens.L

    private val mainWidth get() = panelWidth - sidebar - SpacingTokens.XXL

    private val rowTop get() = contentY + BUTTON + SpacingTokens.S

    private val infoY get() = footerY - SpacingTokens.XXL

    private val infoLineHeight get() = font.lineHeight + SpacingTokens.S

    private val pluginY get() = infoY - infoLineHeight * 4 - SpacingTokens.M

    override fun requestedUiScale() =
        zoom

    override fun layoutPage() {
        super.layoutPage()
        picker = null
        val sideX = panelX + SpacingTokens.M
        val sideWidth = sidebar - SpacingTokens.XL
        val searchLabel = Component.translatable("screen.databench.settings.search")
        search = inputField(sideX, contentY, sideWidth, searchLabel, ActionIcon.SEARCH) {
            placeholder = searchLabel
            setMaxLength(128)
            setResponder {
                query = it
                notice = null
                capture = null
                refresh()
                list.reset()
            }
        }
        Page.entries.forEachIndexed { i, category ->
            addRenderableWidget(
                FlatButton(
                    sideX,
                    rowTop + i * SizeTokens.TREE_ROW,
                    sideWidth,
                    BUTTON,
                    Component.translatable("screen.databench.settings.${category.id}.page"),
                    font,
                    { select(category) },
                    centered = false,
                    showBackground = false,
                    selected = { page == category },
                )
            )
        }
        reset = addRenderableWidget(
            FlatButton(
                sideX,
                footerY - BUTTON - SpacingTokens.S,
                sideWidth,
                BUTTON,
                Component.translatable("screen.databench.keymap.reset_all"),
                font,
                {
                    changedBindings.clear()
                    resetKeymap = true
                    capture = null
                    notice = text("keymap_reset")
                    refresh()
                },
            )
        )
        if (!::list.isInitialized) {
            list = SearchResultList(
                mainX,
                rowTop,
                mainWidth,
                infoY - rowTop,
                { items },
                font,
                { appliedUiScale }) {
                activate(it)
            }
        }
        list.active = true
        addRenderableWidget(list)
        footer(
            Component.translatable("gui.ok"),
            onPrimary = {
                applySettings()
                onClose()
            },
            onApply = ::applySettings,
        )
        refresh()
        setInitialFocus(list)
    }

    private fun select(category: Page) {
        page = category
        capture = null
        notice = null
        if (search.value.isNotEmpty()) search.value = ""
        else {
            refresh()
            list.reset()
        }
        setInitialFocus(list)
    }

    private fun text(id: String, vararg args: String) =
        Component.translatable("screen.databench.settings.$id", *args).string

    private fun settings(): List<Option> {
        fun toggle(key: String, checked: Boolean, change: () -> Unit) =
            Option(
                key,
                Component.translatable(if (checked) "options.on" else "options.off").string,
                if (checked) ActionIcon.CHECK else ActionIcon.MINIMIZE,
            ) { step ->
                if (step == 0 || (step > 0) != checked) change()
            }

        fun <T> choice(
            key: String,
            value: T,
            values: List<T>,
            label: (T) -> String = { it.toString() },
            change: (T) -> Unit,
        ): Option {
            val choices = if (value in values) values else values + value
            val selected = choices.indexOf(value)
            return Option(
                key,
                label(value),
                ActionIcon.CHEVRON_DOWN,
                choices.map(label),
                selected,
            ) {
                change(choices[Math.floorMod(selected + it, choices.size)])
            }
        }

        return listOf(
            Option("theme", text("theme.value"), ActionIcon.SETTINGS, change = null),
            toggle("notifications", showNotifications) { showNotifications = !showNotifications },
            toggle("show_names", layout.showStripeLabels) {
                layout = layout.copy(showStripeLabels = !layout.showStripeLabels)
            },
            choice(
                "navigation",
                layout.navigationBar,
                NavigationBarPosition.entries,
                {
                    text("navigation.${it.name.lowercase()}")
                },
            ) { layout = layout.copy(navigationBar = it) },
            choice("ui_scale", zoom, (5..20).map { it / 10f }, { "${(it * 100).roundToInt()}%" }) {
                zoom = it
            },
            Option("reset_layout", "", ActionIcon.REVERT) { step ->
                if (step == 0) {
                    resetLayout = true
                    layout = ToolWindowLayoutState()
                    notice = text("layout_reset")
                }
            },
            choice("editor.font_size", editor.fontSize, (7..18).toList()) {
                editor = editor.copy(fontSize = it)
            },
            choice("editor.tab_width", editor.tabWidth, (1..8).toList()) {
                editor = editor.copy(tabWidth = it)
            },
            choice(
                "editor.indentation",
                editor.indentationMode,
                IndentationMode.entries,
                {
                    text("editor.${it.name.lowercase()}")
                },
            ) { editor = editor.copy(indentationMode = it) },
            toggle("editor.line_numbers", editor.showLineNumbers) {
                editor = editor.copy(showLineNumbers = !editor.showLineNumbers)
            },
            toggle("editor.current_line", editor.highlightCurrentLine) {
                editor = editor.copy(highlightCurrentLine = !editor.highlightCurrentLine)
            },
            choice(
                "editor.whitespace",
                editor.whitespace,
                WhitespaceDisplay.entries,
                {
                    text("editor.whitespace.${it.name.lowercase()}")
                },
            ) { editor = editor.copy(whitespace = it) },
            toggle("editor.auto_pair", editor.autoPair) {
                editor = editor.copy(autoPair = !editor.autoPair)
            },
            toggle("editor.soft_wrap", editor.softWrap) {
                editor = editor.copy(softWrap = !editor.softWrap)
            },
            toggle("editor.inlay_hints", editor.showInlayHints) {
                editor = editor.copy(showInlayHints = !editor.showInlayHints)
            },
            toggle("editor.macro_hints", editor.showMacroHints) {
                editor = editor.copy(showMacroHints = !editor.showMacroHints)
            },
            toggle("editor.code_vision", editor.showCodeVision) {
                editor = editor.copy(showCodeVision = !editor.showCodeVision)
            },
            choice(
                "editor.completion_delay",
                editor.completionDelay,
                listOf(0, 100, 250, 500, 1000),
                {
                    if (it == 0) Component.translatable("options.off").string else "$it ms"
                },
            ) { editor = editor.copy(completionDelay = it) },
        )
    }

    private fun refresh() {
        val filter = query.trim()
        reset.visible = page == Page.KEYMAP && filter.isEmpty()
        val actions = viewModel.state.actionStates.values.map { state ->
            val shortcut = when {
                state.id in changedBindings -> changedBindings[state.id]?.displayName
                resetKeymap -> KeymapDefaults.bindings[state.id]?.displayName
                else -> state.shortcut
            }
            SearchResult(
                SearchResultKind.ACTION,
                state.action.label.toComponent().string,
                shortcut,
                actionId = state.id,
                icon = state.action.icon ?: ActionIcon.CODE,
            )
        }
        conflicts = actions.mapNotNull { it.subtitle }.groupingBy { it }.eachCount().filterValues {
            it > 1
        }.keys
        plugins = if (page == Page.PLUGINS || filter.isNotEmpty()) {
            preferences.entries.values.filter { plugin ->
                filter.isEmpty() ||
                        plugin.id.contains(filter, true) ||
                        plugin.dependencies.any { it.contains(filter, true) } ||
                        plugin.name.toComponent().string.contains(filter, true) ||
                        plugin.description.toComponent().string.contains(filter, true)
            }.associateBy { "plugin:${it.id}" }
        } else emptyMap()
        options = settings().associateBy { it.id }
        items = buildList {
            if (page == Page.APPEARANCE || page == Page.EDITOR || filter.isNotEmpty()) {
                options.values.filter { option ->
                    if (filter.isEmpty()) option.id.startsWith("editor.") == (page == Page.EDITOR)
                    else text(option.id).contains(filter, true) ||
                            option.value.contains(filter, true)
                }.forEach { option ->
                    add(
                        SearchResult(
                            SearchResultKind.ACTION,
                            option.id,
                            option.value,
                            enabled = option.change != null,
                            displayLabel = UiText.literal(text(option.id)),
                            icon = option.icon,
                        )
                    )
                }
            }
            plugins.forEach { (key, plugin) ->
                val status = pluginStatus(plugin.id)
                val icon = when (preferences.status(plugin.id)) {
                    Status.FAILED -> ActionIcon.ERROR
                    Status.ENABLED, Status.WILL_ENABLE -> ActionIcon.CHECK
                    Status.DISABLED, Status.WILL_DISABLE -> ActionIcon.MINIMIZE
                }
                add(
                    SearchResult(
                        SearchResultKind.ACTION,
                        key,
                        status,
                        enabled = plugin.failure == null,
                        displayLabel = plugin.name,
                        icon = icon,
                    )
                )
            }
            if (page == Page.KEYMAP || filter.isNotEmpty()) {
                actions.filter {
                    it.title.contains(filter, true) ||
                            it.actionId.toString().contains(filter, true) ||
                            it.subtitle.orEmpty().contains(filter, true)
                }.sortedBy { it.title }.forEach {
                    add(
                        it.copy(
                            icon = if (it.subtitle in conflicts) ActionIcon.WARNING else it.icon,
                            subtitle = it.subtitle ?: text("unassigned"),
                        )
                    )
                }
            }
        }
        val bottom = if (plugins.isNotEmpty()) pluginY else infoY
        list.place(mainX, rowTop, mainWidth, bottom - rowTop - SpacingTokens.M)
    }

    private fun choose(option: Option) {
        list.clampSelection()
        val entries = option.choices.mapIndexed { index, value ->
            PopupMenuItem(
                UiText.literal(value),
                icon = ActionIcon.CHECK.takeIf { index == option.selected },
                onSelected = {
                    option.change?.invoke(index - option.selected)
                    refresh()
                },
            )
        }
        val bounds = SettingsDropdown.fit(
            contentY,
            footerY,
            list.selectedTop,
            list.selectedBottom,
            entries.size,
        )
        val popup = PopupMenu(
            0,
            bounds.top,
            entries,
            font,
            maxHeight = bounds.height,
            maxWidth = mainWidth - SpacingTokens.L,
            uiScale = { appliedUiScale },
            initialSelection = option.selected,
            onAction = {},
            onDismiss = ::dismissPicker,
        )
        popup.x = mainX + mainWidth - popup.width - SpacingTokens.L
        list.active = false
        picker = addRenderableWidget(popup)
        setInitialFocus(popup)
    }

    private fun dismissPicker() {
        picker?.let(::removeWidget)
        picker = null
        list.active = true
        setInitialFocus(list)
    }

    private fun activate(item: SearchResult, delta: Int = 0) {
        capture = item.actionId
        notice = null
        if (capture == null) {
            if (!item.enabled) return
            val plugin = plugins[item.title]
            if (plugin != null) {
                if (delta != 0 && (delta > 0) == (plugin.id !in preferences.disabled)) return
                val related = preferences.toggle(plugin.id)
                if (related.isNotEmpty())
                    notice = text("plugins.related", related.joinToString {
                        it.name.toComponent().string
                    })
            } else {
                val option = options[item.title] ?: return
                if (delta == 0 && option.choices.isNotEmpty()) return choose(option)
                option.change?.invoke(delta)
            }
            refresh()
        } else {
            notice = text("press_for", item.title)
        }
    }

    private fun pluginStatus(id: String): String =
        when (preferences.status(id)) {
            Status.ENABLED -> Component.translatable("options.on").string
            Status.DISABLED -> Component.translatable("options.off").string
            Status.WILL_ENABLE -> text("plugins.enable")
            Status.WILL_DISABLE -> text("plugins.disable")
            Status.FAILED -> text("plugins.failed")
        }

    private fun drawPlugin(
        plugin: PluginInfo,
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
    ) {
        extractor.fill(mainX, pluginY, mainX + mainWidth, pluginY + 1, ColorTokens.BORDER)
        val left = mainX + SpacingTokens.M
        val available = mainWidth - SpacingTokens.XL
        val origin = text(if (plugin.bundled) "plugins.bundled" else "plugins.external")
        val metadata = "${plugin.id}   ${plugin.version}  ·  $origin"
        val description = plugin.description.toComponent()
        val dependencies = plugin.dependencies.takeIf { it.isNotEmpty() }?.let {
            val states = it.sorted().joinToString { id ->
                val label = preferences.entries[id]?.name?.toComponent()?.string ?: id
                "$label (${pluginStatus(id)})"
            }
            text("plugins.dependencies", states)
        }
        val y = pluginY + SpacingTokens.M
        label(extractor, metadata, left, y, available, ColorTokens.TEXT_PRIMARY)
        val lines = font.split(description, available).take(2)
        lines.forEachIndexed { i, line ->
            extractor.text(
                font,
                line,
                left,
                y + infoLineHeight * (i + 1),
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        val detail = plugin.failure ?: dependencies
        if (detail != null) {
            label(
                extractor,
                detail,
                left,
                y + infoLineHeight * 3,
                available,
                if (plugin.failure != null) ColorTokens.ERROR else ColorTokens.TEXT_SECONDARY,
            )
        }
        if (picker == null && mouseX in mainX..<mainX + mainWidth && mouseY in pluginY..<infoY) {
            val all = listOfNotNull(metadata, description.string, dependencies, plugin.failure)
            tooltip(extractor, Component.literal(all.joinToString("\n")), mouseX, mouseY)
        }
    }

    override fun extractPageBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPageBackground(extractor, mouseX, mouseY, partialTick)
        val edge = panelX + sidebar
        val top = panelY + HEADER + 1
        extractor.fill(panelX + 1, top, edge, footerY, ColorTokens.PANEL_SECONDARY)
        extractor.fill(edge, top, edge + 1, footerY, ColorTokens.BORDER)
        val caption = if (query.isBlank()) text("${page.id}.breadcrumb")
        else Component.translatable("screen.databench.search.results").string
        label(
            extractor,
            caption,
            mainX + SpacingTokens.M,
            contentY + SpacingTokens.M,
            mainWidth - SpacingTokens.M,
        )
        val selected = items.getOrNull(list.selectedIndex)
        selected?.takeIf { it.actionId == null }?.let { plugins[it.title] }?.let {
            drawPlugin(it, extractor, mouseX, mouseY)
        }
        val warning = conflicts.isNotEmpty() && (page == Page.KEYMAP || selected?.actionId != null)
        val status = when {
            capture != null -> notice ?: text("press")
            warning -> text("conflicts", conflicts.joinToString(", "))
            notice != null -> notice.orEmpty()
            selected?.title == "ui_scale" && kotlin.math.abs(appliedZoom - zoom) > 0.001f ->
                text("zoom_limit", (appliedZoom * 100).roundToInt().toString())

            selected?.actionId != null -> text("keymap_hint")
            selected?.enabled == true -> text("adjust")
            else -> ""
        }
        val color = when {
            capture != null -> ColorTokens.LINK
            warning -> ColorTokens.WARNING
            else -> ColorTokens.TEXT_SECONDARY
        }
        label(extractor, status, mainX + SpacingTokens.M, infoY, mainWidth - SpacingTokens.M, color)
        if (picker == null &&
            status.isNotEmpty() &&
            mouseX in mainX..<mainX + mainWidth &&
            mouseY in infoY..<footerY &&
            font.width(status) > mainWidth - SpacingTokens.M
        ) tooltip(extractor, Component.literal(status), mouseX, mouseY)
    }

    override fun pageMoved(mouseX: Double, mouseY: Double) {
        picker?.mouseMoved(mouseX, mouseY) ?: super.pageMoved(mouseX, mouseY)
    }

    override fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val popup = picker ?: return super.pageScrolled(mouseX, mouseY, scrollX, scrollY)
        if (popup.isMouseOver(mouseX, mouseY)) popup.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
        return true
    }

    override fun pageDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        picker?.mouseDragged(event, dragX, dragY) ?: super.pageDragged(event, dragX, dragY)

    override fun pageReleased(event: MouseButtonEvent): Boolean =
        picker?.mouseReleased(event) ?: super.pageReleased(event)

    override fun pageClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        picker?.let { popup ->
            if (popup.isMouseOver(event.x(), event.y())) popup.mouseClicked(event, doubleClick)
            else dismissPicker()
            return true
        }
        if (capture != null) {
            capture = null
            notice = null
        }
        val handled = super.pageClicked(event, doubleClick)
        picker?.let {
            isDragging = false
            setInitialFocus(it)
        }
        if (handled && event.x() >= panelX && event.x() < panelX + sidebar &&
            event.y() >= rowTop && event.y() < rowTop + Page.entries.size * SizeTokens.TREE_ROW
        ) setInitialFocus(list)
        return handled
    }

    override fun charTyped(event: CharacterEvent): Boolean =
        picker != null ||
                capture != null ||
                super.charTyped(event)

    override fun keyPressed(event: KeyEvent): Boolean {
        picker?.let {
            if (event.key() == GLFW.GLFW_KEY_TAB) dismissPicker() else it.keyPressed(event)
            return true
        }
        val action = capture
        if (action != null) {
            if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
                capture = null
                notice = null
                return true
            }
            if (MinecraftShortcutAdapter.isModifier(event.key())) return true
            val gesture = MinecraftShortcutAdapter.toGesture(event.key(), event.modifiers())
            if (gesture == null) {
                notice = text("unsupported")
                return true
            }
            changedBindings[action] = gesture
            capture = null
            notice = text("assigned", gesture.displayName)
            refresh()
            return true
        }
        val ctrl = event.modifiers() and GLFW.GLFW_MOD_CONTROL != 0
        if (ctrl && event.key() == GLFW.GLFW_KEY_TAB) {
            val delta = if (event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0) -1 else 1
            select(Page.entries[Math.floorMod(page.ordinal + delta, Page.entries.size)])
            return true
        }
        if (event.key() == GLFW.GLFW_KEY_ESCAPE && search.value.isNotEmpty()) {
            search.value = ""
            setInitialFocus(search)
            return true
        }
        if (ctrl && event.key() == GLFW.GLFW_KEY_F) {
            setInitialFocus(search)
            search.moveCursorToEnd(false)
            search.setHighlightPos(0)
            return true
        }
        if (search.isFocused &&
            (event.key() == GLFW.GLFW_KEY_ENTER ||
                    event.key() == GLFW.GLFW_KEY_KP_ENTER ||
                    event.key() == GLFW.GLFW_KEY_DOWN)
        ) {
            setInitialFocus(list)
            if (event.key() != GLFW.GLFW_KEY_DOWN) list.keyPressed(event)
            return true
        }
        if (list.isFocused) {
            if (event.key() == GLFW.GLFW_KEY_HOME || event.key() == GLFW.GLFW_KEY_END) {
                list.select(if (event.key() == GLFW.GLFW_KEY_HOME) 0 else items.lastIndex)
                return true
            }
            val current = items.getOrNull(list.selectedIndex)
            if (event.key() == GLFW.GLFW_KEY_SPACE && current != null) {
                activate(current)
                return true
            }
            if (current != null && current.actionId == null &&
                (event.key() == GLFW.GLFW_KEY_LEFT || event.key() == GLFW.GLFW_KEY_RIGHT)
            ) {
                activate(current, if (event.key() == GLFW.GLFW_KEY_LEFT) -1 else 1)
                return true
            }
            val id = current?.actionId
            if (id != null &&
                (event.key() == GLFW.GLFW_KEY_DELETE || event.key() == GLFW.GLFW_KEY_BACKSPACE)
            ) {
                changedBindings[id] =
                    if (event.key() == GLFW.GLFW_KEY_DELETE) null else KeymapDefaults.bindings[id]
                refresh()
                return true
            }
        }
        return super.keyPressed(event)
    }

    private fun applySettings() {
        if (resetLayout) viewModel.resetLayout()
        if (layout.showStripeLabels != viewModel.state.layout.showStripeLabels) {
            viewModel.dispatch(WorkbenchIntent.SetStripeLabels(layout.showStripeLabels))
        }
        if (layout.navigationBar != viewModel.state.layout.navigationBar) {
            viewModel.dispatch(WorkbenchIntent.SetNavigationBar(layout.navigationBar))
        }
        if (editor != viewModel.state.editor)
            viewModel.dispatch(WorkbenchIntent.UpdateEditorSettings(editor))
        if (zoom != viewModel.state.uiScale) viewModel.dispatch(WorkbenchIntent.SetUiScale(zoom))
        if (showNotifications != viewModel.state.showNotifications)
            viewModel.configureNotifications(showNotifications)
        if (resetKeymap) viewModel.resetAllKeymap()
        changedBindings.forEach { (action, binding) ->
            when {
                binding == KeymapDefaults.bindings[action] -> viewModel.resetKeymap(action)
                binding == null -> viewModel.clearKeymapBinding(action)
                else -> viewModel.setKeymapBinding(action, binding)
            }
        }
        if (preferences.disabled != viewModel.plugins.disabled) {
            viewModel.configurePlugins(preferences.disabled)
            preferences.sync()
        }
        resetLayout = false
        resetKeymap = false
        changedBindings.clear()
        capture = null
        notice = text("applied")
        refresh()
    }

}

internal data class SettingsDropdown(val top: Int, val height: Int) {

    companion object {

        fun fit(
            top: Int,
            bottom: Int,
            rowTop: Int,
            rowBottom: Int,
            choices: Int,
        ): SettingsDropdown {
            val above = rowTop - top
            val below = bottom - rowBottom
            val inset = SpacingTokens.S * 2
            val row = SizeTokens.TREE_ROW
            val visible = choices.coerceIn(1, 10)
            val upwards = below < visible * row + inset && above > below
            val available = if (upwards) above else below
            val count = ((available - inset) / row).coerceIn(1, visible)
            val height = count * row + inset
            return SettingsDropdown(if (upwards) rowTop - height else rowBottom, height)
        }
    }
}
