package top.likoslupus.databench.client.widget

import com.mojang.blaze3d.platform.cursor.CursorTypes
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.CommandSuggestions
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.PreeditEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.CommandWikiLink
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.ToolWindowId
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

internal data class ConsoleLink(
    val target: CommandWikiLink,
    val left: Int,
    val right: Int,
    val bottom: Int,
)

enum class ConsoleControl(val icon: ActionIcon, val key: String) {

    CLEAR(ActionIcon.DELETE, "console.databench.clear"),
    END(ActionIcon.SCROLL_END, "console.databench.end"),
    WRAP(ActionIcon.SOFT_WRAP, "console.databench.wrap"),
    FIND(ActionIcon.SEARCH, "console.databench.find"),
    HISTORY(ActionIcon.RECENT, "console.databench.history"),
    MORE(ActionIcon.MORE, "console.databench.more");

    companion object {

        val toolbar = entries.filterNot { it == MORE }

    }

}

internal class ConsoleToolWindow(
    private val screen: Screen,
    private val font: Font,
    private val model: WorkbenchViewModel,
    private val scale: () -> Float,
    private val showMenu: (Int, Int, List<PopupMenuItem>, String?) -> Unit,
    private val openWiki: (CommandWikiLink) -> Unit,
) : AbstractWidget(0, 0, 1, 1, Component.translatable("action.databench.console")) {

    private val minecraft = Minecraft.getInstance()
    private val session = model.console
    private val output = ConsoleOutput(font, session)
    private val input = field("console.databench.hint")
    private val search = field("console.databench.query")
    private val suggestions = CommandSuggestions(
        minecraft,
        screen,
        input,
        font,
        true,
        false,
        1,
        8,
        true,
        ColorTokens.PANEL,
    )
    private val linkHint = HoverHint()
    private val suggestionWheel = WheelSteps()
    private var composing = false
    private var finding = false
    private var outputFocused = false

    private val field get() = if (finding) search else input

    private val prompt get() = y + height - 23

    private val button get() = x + width - 26

    private val lift get() = screen.height - 12 - prompt

    init {
        input.value = session.input
        input.setResponder {
            session.input = it
            output.resetSelection()
            suggestions.setAllowSuggestions(input.isFocused && it.isNotBlank())
            suggestions.updateCommandInfo()
        }
        search.setResponder { output.find(it) }
    }

    private fun field(key: String) =
        EditBox(font, 0, 0, 1, font.lineHeight, Component.translatable(key)).apply {
            isBordered = false
            setTextShadow(false)
            setTextColor(ColorTokens.CODE)
            setMaxLength(1024)
        }

    fun place(rect: WorkbenchRect) {
        if (x == rect.x && y == rect.y && width == rect.width && height == rect.height) return
        x = rect.x
        y = rect.y
        setWidth(rect.width)
        setHeight(rect.height)
        for (box in listOf(input, search)) {
            box.x = x + 24
            box.y = prompt + (24 - font.lineHeight) / 2
            box.setWidth((button - box.x - 4).coerceAtLeast(1))
            box.cursorPosition = box.cursorPosition
        }
        output.place(WorkbenchRect(x, y, width, (prompt - y).coerceAtLeast(0)))
        if (minecraft.connection != null) suggestions.updateCommandInfo()
    }

    fun active(control: ConsoleControl) =
        when (control) {
            ConsoleControl.WRAP -> output.wrap
            ConsoleControl.FIND -> finding
            else -> false
        }

    fun perform(control: ConsoleControl) {
        when (control) {
            ConsoleControl.CLEAR -> {
                session.clearOutput()
                output.resetSelection()
                output.end()
            }

            ConsoleControl.HISTORY -> {
                val items = session.history.mapIndexed { index, command ->
                    PopupMenuItem(
                        UiText.literal("/$command"),
                        icon = ActionIcon.CONSOLE,
                        onSelected = {
                            if (finding) perform(ConsoleControl.FIND)
                            recall(session.recall(index))
                        },
                    )
                }.ifEmpty {
                    listOf(PopupMenuItem(UiText("console.databench.no_history"), enabled = false))
                }
                showMenu(x + 8, prompt, items, Component.translatable(control.key).string)
            }

            ConsoleControl.MORE -> {
                val items = ConsoleControl.toolbar.reversed().map { action ->
                    PopupMenuItem(
                        UiText(action.key),
                        icon = if (active(action)) ActionIcon.CHECK else action.icon,
                        onSelected = { perform(action) },
                    )
                }
                showMenu(button, y, items, null)
            }

            ConsoleControl.END -> output.end()
            ConsoleControl.WRAP -> output.toggleWrap()
            ConsoleControl.FIND -> {
                outputFocused = false
                finding = !finding
                output.resetSelection()
                suggestions.hide()
                output.find(if (finding) search.value else "")
                setFocused(true)
                if (finding) {
                    search.moveCursorToEnd(false)
                    search.setHighlightPos(0)
                }
            }
        }
    }

    private fun recall(value: String) {
        input.value = value
        input.moveCursorToEnd(false)
        suggestions.hide()
        outputFocused = false
    }

    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        input.isFocused = focused && !finding
        search.isFocused = focused && finding
        if (!focused) {
            composing = false
            outputFocused = false
            suggestions.setAllowSuggestions(false)
            suggestions.hide()
            output.release()
        }
    }

    private fun submit() {
        if (composing) return
        if (finding) {
            output.find(search.value, 1)
            return
        }
        val connection = minecraft.connection ?: return
        if (model.state.workspace !is WorkspaceUiState.Ready ||
            !model.state.layout.isVisible(ToolWindowId.CONSOLE)
        )
            return
        if (session.submit(connection::sendCommand)) {
            input.value = ""
            suggestions.hide()
        }
        output.end()
    }

    private fun linkAt(mx: Int, my: Int): ConsoleLink? {
        if (my < prompt) return output.commandAt(mx, my)
        if (finding || my !in input.y..input.y + font.lineHeight || mx !in input.x..<button ||
            font.width(input.value) > input.width
        ) return null
        for (link in CommandWikiLink.inCommand(input.value)) {
            val left = input.getScreenX(link.range.start)
            val right = input.getScreenX(link.range.end)
            if (mx in left..<right)
                return ConsoleLink(link, left, right, input.y + font.lineHeight + 1)
        }
        return null
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        outputFocused = false
        return field.charTyped(event)
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean {
        composing = event != null
        return field.preeditUpdated(event)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (composing) return true
        val key = event.key()
        val ctrl = event.modifiers() and (GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_SUPER) != 0
        val alt = event.modifiers() and GLFW.GLFW_MOD_ALT != 0
        val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        when {
            key == GLFW.GLFW_KEY_ESCAPE -> when {
                finding -> perform(ConsoleControl.FIND)
                suggestions.isVisible -> suggestions.hide()
                else -> return false
            }

            ctrl && alt && key == GLFW.GLFW_KEY_E -> perform(ConsoleControl.HISTORY)
            ctrl && !alt && key == GLFW.GLFW_KEY_L -> perform(ConsoleControl.CLEAR)
            ctrl && outputFocused && key == GLFW.GLFW_KEY_A -> output.selectAll()
            ctrl && key == GLFW.GLFW_KEY_F -> if (!finding) perform(ConsoleControl.FIND)
            ctrl &&
                    key == GLFW.GLFW_KEY_C &&
                    output.selected().isNotEmpty() &&
                    field.highlighted.isEmpty() ->
                minecraft.keyboardHandler.clipboard = output.selected()

            key == GLFW.GLFW_KEY_PAGE_UP -> output.page(-1)
            key == GLFW.GLFW_KEY_PAGE_DOWN -> output.page(1)
            ctrl && key == GLFW.GLFW_KEY_END -> output.end()
            finding && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) ->
                output.find(search.value, if (shift) -1 else 1)

            finding -> return search.keyPressed(event)
            ctrl && key == GLFW.GLFW_KEY_B -> CommandWikiLink.inCommand(input.value).firstOrNull {
                input.cursorPosition in it.range.start..it.range.end
            }?.let(openWiki)

            key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER -> submit()
            suggestions.keyPressed(event) -> return true
            key == GLFW.GLFW_KEY_TAB || ctrl && key == GLFW.GLFW_KEY_SPACE ->
                suggestions.showSuggestions(true)

            key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN -> {
                recall(session.history(if (key == GLFW.GLFW_KEY_UP) -1 else 1))
            }

            else -> return input.keyPressed(event)
        }
        return true
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!isMouseOver(event.x(), event.y())) return false
        val mx = event.x().toInt()
        val my = event.y().toInt()
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT && my < prompt) {
            output.lineAt(my)?.let {
                minecraft.keyboardHandler.clipboard = output.selected().ifEmpty { it }
            }
            return true
        }
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false
        if (event.modifiers() and (GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_SUPER) != 0) {
            linkAt(mx, my)?.let {
                openWiki(it.target)
                return true
            }
        }
        setFocused(true)
        outputFocused = my < prompt
        if (my < prompt) {
            suggestions.hide()
            field.setHighlightPos(field.cursorPosition)
            output.click(mx, my, doubleClick)
        } else if (mx >= button) {
            submit()
        } else {
            output.resetSelection()
            field.onClick(event, doubleClick)
        }
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double) =
        output.drag(event.x().toInt(), event.y().toInt()) || field.mouseDragged(event, dragX, dragY)

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        output.release()
        return field.mouseReleased(event)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        output.scroll(scrollX, scrollY, minecraft.hasShiftDown())
        return true
    }

    fun clickSuggestion(event: MouseButtonEvent) =
        input.isFocused && suggestions.isVisible &&
                suggestions.mouseClicked(
                    MouseButtonEvent(event.x(), event.y() + lift, event.buttonInfo())
                )

    fun scrollSuggestions(mx: Double, my: Double, dy: Double): Boolean {
        if (!input.isFocused ||
            !suggestions.isVisible ||
            mx < x ||
            mx >= x + width ||
            my !in prompt - 100.0..prompt.toDouble()
        )
            return false
        val steps = suggestionWheel.take(dy)
        val key = if (steps > 0) GLFW.GLFW_KEY_UP else GLFW.GLFW_KEY_DOWN
        repeat(kotlin.math.abs(steps).coerceAtMost(8)) {
            suggestions.keyPressed(KeyEvent(key, 0, 0))
        }
        return true
    }

    fun renderSuggestions(g: GuiGraphicsExtractor, mx: Int, my: Int) {
        if (!input.isFocused || composing || input.value.isEmpty() && !suggestions.isVisible) return
        g.nextStratum()
        val pose = g.pose()
        pose.pushMatrix()
        try {
            pose.translate(0f, -lift.toFloat())
            suggestions.extractRenderState(g, mx, my + lift)
        } finally {
            pose.popMatrix()
        }
    }

    override fun extractWidgetRenderState(
        g: GuiGraphicsExtractor,
        mx: Int,
        my: Int,
        partialTick: Float,
    ) {
        g.fill(x, y, x + width, y + height, ColorTokens.EDITOR)
        output.render(g, mx, my)
        g.fill(x, prompt, x + width, y + height, ColorTokens.PANEL_SECONDARY)
        g.fill(
            x,
            prompt,
            x + width,
            prompt + 1,
            if (isFocused) ColorTokens.FOCUS else ColorTokens.BORDER_STRONG,
        )
        if (finding) IconRenderer.draw(g, ActionIcon.SEARCH, x + 4, prompt + 4)
        else g.text(font, ">", x + 10, input.y, ColorTokens.SYNTAX_COMMAND, false)
        if (field.value.isEmpty()) {
            g.text(
                font,
                font.ellipsize(field.message.string, field.width - 4),
                field.x + 2,
                field.y,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        if (finding)
            search.setTextColor(if (output.noMatch) ColorTokens.ERROR else ColorTokens.CODE)
        field.extractRenderState(g, mx, my, partialTick)
        val link = if (minecraft.hasControlDown()) linkAt(mx, my) else null
        if (link != null) {
            g.requestCursor(CursorTypes.POINTING_HAND)
            g.fill(link.left, link.bottom - 1, link.right, link.bottom, ColorTokens.LINK)
        }
        val hint = link?.let {
            Component.translatable("editor.databench.command_wiki", "/" + it.target.name).string
        }
        linkHint.show(g, font, hint, mx, my, scale())
        if (mx in button..<x + width && my in prompt..<y + height) {
            g.fill(button, prompt + 1, x + width, y + height, ColorTokens.HOVER)
            val key = if (finding) "console.databench.next" else "console.databench.submit"
            g.setTooltipForNextFrame(
                font,
                Component.translatable(key),
                (mx * scale()).toInt(),
                (my * scale()).toInt(),
            )
        }
        IconRenderer.draw(
            g,
            if (finding) ActionIcon.CHEVRON_DOWN else ActionIcon.RUN,
            button + 5,
            prompt + 4,
        )
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) =
        field.updateNarration(output)

}
