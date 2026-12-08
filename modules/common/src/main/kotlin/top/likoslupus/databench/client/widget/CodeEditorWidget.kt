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
import top.likoslupus.databench.client.editor.EditorGeometry
import top.likoslupus.databench.client.editor.EditorRenderer
import top.likoslupus.databench.client.input.ImeBridge
import top.likoslupus.databench.client.input.MinecraftKeyAdapter
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.editor.EditorCommand.ClearSecondaryCarets
import top.likoslupus.databench.core.editor.InsertKind
import top.likoslupus.databench.core.editor.mutatesDocument
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.editor.EditorLayoutPort
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.keymap.KeyGesture
import kotlin.math.abs

class CodeEditorWidget(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val viewModel: EditorViewModel,
    private val font: Font,
    private val onFocusRequested: () -> Unit = {},
    private val onContextMenu: (Int, Int) -> Unit = { _, _ -> },
    private val onChanged: () -> Unit = {},
    private val editorActionFor: (KeyGesture) -> ActionId? = { null },
    private val onAction: (ActionId) -> Unit = {},
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.editor")
) {

    private val metrics = FontMetricsCache(font)
    private val renderer = EditorRenderer(font, metrics)
    private val keyAdapter = MinecraftKeyAdapter(viewModel.controller)
    private val ime = ImeBridge(viewModel.controller)

    private var geometry: EditorGeometry? = null
    private var dragging = false
    private var dragAnchor = 0
    private var lastClickTime = 0L
    private var lastClickLine = -1
    private var lastClickX = 0.0
    private var lastClickY = 0.0
    private var clickCount = 0
    private var lastCaretKey: Long = -1L
    private var lastStroke: top.likoslupus.databench.presentation.keymap.KeyStroke? = null
    private var lastStrokeTime = 0L

    val isImeComposing: Boolean
        get() = ime.isActive

    init {
        viewModel.layoutPort = object : EditorLayoutPort {
            override fun visualX(offset: Int): Int =
                renderer.visualX(
                    viewModel.state(),
                    offset,
                    viewModel.controller.lineIndex(),
                )

            override fun offsetAtVisualX(line: Int, x: Int): Int =
                renderer.offsetAtVisualX(
                    viewModel.state(),
                    line,
                    x,
                    viewModel.controller.lineIndex(),
                )
        }
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        var state = viewModel.state()
        viewModel.controller.pageSize = visibleRowCount()
        val cachedIndex = viewModel.controller.lineIndex()
        if (state.scrollLine > renderer.maximumScrollLine(cachedIndex)) {
            viewModel.scrollLine = renderer.maximumScrollLine(cachedIndex)
            state = viewModel.state()
        }
        val caretKey = state.documentVersion * 31 +
                state.selections.primary.caret * 17 +
                state.selections.selections.size
        if (isFocused && caretKey != lastCaretKey) {
            lastCaretKey = caretKey
            ensureCaretVisible(state)
            state = viewModel.state()
        }

        geometry = renderer.render(
            extractor,
            x,
            y,
            width,
            height,
            state,
            viewModel,
            focused = isFocused,
            caretVisible = (System.currentTimeMillis() / CARET_BLINK_MILLIS) % 2L == 0L ||
                    ime.isActive,
            mouseX = mouseX,
            mouseY = mouseY,
        )

        val overlay = ime.overlay
        if (overlay != null && isFocused) {
            val primary = state.selections.primary.caret
            val index = viewModel.controller.lineIndex()
            val line = index.lineOf(primary)
            val column = primary - index.lineStart(line)
            val row = geometry?.rowFor(line)
            if (row != null) {
                val caretX = (geometry!!.textLeft + row.layout.xOf(column) - state.scrollX)
                        .coerceIn(geometry!!.textLeft, geometry!!.textRight - 1)
                overlay.updateInputPosition(caretX, row.top)
                overlay.extractRenderState(extractor, mouseX, mouseY, partialTick)
            }
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        viewModel.controller.readOnly = viewModel.documentSession.readOnly
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (ime.isActive) {
                ime.clear()
                return true
            }

            if (viewModel.controller.selections.selections.size > 1) {
                viewModel.execute(ClearSecondaryCarets)
                afterInput()
                return true
            }

            return false
        }

        val command = keyAdapter.commandFor(event)
        if (command != null) {
            if (viewModel.controller.readOnly && command.mutatesDocument)
                return false

            val handled = viewModel.execute(command)
            if (handled)
                afterInput()
            return handled
        }

        val stroke = MinecraftShortcutAdapter.strokeFor(event.key(), event.modifiers())
        if (stroke != null) {
            val now = System.currentTimeMillis()
            val double = lastStroke == stroke && now - lastStrokeTime in 50..350
            lastStroke = stroke
            lastStrokeTime = now
            val gesture: KeyGesture = if (double) KeyGesture.DoubleChord(stroke) else KeyGesture.Chord(
                stroke
            )
            val action = editorActionFor(gesture)
            if (action != null) {
                onAction(action)
                return true
            }
        }

        return false
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        viewModel.controller.readOnly = viewModel.documentSession.readOnly
        if (viewModel.documentSession.readOnly)
            return false

        val text = TextBoundaries.fromCodePoint(event.codepoint())
            ?: return false

        viewModel.insertText(
            text,
            if (ime.isActive) InsertKind.IME else InsertKind.TYPING,
        )
        afterInput()
        return true
    }

    override fun preeditUpdated(event: PreeditEvent?): Boolean =
        when {
            viewModel.documentSession.readOnly -> {
                ime.clear()
                false
            }

            else -> {
                ime.update(event, font, renderer.lineHeight)
                true
            }
        }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            setFocused(true)
            onFocusRequested()
            onContextMenu(event.x().toInt(), event.y().toInt())
            return true
        }

        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false
        }

        setFocused(true)
        onFocusRequested()
        val currentGeometry = geometry
        val clickX = event.x().toInt()
        val clickY = event.y().toInt()

        val marker = currentGeometry?.foldMarkers?.firstOrNull { it.contains(clickX, clickY) }
        if (marker != null) {
            viewModel.apply(EditorIntent.ToggleFold(marker.regionId))
            onChanged()
            return true
        }

        val index = viewModel.controller.lineIndex()
        val offset = currentGeometry?.offsetAt(event.x().toInt(), event.y().toInt())
            ?: return false
        val now = System.currentTimeMillis()
        val line = index.lineOf(offset)
        val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        val sameSpot = now - lastClickTime < MULTI_CLICK_MILLIS &&
                line == lastClickLine &&
                abs(event.x() - lastClickX) < 4.0 &&
                abs(event.y() - lastClickY) < 4.0
        clickCount = if (sameSpot) clickCount + 1 else 1

        when {
            clickCount >= 3 -> viewModel.apply(EditorIntent.SelectLineAt(offset))
            clickCount == 2 -> viewModel.apply(EditorIntent.SelectWordAt(offset))
            shift -> viewModel.controller.setSelection(
                viewModel.controller.selection.anchor,
                offset,
            )

            else -> viewModel.apply(EditorIntent.SetCaret(offset))
        }

        lastClickTime = now
        lastClickLine = line
        lastClickX = event.x()
        lastClickY = event.y()
        dragging = true
        dragAnchor = viewModel.controller.selection.anchor
        ensureCaretVisible(viewModel.state())
        onChanged()
        return true
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        if (!dragging) return false
        val currentGeometry = geometry ?: return false
        viewModel.controller.setSelection(
            dragAnchor,
            currentGeometry.offsetAt(event.x().toInt(), event.y().toInt()),
        )
        ensureCaretVisible(viewModel.state())
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        if (dragging) {
            dragging = false
            onChanged()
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
        val state = viewModel.state()
        val maximum = renderer.maximumScrollLine(viewModel.controller.lineIndex())
        viewModel.apply(
            EditorIntent.SetScroll(
                line = (state.scrollLine - scrollY.toInt() * SCROLL_LINES)
                        .coerceIn(0, maximum),
                x = (state.scrollX - scrollX.toInt() * SCROLL_PIXELS).coerceAtLeast(0),
            )
        )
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
        val state = viewModel.state()
        output.add(
            NarratedElementType.HINT,
            Component.literal(
                "Line ${state.primaryLine + 1}, column ${state.primaryColumn + 1}, " +
                        "${state.selectionCount} caret(s)"
            ),
        )
    }

    fun ensurePrimaryCaretVisible() {
        ensureCaretVisible(viewModel.state())
    }

    fun cancelIme() {
        ime.clear()
    }

    fun toggleFoldAtCaret(): Boolean =
        viewModel.toggleFoldAtCaret()

    private fun afterInput() {
        ensureCaretVisible(viewModel.state())
        onChanged()
    }

    private fun ensureCaretVisible(state: top.likoslupus.databench.presentation.editor.EditorViewState) {
        val index = viewModel.controller.lineIndex()
        val caret = state.selections.primary.caret
        val line = index.lineOf(caret)
        val maximumRows = visibleRowCount()
        val currentScroll = viewModel.scrollLine
        if (line < currentScroll) {
            viewModel.scrollLine = line
        } else {
            val visibleLines = visibleLinesFrom(currentScroll, maximumRows, state)
            val first = visibleLines.firstOrNull() ?: line
            val last = visibleLines.lastOrNull() ?: line
            if (line > last) {
                viewModel.scrollLine = if (line >= index.lineCount - maximumRows) {
                    (index.lineCount - maximumRows).coerceAtLeast(0)
                } else {
                    line
                }
            } else if (line < first) {
                viewModel.scrollLine = line
            }
        }

        val layout = renderer.layoutFor(state, line, index)
        val column = (caret - index.lineStart(line)).coerceIn(0, layout.logical.length)
        val caretX = layout.xOf(column)
        val viewWidth = (width - 24).coerceAtLeast(1)
        viewModel.scrollX = when {
            caretX < state.scrollX -> caretX
            caretX > state.scrollX + viewWidth -> caretX - viewWidth
            else -> state.scrollX
        }.coerceAtLeast(0)
    }

    private fun visibleLinesFrom(
        from: Int,
        maximumRows: Int,
        state: top.likoslupus.databench.presentation.editor.EditorViewState,
    ): List<Int> {
        val index = viewModel.controller.lineIndex()
        val hidden = state.folding.regions
                .filter { it.id in state.folding.collapsed }
                .sortedBy { it.startLine }
        val lines = ArrayList<Int>(maximumRows)
        var line = from.coerceIn(0, (index.lineCount - 1).coerceAtLeast(0))
        while (line < index.lineCount && lines.size < maximumRows) {
            val region = hidden.firstOrNull { line > it.startLine && line <= it.endLine }
            if (region != null) {
                line = region.endLine + 1
                continue
            }
            lines += line
            line++
        }
        return lines
    }

    private fun visibleRowCount(): Int =
        ((height - 8).coerceAtLeast(1) / renderer.lineHeight).coerceAtLeast(1)

    private companion object {

        private const val SCROLL_LINES = 3
        private const val SCROLL_PIXELS = 12
        private const val MULTI_CLICK_MILLIS = 400L
        private const val CARET_BLINK_MILLIS = 500L

    }

}
