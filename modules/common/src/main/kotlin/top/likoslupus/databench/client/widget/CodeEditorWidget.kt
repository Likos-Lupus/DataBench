package top.likoslupus.databench.client.widget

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
import top.likoslupus.databench.client.input.ImeBridge
import top.likoslupus.databench.client.input.MinecraftKeyAdapter
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.theme.TextRole
import top.likoslupus.databench.client.theme.Typography
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.editor.InsertKind
import top.likoslupus.databench.core.editor.mutatesDocument
import top.likoslupus.databench.presentation.editor.EditorSession
import kotlin.math.abs

class CodeEditorWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val session: EditorSession,
    private val font: Font,
    private val onFocusRequested: () -> Unit = {},
    private val onContextMenu: (Int, Int) -> Unit = { _, _ -> },
    var readOnly: Boolean = false,
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.editor")
) {

    private val metrics = FontMetricsCache(font)
    private val keyAdapter = MinecraftKeyAdapter(session.controller)
    private val ime = ImeBridge(session.controller)

    val isImeComposing: Boolean
        get() = ime.isActive

    private var dragging = false
    private var dragAnchor = 0
    private var lastClickTime = 0L
    private var lastClickLine = -1
    private var lastClickX = 0.0
    private var lastClickY = 0.0
    private var clickCount = 0

    private val lineHeight: Int get() = Typography.lineHeight(TextRole.CODE, metrics.lineHeight)
    private val contentTop: Int get() = y + 4
    private val contentBottom: Int get() = y + height - 4
    private val textLeft: Int get() = x + gutterWidth() + 4
    private val textRight: Int get() = x + width - 4

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val snapshot = session.controller.snapshot()
        val text = snapshot.text
        val index = session.controller.lineIndex()
        session.controller.pageSize = visibleLineCount()
        val selection = session.controller.selection.normalizedRange()
        val caret = session.controller.selection.caret
        val visibleLines = visibleLineCount()
        val maxScrollLine = (index.lineCount - visibleLines).coerceAtLeast(0)
        session.scrollLine = session.scrollLine.coerceIn(0, maxScrollLine)

        extractor.fill(x, y, x + width, y + height, BACKGROUND)
        extractor.fill(x, y, x + width, contentTop, TOP_BAR)

        val prefixCache = HashMap<Int, IntArray>()
        fun prefix(line: Int): IntArray = prefixCache.getOrPut(line) {
            metrics.prefixWidths(index.lineText(text, line))
        }

        val currentLine = index.lineOf(caret)
        drawGutter(
            extractor,
            index,
            visibleLines,
            currentLine
        )
        drawContent(
            extractor,
            text,
            index,
            selection.start,
            selection.end,
            caret,
            currentLine,
            visibleLines,
            ::prefix
        )
        extractor.enableScissor(
            textLeft,
            contentTop,
            textRight,
            contentBottom
        )
        drawCaretAndPreedit(
            extractor,
            text,
            index,
            caret,
            currentLine,
            ::prefix,
            mouseX,
            mouseY,
            partialTick
        )
        extractor.disableScissor()
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val command = keyAdapter.commandFor(event) ?: return false
        if (readOnly && command.mutatesDocument) return false
        val handled = session.controller.dispatch(command)
        if (handled) {
            ensureCaretVisible()
            metrics.clearTextWidths()
        }
        return handled
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (readOnly) return false
        val text = TextBoundaries.fromCodePoint(event.codepoint())
            ?: return false

        session.controller.insertText(
            text,
            if (ime.isActive) InsertKind.IME else InsertKind.TYPING,
        )
        ensureCaretVisible()
        metrics.clearTextWidths()
        return true
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean {
        if (readOnly) {
            ime.clear()
            return false
        }
        ime.update(event, font, lineHeight)
        return true
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            setFocused(true)
            onFocusRequested()
            onContextMenu(event.x().toInt(), event.y().toInt())
            return true
        }

        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        setFocused(true)
        onFocusRequested()
        val index = session.controller.lineIndex()
        val offset = offsetAt(
            event.x(),
            event.y(),
            index
        )
        val now = System.currentTimeMillis()
        val line = index.lineOf(offset)
        val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        val sameSpot = now - lastClickTime < MULTI_CLICK_MILLIS
                && line == lastClickLine
                && abs(event.x() - lastClickX) < 4.0
                && abs(event.y() - lastClickY) < 4.0
        clickCount = if (sameSpot) clickCount + 1 else 1

        when {
            clickCount >= 3 -> session.controller.selectLineAt(offset)
            clickCount == 2 -> session.controller.selectWordAt(offset)
            shift -> session.controller.setSelection(session.controller.selection.anchor, offset)
            else -> session.controller.setCaret(offset)
        }

        lastClickTime = now
        lastClickLine = line
        lastClickX = event.x()
        lastClickY = event.y()
        dragging = true
        dragAnchor = session.controller.selection.anchor
        ensureCaretVisible()
        return true
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double
    ): Boolean {
        if (!dragging)
            return false

        val index = session.controller.lineIndex()
        session.controller.setSelection(
            dragAnchor,
            offsetAt(
                event.x(),
                event.y(),
                index
            )
        )
        ensureCaretVisible()
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        if (dragging) {
            dragging = false
            true
        } else {
            false
        }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val index = session.controller.lineIndex()
        val visibleLines = visibleLineCount()
        val maxScrollLine = (index.lineCount - visibleLines).coerceAtLeast(0)
        session.scrollLine = (session.scrollLine - scrollY.toInt() * SCROLL_LINES)
                .coerceIn(0, maxScrollLine)
        session.scrollX = (session.scrollX - scrollX.toInt() * SCROLL_PIXELS).coerceAtLeast(0)
        return true
    }

    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        if (!focused) {
            ime.clear()
        }
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        val index = session.controller.lineIndex()
        val selection = session.controller.selection
        val line = index.lineOf(selection.caret) + 1
        val column = index.columnOf(selection.caret) + 1
        output.add(
            NarratedElementType.HINT,
            Component.literal("Line $line, column $column"),
        )
    }

    private fun drawGutter(
        extractor: GuiGraphicsExtractor,
        index: LineIndex,
        visibleLines: Int,
        currentLine: Int,
    ) {
        val gutter = gutterWidth()
        extractor.fill(
            x,
            contentTop,
            x + gutter,
            contentBottom,
            GUTTER_BACKGROUND
        )
        extractor.fill(
            x + gutter - 1,
            contentTop,
            x + gutter,
            contentBottom,
            BORDER
        )

        val lastVisible = (session.scrollLine + visibleLines).coerceAtMost(index.lineCount)
        extractor.enableScissor(
            x,
            contentTop,
            x + gutter - 1,
            contentBottom
        )
        for (line in session.scrollLine until lastVisible) {
            val top = lineTop(line)
            val number = (line + 1).toString()
            val numberWidth = metrics.width(number)
            val color = if (line == currentLine) CURRENT_LINE_NUMBER else LINE_NUMBER
            extractor.text(
                font,
                number,
                x + gutter - 4 - numberWidth,
                top + 1,
                color
            )
        }
        extractor.disableScissor()
    }

    private fun drawContent(
        extractor: GuiGraphicsExtractor,
        text: String,
        index: LineIndex,
        selectionStart: Int,
        selectionEnd: Int,
        caret: Int,
        currentLine: Int,
        visibleLines: Int,
        prefix: (Int) -> IntArray,
    ) {
        val lastVisible = (session.scrollLine + visibleLines).coerceAtMost(index.lineCount)
        extractor.enableScissor(
            textLeft,
            contentTop,
            textRight,
            contentBottom
        )

        for (line in session.scrollLine until lastVisible) {
            val top = lineTop(line)
            val lineStart = index.lineStart(line)
            val lineEnd = index.lineEndIncludingEol(line)
            val contentEnd = index.lineContentEnd(line)
            val lineText = index.lineText(text, line)
            val widths = prefix(line)

            if (line == currentLine) {
                extractor.fill(
                    textLeft,
                    top,
                    textRight,
                    top + lineHeight,
                    CURRENT_LINE
                )
            }

            if (selectionStart < lineEnd && selectionEnd > lineStart) {
                val selectedStart = maxOf(selectionStart, lineStart) - lineStart
                val selectedEnd = minOf(selectionEnd, lineEnd) - lineStart
                val startX = textLeft +
                        widths[selectedStart.coerceIn(0, lineText.length)] -
                        session.scrollX
                val endX = textLeft +
                        widths[selectedEnd.coerceIn(0, lineText.length)] -
                        session.scrollX
                val clippedStart = maxOf(
                    textLeft,
                    minOf(textRight, startX)
                )
                val clippedEnd = maxOf(
                    textLeft,
                    minOf(
                        textRight,
                        maxOf(endX, startX + 1)
                    )
                )
                if (clippedStart < clippedEnd) {
                    extractor.fill(
                        clippedStart,
                        top,
                        clippedEnd,
                        top + lineHeight,
                        SELECTION
                    )
                }
            }

            extractor.text(
                font,
                lineText,
                textLeft - session.scrollX,
                top + 1,
                TEXT_COLOR,
            )
        }
        extractor.disableScissor()
    }

    private fun drawCaretAndPreedit(
        extractor: GuiGraphicsExtractor,
        text: String,
        index: LineIndex,
        caret: Int,
        currentLine: Int,
        prefix: (Int) -> IntArray,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        if (!isFocused) return

        val lineText = index.lineText(text, currentLine)
        val column = index.columnOf(caret)
        val widths = prefix(currentLine)
        val caretX = (textLeft + widths[column.coerceIn(0, lineText.length)] - session.scrollX)
                .coerceIn(textLeft, textRight)
        val top = lineTop(currentLine)

        if ((System.currentTimeMillis() / CARET_BLINK_MILLIS) % 2L == 0L) {
            extractor.fill(
                caretX,
                top,
                caretX + 1,
                top + lineHeight,
                CARET
            )
        }

        val overlay = ime.overlay ?: return
        overlay.updateInputPosition(
            caretX,
            top
        )
        overlay.extractRenderState(
            extractor,
            mouseX,
            mouseY,
            partialTick
        )
    }

    private fun ensureCaretVisible() {
        val text = session.controller.snapshot().text
        val index = session.controller.lineIndex()
        val caret = session.controller.selection.caret
        val line = index.lineOf(caret)
        val visibleLines = visibleLineCount()
        val maxScrollLine = (index.lineCount - visibleLines).coerceAtLeast(0)
        session.scrollLine = when {
            line < session.scrollLine -> line
            line >= session.scrollLine + visibleLines -> line - visibleLines + 1
            else -> session.scrollLine
        }.coerceIn(0, maxScrollLine)

        val lineText = index.lineText(text, line)
        val widths = metrics.prefixWidths(lineText)
        val column = index.columnOf(caret).coerceIn(0, lineText.length)
        val caretX = widths[column]
        val viewWidth = (textRight - textLeft).coerceAtLeast(1)
        session.scrollX = when {
            caretX < session.scrollX -> caretX
            caretX > session.scrollX + viewWidth -> caretX - viewWidth
            else -> session.scrollX
        }.coerceAtLeast(0)
    }

    private fun offsetAt(
        mouseX: Double,
        mouseY: Double,
        index: LineIndex
    ): Int {
        val line = (session.scrollLine + ((mouseY - contentTop) / lineHeight).toInt())
                .coerceIn(0, index.lineCount - 1)
        val text = session.controller.snapshot().text
        val lineText = index.lineText(text, line)
        val x = (mouseX - textLeft + session.scrollX).toInt().coerceAtLeast(0)
        val column = metrics.offsetAt(lineText, x)
        return index.offsetOf(line, column)
    }

    private fun visibleLineCount(): Int =
        ((contentBottom - contentTop) / lineHeight).coerceAtLeast(1)

    private fun lineTop(line: Int): Int =
        contentTop + (line - session.scrollLine) * lineHeight

    private fun gutterWidth(): Int {
        val lineCount = session.controller.lineIndex().lineCount
        val digits = maxOf(3, lineCount.toString().length)
        return metrics.width("0") * digits + 10
    }

    companion object {

        private const val SCROLL_LINES = 3
        private const val SCROLL_PIXELS = 12
        private const val MULTI_CLICK_MILLIS = 400L
        private const val CARET_BLINK_MILLIS = 500L
        private const val BACKGROUND = DataBenchTheme.EDITOR_BACKGROUND
        private const val TOP_BAR = DataBenchTheme.PANEL
        private const val GUTTER_BACKGROUND = DataBenchTheme.GUTTER
        private const val CURRENT_LINE = ColorTokens.CURRENT_LINE_OVERLAY
        private const val SELECTION = DataBenchTheme.TEXT_SELECTION
        private const val BORDER = DataBenchTheme.BORDER
        private const val TEXT_COLOR = DataBenchTheme.TEXT
        private const val LINE_NUMBER = DataBenchTheme.TEXT_MUTED
        private const val CURRENT_LINE_NUMBER = DataBenchTheme.TEXT
        private const val CARET = DataBenchTheme.CARET

    }

}
