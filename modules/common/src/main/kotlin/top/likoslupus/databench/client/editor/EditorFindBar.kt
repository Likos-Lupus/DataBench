package top.likoslupus.databench.client.editor

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.PreeditEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.client.widget.HoverHint
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.client.widget.ellipsize
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.editor.EditorViewModel

class EditorFindBar(
    x: Int,
    y: Int,
    width: Int,
    private val viewModel: EditorViewModel,
    private val font: Font,
    private val onClose: () -> Unit,
    private val onChanged: () -> Unit,
    private val uiScale: () -> Float = { 1f },
) : AbstractWidget(x, y, width, ROW + PAD, Component.translatable("screen.databench.editor.find")) {

    private enum class Control(val key: String, val icon: ActionIcon? = null) {

        CASE("screen.databench.editor.caseSensitive"),
        WORD("screen.databench.editor.wholeWord"),
        PREVIOUS("action.databench.editor.findPrevious", ActionIcon.CHEVRON_UP),
        NEXT("action.databench.editor.findNext", ActionIcon.CHEVRON_DOWN),
        CLOSE("gui.close", ActionIcon.CLOSE),
        REPLACE("screen.databench.editor.replace"),
        ALL("screen.databench.editor.replaceAll"),

    }

    private val hint = HoverHint()
    private val query = field("screen.databench.editor.find.hint", viewModel.search.query) {
        send(EditorIntent.UpdateSearchQuery(it))
    }
    private val replacement =
        field("screen.databench.editor.replace.hint", viewModel.search.replacement) {
            send(EditorIntent.UpdateReplacement(it))
        }
    private var selected = query
    private var dragging = false

    private val replaceVisible get() = viewModel.search.replaceVisible

    private val narrow get() = width < 252

    private val step get() = if (narrow) 18 else ROW

    private val controlX get() = right - PAD - step * 5

    private val replaceX get() = right - PAD - if (narrow) 90 else 116

    private val counter: String
        get() {
            val search = viewModel.search
            if (search.query.isEmpty()) return ""
            return "${search.activeIndex + 1}/${search.matchCount}"
        }

    private val countWidth: Int
        get() = if (narrow || counter.isEmpty()) 0 else minOf(64, font.width(counter) + PAD * 2)

    val preferredHeight get() = if (replaceVisible) ROW * 2 + PAD else ROW + PAD

    init {
        query.setHighlightPos(0)
        syncSize()
    }

    private fun field(key: String, initial: String, changed: (String) -> Unit): IdeField {
        val label = Component.translatable(key)
        return IdeField(font, x, y, width, label, fieldHeight = FIELD).apply {
            placeholder = label
            setMaxLength(65536)
            value = initial
            setResponder(changed)
        }
    }

    fun syncSize() {
        setHeight(preferredHeight)
        if (!replaceVisible && selected === replacement) select(query)
        query.place(x + PAD, y + PAD, controlX - countWidth - x - PAD * 2)
        replacement.place(x + PAD, y + ROW + PAD, replaceX - x - PAD * 2)
        if (query.value != viewModel.search.query) query.value = viewModel.search.query
        if (replacement.value != viewModel.search.replacement)
            replacement.value = viewModel.search.replacement
    }

    private fun select(field: IdeField) {
        selected = field
        query.isFocused = isFocused && field === query
        replacement.isFocused = isFocused && field === replacement
    }

    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        select(selected)
    }

    private fun send(intent: EditorIntent) {
        viewModel.apply(intent)
        onChanged()
    }

    private fun left(button: Control) =
        when (button) {
            Control.REPLACE -> replaceX
            Control.ALL -> right - PAD - if (narrow) 34 else 46
            else -> controlX + button.ordinal * step
        }

    private fun buttonWidth(button: Control) =
        when (button) {
            Control.REPLACE -> left(Control.ALL) - replaceX - PAD
            Control.ALL -> right - PAD - left(Control.ALL)
            else -> step
        }

    private fun top(button: Control) =
        y + PAD + if (button >= Control.REPLACE) ROW else 0

    private fun controlAt(mx: Int, my: Int) =
        Control.entries.firstOrNull {
            (it < Control.REPLACE || replaceVisible) &&
                    mx in left(it)..<left(it) + buttonWidth(it) && my in top(it)..<top(it) + FIELD
        }

    private fun enabled(control: Control): Boolean =
        when (control) {
            Control.REPLACE, Control.ALL ->
                viewModel.search.matchCount > 0 && !viewModel.controller.readOnly

            Control.PREVIOUS, Control.NEXT -> viewModel.search.matchCount > 0
            else -> true
        }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.nextStratum()
        Surface.fill(extractor, x - 1, y + 1, width + 2, height + 2, SHADOW)
        Surface.fill(extractor, x, y, width, height, ColorTokens.PANEL)
        Surface.outline(extractor, x, y, width, height, ColorTokens.BORDER_STRONG)
        val search = viewModel.search
        query.invalid = search.query.isNotEmpty() && search.matchCount == 0
        query.extractRenderState(extractor, mouseX, mouseY, partialTick)
        if (replaceVisible) replacement.extractRenderState(extractor, mouseX, mouseY, partialTick)
        val textOffset = (FIELD - font.lineHeight) / 2
        if (countWidth > 0) {
            extractor.text(
                font,
                font.ellipsize(counter, countWidth - PAD),
                controlX - countWidth,
                y + PAD + textOffset,
                if (query.invalid) ColorTokens.ERROR else ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        val hovered = controlAt(mouseX, mouseY)
        Control.entries.forEach { control ->
            if (control >= Control.REPLACE && !replaceVisible) return@forEach
            val checked = (control == Control.CASE && search.caseSensitive) ||
                    (control == Control.WORD && search.wholeWord)
            val left = left(control)
            val top = top(control)
            val size = buttonWidth(control)
            val enabled = enabled(control)
            when {
                checked -> Surface.fill(extractor, left, top, size, FIELD, ColorTokens.SELECTION)
                hovered == control && enabled ->
                    Surface.fill(extractor, left, top, size, FIELD, ColorTokens.HOVER)
            }
            if (control >= Control.REPLACE) {
                Surface.outline(extractor, left, top, size, FIELD, ColorTokens.BORDER_STRONG)
            }
            if (control.icon != null) {
                val edge = SizeTokens.ICON_NORMAL
                IconRenderer.draw(
                    extractor,
                    control.icon,
                    left + (size - edge) / 2,
                    top + (FIELD - edge) / 2,
                    tint = if (enabled) -1 else ColorTokens.DISABLED_ICON,
                )
            } else {
                val label = when (control) {
                    Control.CASE -> "Aa"
                    Control.WORD -> "W"
                    else -> font.ellipsize(Component.translatable(control.key).string, size - PAD)
                }
                val color = if (enabled) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_DISABLED
                extractor.text(
                    font,
                    label,
                    left + (size - font.width(label)) / 2,
                    top + textOffset,
                    color,
                    false,
                )
            }
        }
        val tooltip = hovered?.let { Component.translatable(it.key).string }
            ?: counter.takeIf { narrow && query.isMouseOver(mouseX.toDouble(), mouseY.toDouble()) }
        hint.show(extractor, font, tooltip, mouseX, mouseY, uiScale())
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val previous = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        when (event.key()) {
            GLFW.GLFW_KEY_ESCAPE -> onClose()
            GLFW.GLFW_KEY_TAB ->
                if (replaceVisible)
                    select(if (selected === query) replacement else query)

            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_F3 -> when {
                selected === replacement && event.key() != GLFW.GLFW_KEY_F3 ->
                    send(EditorIntent.ReplaceCurrent)

                previous -> send(EditorIntent.FindPrevious)
                else -> send(EditorIntent.FindNext)
            }

            else -> return selected.keyPressed(event)
        }
        return true
    }

    override fun charTyped(event: CharacterEvent): Boolean =
        selected.charTyped(event)

    override fun preeditUpdated(event: PreeditEvent?): Boolean =
        selected.preeditUpdated(event)

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!isMouseOver(event.x(), event.y())) return false
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return true
        isFocused = true
        val control = controlAt(event.x().toInt(), event.y().toInt())
        if (control != null && !enabled(control)) return true
        when (control) {
            Control.CLOSE -> onClose()
            Control.PREVIOUS -> send(EditorIntent.FindPrevious)
            Control.NEXT -> send(EditorIntent.FindNext)
            Control.CASE -> send(EditorIntent.ToggleCaseSensitive)
            Control.WORD -> send(EditorIntent.ToggleWholeWord)
            Control.REPLACE -> send(EditorIntent.ReplaceCurrent)
            Control.ALL -> send(EditorIntent.ReplaceAll)
            null -> {
                val field = if (replaceVisible && event.y() >= y + ROW) replacement else query
                if (field.isMouseOver(event.x(), event.y())) {
                    select(field)
                    dragging = field.mouseClicked(event, doubleClick)
                }
            }
        }
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        dragging && selected.mouseDragged(event, dragX, dragY)

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (!dragging) return false
        dragging = false
        return selected.mouseReleased(event)
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        selected.updateNarration(output)
    }

    private companion object {

        const val PAD = SpacingTokens.S
        const val FIELD = 20
        const val ROW = FIELD + PAD
        const val SHADOW = 0x40000000

    }

}
