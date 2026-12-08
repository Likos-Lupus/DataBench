package top.likoslupus.databench.client.editor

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
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.core.document.TextBoundaries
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
) : AbstractWidget(
    x,
    y,
    width,
    if (viewModel.search.replaceVisible) HEIGHT_REPLACE else HEIGHT_FIND,
    Component.translatable("screen.databench.editor.find")
) {

    private enum class Field {

        QUERY,
        REPLACE,

    }

    private var field = Field.QUERY
    private var queryCaret = viewModel.search.query.length
    private var replacementCaret = viewModel.search.replacement.length
    private var dragField: Field? = null

    val preferredHeight: Int
        get() = if (viewModel.search.replaceVisible) HEIGHT_REPLACE else HEIGHT_FIND

    fun syncSize() {
        setHeight(preferredHeight)
        if (field == Field.REPLACE && !viewModel.search.replaceVisible) {
            field = Field.QUERY
        }
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val search = viewModel.search
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        extractor.outline(x, y, width, height, ColorTokens.BORDER)

        val queryRect = queryRect()
        drawField(
            extractor,
            queryRect,
            search.query,
            queryCaret,
            Component.translatable("screen.databench.editor.find.hint").string,
            field == Field.QUERY,
        )
        drawCount(extractor, search.matchCount, search.activeIndex)

        val close = closeRect()
        drawClose(extractor, close)
        val previous = previousRect()
        val next = nextRect()
        drawArrow(extractor, previous, up = true)
        drawArrow(extractor, next, up = false)
        val case = caseRect()
        val word = wordRect()
        drawToggle(extractor, case, "Aa", search.caseSensitive)
        drawToggle(extractor, word, "W", search.wholeWord)

        if (search.replaceVisible) {
            val replaceRect = replaceRect()
            drawField(
                extractor,
                replaceRect,
                search.replacement,
                replacementCaret,
                Component.translatable("screen.databench.editor.replace.hint").string,
                field == Field.REPLACE,
            )
            drawButton(
                extractor,
                replaceCurrentRect(),
                Component.translatable("screen.databench.editor.replace").string
            )
            drawButton(
                extractor,
                replaceAllRect(),
                Component.translatable("screen.databench.editor.replaceAll").string
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.key()) {
            GLFW.GLFW_KEY_ESCAPE -> {
                onClose()
                return true
            }

            GLFW.GLFW_KEY_ENTER,
            GLFW.GLFW_KEY_KP_ENTER -> {
                viewModel.apply(
                    when {
                        field == Field.REPLACE && viewModel.search.replaceVisible ->
                            EditorIntent.ReplaceCurrent

                        event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0 ->
                            EditorIntent.FindPrevious

                        else -> EditorIntent.FindNext
                    }
                )
                onChanged()
                return true
            }

            GLFW.GLFW_KEY_F3 -> {
                viewModel.apply(
                    when {
                        event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0 -> EditorIntent.FindPrevious
                        else -> EditorIntent.FindNext
                    }
                )
                onChanged()
                return true
            }

            GLFW.GLFW_KEY_TAB -> {
                if (viewModel.search.replaceVisible) {
                    field = when (field) {
                        Field.QUERY -> Field.REPLACE
                        else -> Field.QUERY
                    }
                }
                return true
            }

            GLFW.GLFW_KEY_BACKSPACE -> {
                editActive(-1, delete = true)
                return true
            }

            GLFW.GLFW_KEY_DELETE -> {
                editActive(1, delete = true)
                return true
            }

            GLFW.GLFW_KEY_LEFT -> {
                moveCaret(-1)
                return true
            }

            GLFW.GLFW_KEY_RIGHT -> {
                moveCaret(1)
                return true
            }

            GLFW.GLFW_KEY_HOME -> {
                setCaret(if (field == Field.QUERY) 0 else 0)
                return true
            }

            GLFW.GLFW_KEY_END -> {
                val text = activeText()
                setCaret(text.length)
                return true
            }
        }

        return false
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        val text = TextBoundaries.fromCodePoint(event.codepoint())
            ?: return false
        insertActive(text)
        return true
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        isFocused = true
        val mx = event.x().toInt()
        val my = event.y().toInt()

        if (closeRect().contains(mx, my)) {
            onClose()
            return true
        }

        if (previousRect().contains(mx, my)) {
            viewModel.apply(EditorIntent.FindPrevious)
            onChanged()
            return true
        }

        if (nextRect().contains(mx, my)) {
            viewModel.apply(EditorIntent.FindNext)
            onChanged()
            return true
        }

        if (caseRect().contains(mx, my)) {
            viewModel.apply(EditorIntent.ToggleCaseSensitive)
            onChanged()
            return true
        }

        if (wordRect().contains(mx, my)) {
            viewModel.apply(EditorIntent.ToggleWholeWord)
            onChanged()
            return true
        }

        if (viewModel.search.replaceVisible) {
            if (replaceCurrentRect().contains(mx, my)) {
                viewModel.apply(EditorIntent.ReplaceCurrent)
                onChanged()
                return true
            }

            if (replaceAllRect().contains(mx, my)) {
                viewModel.apply(EditorIntent.ReplaceAll)
                onChanged()
                return true
            }

            if (replaceRect().contains(mx, my)) {
                field = Field.REPLACE
                replacementCaret = caretFromX(
                    viewModel.search.replacement,
                    mx - replaceRect().x - PADDING,
                )
                dragField = Field.REPLACE
                return true
            }
        }

        if (queryRect().contains(mx, my)) {
            field = Field.QUERY
            queryCaret = caretFromX(viewModel.search.query, mx - queryRect().x - PADDING)
            dragField = Field.QUERY
            return true
        }

        return false
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        when (dragField) {
            Field.QUERY -> queryCaret = caretFromX(
                viewModel.search.query,
                event.x().toInt() - queryRect().x - PADDING,
            )

            Field.REPLACE -> replacementCaret = caretFromX(
                viewModel.search.replacement,
                event.x().toInt() - replaceRect().x - PADDING,
            )

            null -> return false
        }

        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(
            NarratedElementType.TITLE,
            Component.translatable("screen.databench.editor.find"),
        )
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        val wasDragging = dragField != null
        dragField = null
        return wasDragging
    }

    private fun activeText(): String =
        when (field) {
            Field.QUERY -> viewModel.search.query
            else -> viewModel.search.replacement
        }

    private fun activeCaret(): Int =
        when (field) {
            Field.QUERY -> queryCaret
            else -> replacementCaret
        }

    private fun setCaret(value: Int) {
        val safe = value.coerceIn(0, activeText().length)
        when (field) {
            Field.QUERY -> queryCaret = safe
            else -> replacementCaret = safe
        }
    }

    private fun insertActive(text: String) {
        val current = activeText()
        val caret = activeCaret()
        val next = current.substring(0, caret) + text + current.substring(caret)
        if (field == Field.QUERY) {
            queryCaret = caret + text.length
            viewModel.apply(EditorIntent.UpdateSearchQuery(next))
        } else {
            replacementCaret = caret + text.length
            viewModel.apply(EditorIntent.UpdateReplacement(next))
        }
        onChanged()
    }

    private fun editActive(direction: Int, delete: Boolean) {
        val current = activeText()
        val caret = activeCaret()
        val target: Int
        val replacement: String
        if (delete) {
            if (direction < 0) {
                if (caret <= 0)
                    return

                target = TextBoundaries.previousCodePoint(current, caret)
                replacement = current.removeRange(target, caret)
                when (field) {
                    Field.QUERY -> queryCaret = target
                    else -> replacementCaret = target
                }
            } else {
                if (caret >= current.length)
                    return

                val end = TextBoundaries.nextCodePoint(current, caret)
                replacement = current.removeRange(caret, end)
            }
        } else {
            return
        }

        viewModel.apply(
            when (field) {
                Field.QUERY -> EditorIntent.UpdateSearchQuery(replacement)
                else -> EditorIntent.UpdateReplacement(replacement)
            }
        )
        onChanged()
    }

    private fun moveCaret(direction: Int) {
        val text = activeText()
        setCaret(
            when {
                direction < 0 -> TextBoundaries.previousCodePoint(text, activeCaret())
                else -> TextBoundaries.nextCodePoint(text, activeCaret())
            }
        )
    }

    private fun drawField(
        extractor: GuiGraphicsExtractor,
        rect: Rect,
        text: String,
        caret: Int,
        hint: String,
        active: Boolean,
    ) {
        extractor.fill(
            rect.x, rect.y,
            rect.x + rect.w, rect.y + rect.h,
            ColorTokens.BACKGROUND
        )
        if (active) extractor.outline(
            rect.x, rect.y,
            rect.w, rect.h,
            ColorTokens.FOCUS
        )
        val content = text.ifEmpty { hint }
        val color = if (text.isEmpty()) ColorTokens.TEXT_DISABLED else ColorTokens.TEXT_PRIMARY
        val clipped = font.plainSubstrByWidth(content, rect.w - PADDING * 2)
        extractor.text(
            font,
            clipped,
            rect.x + PADDING, rect.y + (rect.h - font.lineHeight) / 2,
            color
        )
        if (active) {
            val prefix = text.substring(0, caret.coerceIn(0, text.length))
            val caretX = rect.x + PADDING + font.width(prefix)
            extractor.fill(
                caretX.coerceAtMost(rect.x + rect.w - 2), rect.y + 3,
                caretX.coerceAtMost(rect.x + rect.w - 2) + 1, rect.y + rect.h - 3,
                ColorTokens.CARET,
            )
        }
    }

    private fun drawCount(
        extractor: GuiGraphicsExtractor,
        count: Int,
        active: Int
    ) {
        if (count <= 0)
            return

        val label = "${active + 1}/$count"
        val rect = countRect()
        extractor.text(
            font,
            label,
            rect.x + rect.w - font.width(label), y + 8,
            ColorTokens.TEXT_SECONDARY,
        )
    }

    private fun drawClose(extractor: GuiGraphicsExtractor, rect: Rect) {
        val centerX = rect.x + rect.w / 2
        val centerY = rect.y + rect.h / 2
        extractor.fill(
            centerX - 3, centerY - 3,
            centerX - 2, centerY - 2,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX + 2, centerY - 3,
            centerX + 3, centerY - 2,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX - 1, centerY - 1,
            centerX, centerY,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX - 2, centerY,
            centerX - 1, centerY + 1,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX + 1, centerY,
            centerX + 2, centerY + 1,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX - 3, centerY + 2,
            centerX - 2, centerY + 3,
            ColorTokens.TEXT_SECONDARY
        )
        extractor.fill(
            centerX + 2, centerY + 2,
            centerX + 3, centerY + 3,
            ColorTokens.TEXT_SECONDARY
        )
    }

    private fun drawArrow(
        extractor: GuiGraphicsExtractor,
        rect: Rect,
        up: Boolean
    ) {
        val centerX = rect.x + rect.w / 2
        val centerY = rect.y + rect.h / 2
        for (row in 0..2) {
            val width = (3 - row) * 2 + 1
            val top = if (up) centerY - 3 + row else centerY + 3 - row
            extractor.fill(
                centerX - width / 2,
                top,
                centerX + width / 2 + 1,
                top + 1,
                ColorTokens.TEXT_SECONDARY
            )
        }
    }

    private fun drawToggle(
        extractor: GuiGraphicsExtractor,
        rect: Rect,
        label: String,
        active: Boolean,
    ) {
        if (active) {
            extractor.fill(
                rect.x, rect.y,
                rect.x + rect.w, rect.y + rect.h,
                ColorTokens.SELECTION
            )
        }
        extractor.text(
            font,
            label,
            rect.x + (rect.w - font.width(label)) / 2,
            rect.y + (rect.h - font.lineHeight) / 2,
            if (active) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
        )
    }

    private fun drawButton(extractor: GuiGraphicsExtractor, rect: Rect, label: String) {
        extractor.fill(
            rect.x, rect.y,
            rect.x + rect.w, rect.y + rect.h,
            ColorTokens.HOVER
        )
        extractor.outline(
            rect.x, rect.y,
            rect.w, rect.h,
            ColorTokens.BORDER
        )
        extractor.text(
            font,
            font.plainSubstrByWidth(label, rect.w - 4),
            rect.x + 2, rect.y + (rect.h - font.lineHeight) / 2,
            ColorTokens.TEXT_PRIMARY,
        )
    }

    private fun caretFromX(text: String, x: Int): Int {
        if (text.isEmpty() || x <= 0)
            return 0

        var index = 0
        while (index < text.length) {
            val next = TextBoundaries.nextCodePoint(text, index)
            val width = font.width(text.substring(index, next))
            if (x < width / 2)
                return index

            index = next
        }

        return text.length
    }

    private fun queryRect(): Rect =
        Rect(
            x + 6, y + 4,
            (width - 142).coerceAtLeast(60), FIELD_HEIGHT
        )

    private fun replaceRect(): Rect =
        Rect(
            x + 6, y + HEIGHT_REPLACE - FIELD_HEIGHT - 4,
            (width - 138).coerceAtLeast(60), FIELD_HEIGHT
        )

    private fun countRect(): Rect =
        Rect(
            x + width - 138, y + 4,
            32, FIELD_HEIGHT
        )

    private fun previousRect(): Rect =
        Rect(
            x + width - 104, y + 4,
            16, FIELD_HEIGHT
        )

    private fun nextRect(): Rect =
        Rect(
            x + width - 86, y + 4,
            16, FIELD_HEIGHT
        )

    private fun caseRect(): Rect =
        Rect(
            x + width - 68, y + 4,
            18, FIELD_HEIGHT
        )

    private fun wordRect(): Rect =
        Rect(
            x + width - 48, y + 4,
            18, FIELD_HEIGHT
        )

    private fun closeRect(): Rect =
        Rect(
            x + width - 26, y + 4,
            18, FIELD_HEIGHT
        )

    private fun replaceCurrentRect(): Rect =
        Rect(
            x + width - 126, y + HEIGHT_REPLACE - FIELD_HEIGHT - 4,
            70, FIELD_HEIGHT
        )

    private fun replaceAllRect(): Rect =
        Rect(
            x + width - 52, y + HEIGHT_REPLACE - FIELD_HEIGHT - 4,
            44, FIELD_HEIGHT
        )

    private data class Rect(
        val x: Int, val y: Int,
        val w: Int, val h: Int
    ) {

        fun contains(mouseX: Int, mouseY: Int): Boolean =
            mouseX in x until x + w && mouseY in y until y + h

    }

    private companion object {

        const val HEIGHT_FIND = 24
        const val HEIGHT_REPLACE = 46
        const val FIELD_HEIGHT = 16
        const val PADDING = 4

    }

}
