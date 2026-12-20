package top.likoslupus.databench.client.widget

import com.mojang.blaze3d.platform.cursor.CursorTypes
import net.minecraft.client.Minecraft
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
import top.likoslupus.databench.client.editor.*
import top.likoslupus.databench.client.input.ImeBridge
import top.likoslupus.databench.client.input.MinecraftKeyAdapter
import top.likoslupus.databench.client.input.MinecraftShortcutAdapter
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.Surface
import top.likoslupus.databench.core.document.Selection
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.editor.EditorCommand.ClearSecondaryCarets
import top.likoslupus.databench.core.editor.InsertKind
import top.likoslupus.databench.core.editor.mutatesDocument
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.editor.*
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.workbench.WorkbenchIntelligence
import kotlin.math.abs
import kotlin.math.roundToInt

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
    private val intelligence: WorkbenchIntelligence? = null,
    private val onNavigate: (EditorTarget) -> Unit = {},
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
    private var hoveredMarker: EditorNavigationMarker? = null
    private var hoveredSince = 0L
    private var clickedLink: EditorTarget? = null
    private var clickedPoint: Pair<Int, Int>? = null
    private val scrollDrag = ScrollDrag()
    private val verticalWheel = WheelSteps()
    private val horizontalWheel = WheelSteps()
    private var rectangleX: Int? = null
    private var rectangleY = 0

    private val scale: Float get() = viewModel.settings.fontSize.toFloat() / font.lineHeight

    private val viewWidth get() = (width / scale).toInt().coerceAtLeast(1)

    private val viewHeight get() = (height / scale).toInt().coerceAtLeast(1)

    private fun localX(global: Double): Int =
        ((global - x) / scale).toInt()

    private fun localY(global: Double): Int =
        ((global - y) / scale).toInt()

    private fun viewport(state: EditorViewState = viewModel.state()) =
        renderer.viewport(state, viewModel.controller.lineIndex(), viewWidth)

    private var dragging = false
    private var dragAnchor = 0
    private var lastClickTime = 0L
    private var lastClickLine = -1
    private var lastClickX = 0.0
    private var lastClickY = 0.0
    private var clickCount = 0
    private var lastCaretKey: Long = -1L
    private var blinkStart = 0L
    private var lastStroke: top.likoslupus.databench.presentation.keymap.KeyStroke? = null
    private var lastStrokeTime = 0L

    val isImeComposing: Boolean
        get() = ime.isActive

    init {
        viewModel.layoutPort = object : EditorLayoutPort {
            override fun visualX(offset: Int): Int =
                viewport().xOf(offset)

            override fun moveVertically(offset: Int, rows: Int, x: Int, clamp: Boolean): Int {
                val visual = viewport()
                val target = visual.step(visual.at(offset), rows, clamp) ?: return offset
                return visual.offset(target, x)
            }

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
        val visual = viewport(state)
        val first = visual.clampTop(
            visual.position(state.scrollLine, state.scrollSegment),
            visibleRowCount()
        )
        if (state.scrollLine != first.line ||
            state.scrollSegment != first.segment ||
            state.settings.softWrap && state.scrollX != 0
        ) {
            viewModel.scrollLine = first.line
            viewModel.scrollSegment = first.segment
            if (state.settings.softWrap) viewModel.scrollX = 0
            state = viewModel.state()
        }
        val caretKey = state.documentVersion * 31 +
                state.selections.primary.caret * 17 +
                state.selections.selections.size +
                viewWidth.toLong() * 1009 +
                viewHeight.toLong() * 547
        if (isFocused && caretKey != lastCaretKey) {
            lastCaretKey = caretKey
            blinkStart = System.currentTimeMillis()
            ensureCaretVisible(state)
            state = viewModel.state()
        }

        val pose = extractor.pose()
        extractor.enableScissor(x, y, x + width, y + height)
        pose.pushMatrix()
        pose.translate(x.toFloat(), y.toFloat())
        pose.scale(scale, scale)
        var hovered: EditorNavigationMarker? = null
        try {
            val mx = localX(mouseX.toDouble())
            val my = localY(mouseY.toDouble())
            val client = Minecraft.getInstance()
            val hovering = !ime.isActive && isMouseOver(mouseX.toDouble(), mouseY.toDouble())
            val control = hovering && client.hasControlDown()
            val blinkPhase = (System.currentTimeMillis() - blinkStart) / CARET_BLINK_MILLIS
            val data = renderer.render(
                extractor,
                0,
                0,
                viewWidth,
                viewHeight,
                state,
                viewModel,
                focused = isFocused,
                caretVisible = blinkPhase % 2L == 0L || ime.isActive,
                mouseX = mx,
                mouseY = my,
                control = control,
            )
            geometry = data
            if (hovering) {
                val marker = data.navigationAt(mx, my, control)
                if (marker != null) {
                    if (marker.link != null) extractor.requestCursor(CursorTypes.POINTING_HAND)
                    if (control && marker.link != null && marker !in data.navigation) {
                        extractor.fill(
                            marker.left,
                            marker.bottom - 1,
                            marker.right,
                            marker.bottom,
                            ColorTokens.LINK,
                        )
                    }
                    hovered = marker
                } else if (mx in data.textLeft..<data.textRight &&
                    my in data.contentTop..<data.contentBottom
                ) {
                    extractor.requestCursor(CursorTypes.IBEAM)
                }
            }
            val overlay = ime.overlay
            if (overlay != null && isFocused) {
                val primary = state.selections.primary.caret
                val row = data.rowForOffset(primary)
                if (row != null) {
                    overlay.updateInputPosition(
                        data.xFor(primary)
                                .coerceIn(data.textLeft, data.textRight - 1), row.top
                    )
                    overlay.extractRenderState(extractor, mx, my, partialTick)
                }
            }
        } finally {
            pose.popMatrix()
            extractor.disableScissor()
        }
        if (hovered != hoveredMarker) {
            hoveredMarker = hovered
            hoveredSince = System.nanoTime()
        }
    }

    internal fun drawNavigationHint(g: GuiGraphicsExtractor, pageWidth: Int, pageHeight: Int) {
        val marker = hoveredMarker ?: return
        if (System.nanoTime() - hoveredSince < 350_000_000L ||
            pageWidth < 96 ||
            pageHeight < 60
        )
            return
        val link = marker.destination(Minecraft.getInstance().hasShiftDown())
        val title = when (link) {
            is CommandWikiLink ->
                Component.translatable("editor.databench.command_wiki", "/" + link.name).string

            is EditorLink ->
                Component.translatable(
                    "editor.databench." + link.action.name.lowercase(),
                    link.label
                ).string

            null ->
                marker.macro?.let {
                    Component.translatable("editor.databench.macro_parameters", it).string
                } ?: return
        }
        val path = when (link) {
            is CommandWikiLink ->
                link.uri(Minecraft.getInstance().languageManager.selected).toString()

            is EditorLink ->
                link.definitionPath?.takeIf { link.action == EditorNavigation.DEFINITION }

            null -> null
        }
        val maxWidth = minOf(380, pageWidth - 24)
        val lines = font.split(Component.literal(title), maxWidth).take(2)
        val detail = path?.let { font.split(Component.literal(it), maxWidth).take(3) }.orEmpty()
        val w = ((lines + detail).maxOfOrNull { font.width(it) } ?: return) + 16
        val h = (lines.size + detail.size) * 13 + 10
        val left = (x + (marker.left * scale).roundToInt()).coerceIn(4, pageWidth - w - 4)
        val below = y + (marker.bottom * scale).roundToInt() + 3
        val above = y + (marker.top * scale).roundToInt() - h - 3
        val top = if (below + h <= pageHeight - 4) below else above.coerceAtLeast(4)
        g.nextStratum()
        Surface.fill(g, left, top, w, h, ColorTokens.PANEL)
        Surface.outline(g, left, top, w, h, ColorTokens.BORDER_STRONG)
        lines.forEachIndexed { i, line ->
            g.text(font, line, left + 8, top + 7 + i * 13, ColorTokens.TEXT_PRIMARY, false)
        }
        detail.forEachIndexed { i, line ->
            g.text(
                font,
                line,
                left + 8,
                top + 7 + (lines.size + i) * 13,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        viewModel.controller.readOnly = viewModel.documentSession.readOnly
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) {
            if (ime.isActive) {
                ime.clear()
                return true
            }

            if (intelligence?.cancelSnippet(viewModel) == true) return true

            if (viewModel.controller.selections.selections.size > 1) {
                viewModel.execute(ClearSecondaryCarets)
                afterInput()
                return true
            }

            return false
        }

        val chord = GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_ALT or GLFW.GLFW_MOD_SUPER
        if (event.key() == GLFW.GLFW_KEY_TAB &&
            !ime.isActive &&
            event.modifiers() and chord == 0 &&
            intelligence?.moveSnippet(
                viewModel,
                event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
            ) == true
        ) {
            afterInput()
            return true
        }

        val stroke = MinecraftShortcutAdapter.strokeFor(event.key(), event.modifiers())
        if (stroke != null) {
            val now = System.currentTimeMillis()
            val double = lastStroke == stroke && now - lastStrokeTime in 50..350
            lastStroke = stroke
            lastStrokeTime = now
            val gesture: KeyGesture =
                if (double) KeyGesture.DoubleChord(stroke) else KeyGesture.Chord(stroke)
            val action = editorActionFor(gesture) ?: if (double)
                editorActionFor(KeyGesture.Chord(stroke))
            else null
            if (action != null) {
                onAction(action)
                return true
            }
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

    fun navigationPoint(anchor: EditorLink?): Pair<Int, Int> =
        if (anchor != null && anchor === clickedLink) clickedPoint ?: caretPoint() else caretPoint()

    fun caretPoint(): Pair<Int, Int> {
        val data = geometry ?: return x to y
        val offset = viewModel.controller.selection.caret
        val row = data.rowForOffset(offset)
        val left = data.xFor(offset).coerceIn(data.textLeft, data.textRight - 1)
        val top = (row?.top ?: data.contentTop) + data.lineHeight
        return x + (left * scale).roundToInt() to y + (top * scale).roundToInt()
    }

    fun offsetAt(mouseX: Int, mouseY: Int): Int? {
        val data = geometry ?: return null
        val mx = localX(mouseX.toDouble())
        val my = localY(mouseY.toDouble())
        data.problems.firstOrNull { it.contains(mx, my) }?.let { return it.offset }
        if (Minecraft.getInstance().hasControlDown() && data.textMarkerAt(mx, my) != null)
            return null
        if (mx !in data.textLeft..<data.textRight || my !in data.contentTop..<data.contentBottom) {
            return null
        }
        val row = data.rowAtY(my) ?: return null
        if (my >= row.top + data.lineHeight || mx - data.textLeft + data.scrollX > row.width)
            return null
        return data.offsetAt(mx, my)
    }

    fun revealCaret() =
        ensurePrimaryCaretVisible()

    private fun scrollTrack() =
        renderer.track(
            0,
            0,
            viewWidth,
            viewHeight,
            viewModel.state(),
            viewModel.controller.lineIndex(),
        )

    private fun scrollToRow(row: Int) {
        val state = viewModel.state()
        val visual = viewport(state)
        val top = visual.clampTop(visual.fromRow(row), visibleRowCount())
        viewModel.apply(EditorIntent.SetScroll(top.line, state.scrollX))
        viewModel.scrollSegment = top.segment
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!isMouseOver(event.x(), event.y())) return false
        intelligence?.cancelSnippet(viewModel)
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            setFocused(true)
            onFocusRequested()
            offsetAt(event.x().toInt(), event.y().toInt())?.let { offset ->
                val range = viewModel.controller.selection.normalizedRange()
                if (range.isEmpty || offset !in range.start..range.end) {
                    viewModel.controller.setSelection(offset, offset)
                    onChanged()
                }
            }
            onContextMenu(event.x().toInt(), event.y().toInt())
            return true
        }

        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false
        }

        setFocused(true)
        onFocusRequested()
        val currentGeometry = geometry
        val clickX = localX(event.x())
        val clickY = localY(event.y())
        currentGeometry?.problems?.firstOrNull { it.contains(clickX, clickY) }?.let {
            viewModel.setCaret(it.offset)
            afterInput()
            return true
        }

        if (scrollDrag.start(scrollTrack(), clickX, clickY, ::scrollToRow)) return true
        if (!ime.isActive &&
            currentGeometry != null &&
            currentGeometry.documentVersion == viewModel.documentVersion
        ) {
            val control = event.modifiers() and (GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_SUPER) != 0
            val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
            val marker = currentGeometry.navigationAt(clickX, clickY, control)
            val target = marker?.destination(shift)
            if (target != null &&
                (target is CommandWikiLink ||
                        currentGeometry.analysis === viewModel.state().analysis)
            ) {
                clickCount = 0
                dragging = false
                if (marker !in currentGeometry.navigation) {
                    viewModel.setCaret(
                        currentGeometry.offsetAt(clickX, clickY)
                                .coerceIn(target.range.start, target.range.end)
                    )
                    onChanged()
                }
                clickedLink = target
                clickedPoint =
                    x + (marker.left * scale).roundToInt() to
                            y + (marker.bottom * scale).roundToInt()
                onNavigate(target)
                return true
            }
        }
        val marker = currentGeometry?.foldMarkers?.firstOrNull { it.contains(clickX, clickY) }
        if (marker != null) {
            viewModel.apply(EditorIntent.ToggleFold(marker.regionId))
            onChanged()
            return true
        }

        val index = viewModel.controller.lineIndex()
        val offset = currentGeometry?.offsetAt(clickX, clickY)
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
            clickX < currentGeometry.gutterRight || clickCount >= 3 ->
                viewModel.apply(EditorIntent.SelectLineAt(offset))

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
        val alt = event.modifiers() and GLFW.GLFW_MOD_ALT != 0
        rectangleX = clickX.takeIf {
            alt &&
                    shift &&
                    !ime.isActive &&
                    clickX >= currentGeometry.textLeft
        }
        rectangleY = clickY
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
        val mx = localX(event.x())
        val my = localY(event.y())
        if (scrollDrag.move(scrollTrack(), my, ::scrollToRow)) return true
        if (!dragging) return false
        val currentGeometry = geometry ?: return false
        val anchorX = rectangleX
        if (anchorX == null) {
            viewModel.apply(EditorIntent.SetSelection(dragAnchor, currentGeometry.offsetAt(mx, my)))
        } else {
            val rows = currentGeometry.rows.filter {
                it.top <= maxOf(my, rectangleY) &&
                        it.top + currentGeometry.lineHeight > minOf(my, rectangleY)
            }
            viewModel.selectRectangle(
                rows.map { row ->
                    Selection(
                        currentGeometry.offsetAt(anchorX, row.top),
                        currentGeometry.offsetAt(mx, row.top)
                    )
                },
                my < rectangleY,
            )
        }
        ensureCaretVisible(viewModel.state())
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        if (scrollDrag.end()) {
            true
        } else if (dragging) {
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
        val viewport = viewport(state)
        val top = viewport.position(state.scrollLine, state.scrollSegment)
        val delta = verticalWheel.take(scrollY * SCROLL_LINES)
        val next = viewport.clampTop(viewport.step(top, -delta) ?: top, visibleRowCount())
        val horizontal = if (state.settings.softWrap) 0 else {
            val requested =
                (state.scrollX - horizontalWheel.take(scrollX * SCROLL_PIXELS)).coerceAtLeast(0)
            val widest = geometry?.rows?.maxOfOrNull { it.width } ?: 0
            val available =
                renderer.textWidth(viewWidth, viewModel.controller.lineIndex().lineCount, state)
            requested.coerceAtMost(maxOf(state.scrollX, widest - available + 1))
        }
        viewModel.apply(EditorIntent.SetScroll(next.line, horizontal))
        viewModel.scrollSegment = next.segment
        return true
    }

    override fun setFocused(focused: Boolean) {
        super.setFocused(focused)
        if (!focused) {
            intelligence?.cancelSnippet(viewModel)
            ime.clear()
            dragging = false
            scrollDrag.end()
        } else blinkStart = System.currentTimeMillis()
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        val state = viewModel.state()
        output.add(
            NarratedElementType.HINT,
            Component.translatable(
                "screen.databench.editor.status",
                state.primaryLine + 1,
                state.primaryColumn + 1,
            ),
        )
    }

    fun ensurePrimaryCaretVisible() {
        viewModel.reveal(viewModel.controller.selection.caret)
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

    private fun ensureCaretVisible(state: EditorViewState) {
        val index = viewModel.controller.lineIndex()
        val caret = state.selections.primary.caret
        val visual = viewport(state)
        val first = visual.position(state.scrollLine, state.scrollSegment)
        val top = visual.reveal(first, visual.at(caret), visibleRowCount())
        if (top != first) {
            viewModel.scrollLine = top.line
            viewModel.scrollSegment = top.segment
        }
        val caretX = visual.xOf(caret)
        val available = renderer.textWidth(viewWidth, index.lineCount, state)
        viewModel.scrollX = if (state.settings.softWrap) 0
        else state.scrollX.coerceIn(caretX - available + 1, caretX).coerceAtLeast(0)
    }

    private fun visibleRowCount(): Int =
        renderer.rowCount(viewHeight)

    private companion object {

        private const val SCROLL_LINES = 3
        private const val SCROLL_PIXELS = 12
        private const val MULTI_CLICK_MILLIS = 400L
        private const val CARET_BLINK_MILLIS = 500L

    }

}
