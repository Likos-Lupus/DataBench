package top.likoslupus.databench.client.editor

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.TextRole
import top.likoslupus.databench.client.theme.Typography
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.presentation.editor.*
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay

data class EditorRow(
    val line: Int,
    val top: Int,
    val layout: EditorLineLayout,
)

data class EditorFoldMarker(
    val regionId: String,
    val collapsed: Boolean,
    val x1: Int,
    val y1: Int,
    val x2: Int,
    val y2: Int,
) {

    fun contains(mouseX: Int, mouseY: Int): Boolean =
        mouseX in x1 until x2 && mouseY in y1 until y2

}

data class EditorGeometry(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val contentTop: Int,
    val contentBottom: Int,
    val textLeft: Int,
    val textRight: Int,
    val gutterRight: Int,
    val lineHeight: Int,
    val rows: List<EditorRow>,
    val foldMarkers: List<EditorFoldMarker>,
    val index: LineIndex,
    val scrollLine: Int,
    val scrollX: Int,
) {

    fun rowAtY(mouseY: Int): EditorRow? =
        rows.firstOrNull { mouseY >= it.top && mouseY < it.top + lineHeight }
            ?: rows.lastOrNull()

    fun offsetAt(mouseX: Int, mouseY: Int): Int {
        val row = rowAtY(mouseY) ?: return 0
        val x = (mouseX - textLeft + scrollX).coerceAtLeast(0)
        val column = row.layout.offsetAtX(x)
        return index.offsetOf(row.line, column)
    }

    fun rowFor(line: Int): EditorRow? =
        rows.firstOrNull { it.line == line }

    fun topFor(line: Int): Int =
        rowFor(line)?.top
            ?: (contentTop + (line - scrollLine) * lineHeight)

    fun xFor(offset: Int): Int {
        val line = index.lineOf(offset)
        val row = rowFor(line)
        val local = offset - index.lineStart(line)
        val x = row?.layout?.xOf(local)
            ?: (local * 6)
        return textLeft + x - scrollX
    }

}

class EditorRenderer(
    private val font: Font,
    private val metrics: FontMetricsCache,
) {

    val layoutEngine = EditorLayoutEngine(metrics)

    val lineHeight: Int = Typography.lineHeight(TextRole.CODE, font.lineHeight)
    val spaceWidth: Int = metrics.width(' '.code)

    fun render(
        extractor: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        state: EditorViewState,
        viewModel: EditorViewModel,
        focused: Boolean,
        caretVisible: Boolean,
        mouseX: Int,
        mouseY: Int,
    ): EditorGeometry {
        val index = viewModel.controller.lineIndex()
        val text = state.snapshot.text
        val contentTop = y + 4
        val contentBottom = y + height - 4
        val gutterWidth = gutterWidth(index.lineCount, state)
        val textLeft = x + gutterWidth + 4
        val textRight = x + width - 4
        val maximumRows = ((contentBottom - contentTop) / lineHeight).coerceAtLeast(1)
        val tabWidth = state.settings.tabWidth

        val scrollLine = state.scrollLine.coerceIn(
            0,
            (index.lineCount - 1).coerceAtLeast(0)
        )
        val rows = visibleRows(
            state,
            index,
            scrollLine,
            maximumRows,
            contentTop,
            lineHeight,
            text,
            tabWidth,
        )
        val foldMarkers = ArrayList<EditorFoldMarker>()
        val regionsByLine = state.folding.regions.associateBy { it.startLine }
        val gutterRight = x + gutterWidth

        extractor.fill(
            x, y,
            x + width, y + height,
            ColorTokens.EDITOR
        )
        extractor.fill(
            x, y,
            x + width, contentTop,
            ColorTokens.PANEL
        )
        drawGutter(
            extractor,
            x,
            contentTop,
            contentBottom,
            gutterWidth,
            rows,
            state,
            index,
            regionsByLine,
            foldMarkers,
        )
        drawContent(
            extractor,
            text,
            index,
            textLeft,
            textRight,
            contentTop,
            contentBottom,
            rows,
            state,
            viewModel,
            tabWidth,
            regionsByLine,
        )

        if (focused && caretVisible) {
            drawCarets(
                extractor,
                state,
                index,
                rows,
                textLeft,
                textRight,
                contentTop,
                contentBottom,
            )
        }
        if (state.readOnly) {
            drawReadOnlyBadge(extractor, x, y, width, height)
        }

        extractor.fill(
            gutterRight - 1, contentTop,
            gutterRight, contentBottom,
            ColorTokens.BORDER,
        )
        return EditorGeometry(
            x = x,
            y = y,
            width = width,
            height = height,
            contentTop = contentTop,
            contentBottom = contentBottom,
            textLeft = textLeft,
            textRight = textRight,
            gutterRight = gutterRight,
            lineHeight = lineHeight,
            rows = rows,
            foldMarkers = foldMarkers,
            index = index,
            scrollLine = scrollLine,
            scrollX = state.scrollX,
        )
    }

    fun layoutFor(
        state: EditorViewState,
        line: Int,
        index: LineIndex = LineIndex.of(state.snapshot.text),
    ): EditorLineLayout =
        when (line) {
            !in 0 until index.lineCount -> {
                EditorLineLayout(
                    "",
                    "",
                    intArrayOf(0),
                    intArrayOf(0)
                )
            }

            else -> layoutEngine.layout(
                state.documentVersion,
                line,
                index.lineText(state.snapshot.text, line),
                state.settings.tabWidth,
            )
        }

    fun offsetAtVisualX(
        state: EditorViewState,
        line: Int,
        visualX: Int,
        index: LineIndex = LineIndex.of(state.snapshot.text),
    ): Int =
        when (line) {
            !in 0 until index.lineCount ->
                state.snapshot.length

            else -> index.offsetOf(
                line,
                layoutFor(state, line, index).offsetAtX(visualX)
            )
        }

    fun visualX(
        state: EditorViewState,
        offset: Int,
        index: LineIndex = LineIndex.of(state.snapshot.text),
    ): Int {
        val line = index.lineOf(offset)
        val layout = layoutFor(state, line, index)
        return layout.xOf(offset - index.lineStart(line))
    }

    fun maximumScrollLine(index: LineIndex): Int =
        (index.lineCount - 1).coerceAtLeast(0)

    private fun visibleRows(
        state: EditorViewState,
        index: LineIndex,
        scrollLine: Int,
        maximumRows: Int,
        contentTop: Int,
        lineHeight: Int,
        text: String,
        tabWidth: Int,
    ): List<EditorRow> {
        if (index.lineCount == 0)
            return emptyList()

        val hidden = state.folding.regions
                .filter { it.id in state.folding.collapsed }
                .sortedBy { it.startLine }
        val rows = ArrayList<EditorRow>(maximumRows)
        var line = scrollLine.coerceIn(0, index.lineCount - 1)
        var rowIndex = 0
        while (line < index.lineCount && rows.size < maximumRows) {
            val region = hidden.firstOrNull { line > it.startLine && line <= it.endLine }
            if (region != null) {
                line = region.endLine + 1
                continue
            }

            val layout = layoutEngine.layout(
                state.documentVersion,
                line,
                index.lineText(text, line),
                tabWidth,
            )
            rows += EditorRow(line, contentTop + rowIndex * lineHeight, layout)
            rowIndex++
            line++
        }

        return rows
    }

    private fun gutterWidth(
        lineCount: Int,
        state: EditorViewState,
    ): Int {
        val digits = maxOf(3, lineCount.toString().length)
        val numberWidth = if (state.settings.showLineNumbers) {
            metrics.width('0'.code) * digits + 8
        } else {
            0
        }
        return numberWidth + 14
    }

    private fun drawGutter(
        extractor: GuiGraphicsExtractor,
        x: Int,
        contentTop: Int,
        contentBottom: Int,
        gutterWidth: Int,
        rows: List<EditorRow>,
        state: EditorViewState,
        index: LineIndex,
        regionsByLine: Map<Int, FoldRegion>,
        markers: MutableList<EditorFoldMarker>,
    ) {
        val gutterRight = x + gutterWidth
        extractor.fill(
            x, contentTop,
            gutterRight, contentBottom,
            ColorTokens.GUTTER
        )
        val numberRight = gutterRight - 14
        rows.forEach { row ->
            val region = regionsByLine[row.line]
            val collapsed = region != null && region.id in state.folding.collapsed
            val current = row.line == state.primaryLine
            if (state.settings.showLineNumbers) {
                val number = (row.line + 1).toString()
                extractor.text(
                    font,
                    number,
                    numberRight - metrics.width(number),
                    row.top + 1,
                    if (current) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
                )
            }
            if (region != null && region.endLine > region.startLine) {
                drawFoldMarker(
                    extractor,
                    gutterRight,
                    row.top,
                    collapsed,
                )
                markers += EditorFoldMarker(
                    regionId = region.id,
                    collapsed = collapsed,
                    x1 = gutterRight - 12, y1 = row.top + 2,
                    x2 = gutterRight - 2, y2 = row.top + lineHeight - 2,
                )
            }
        }
    }

    private fun drawFoldMarker(
        extractor: GuiGraphicsExtractor,
        gutterRight: Int,
        top: Int,
        collapsed: Boolean,
    ) {
        val centerX = gutterRight - 7
        val centerY = top + lineHeight / 2
        extractor.fill(
            centerX - 2, centerY - 1,
            centerX + 3, centerY,
            ColorTokens.TEXT_SECONDARY
        )
        if (collapsed) {
            extractor.fill(
                centerX, centerY - 3,
                centerX + 1, centerY + 2,
                ColorTokens.TEXT_SECONDARY
            )
        }
    }

    private fun drawContent(
        extractor: GuiGraphicsExtractor,
        text: String,
        index: LineIndex,
        textLeft: Int,
        textRight: Int,
        contentTop: Int,
        contentBottom: Int,
        rows: List<EditorRow>,
        state: EditorViewState,
        viewModel: EditorViewModel,
        tabWidth: Int,
        regionsByLine: Map<Int, FoldRegion>,
    ) {
        val decorationsByLine = indexDecorations(state.decorations, index)
        extractor.enableScissor(
            textLeft, contentTop,
            textRight, contentBottom
        )
        rows.forEach { row ->
            val lineStart = index.lineStart(row.line)
            val contentEnd = index.lineContentEnd(row.line)
            val lineEnd = index.lineEndIncludingEol(row.line)
            val layout = row.layout
            val top = row.top

            if (state.settings.highlightCurrentLine && row.line == state.primaryLine) {
                extractor.fill(
                    textLeft, top,
                    textRight, top + lineHeight,
                    ColorTokens.CURRENT_LINE_OVERLAY,
                )
            }

            state.selections.selections.forEach { selection ->
                val start = maxOf(selection.start, lineStart)
                val end = minOf(selection.end, lineEnd)
                if (start < end) {
                    val startColumn = (start - lineStart).coerceIn(0, layout.logical.length)
                    val endColumn = (minOf(end, contentEnd) - lineStart)
                            .coerceIn(startColumn, layout.logical.length)
                    val startX = textLeft + layout.xOf(startColumn) - state.scrollX
                    val endX = if (end > contentEnd) {
                        textLeft + layout.width - state.scrollX + 2
                    } else {
                        textLeft + layout.xOf(endColumn) - state.scrollX
                    }
                    val clippedStart = startX.coerceIn(textLeft, textRight)
                    val clippedEnd = maxOf(endX, startX + 1).coerceIn(textLeft, textRight)
                    if (clippedStart < clippedEnd) {
                        extractor.fill(
                            clippedStart,
                            top,
                            clippedEnd,
                            top + lineHeight,
                            ColorTokens.TEXT_SELECTION,
                        )
                    }
                }
            }

            decorationsByLine[row.line].orEmpty().forEach { decoration ->
                val start = maxOf(decoration.range.start, lineStart)
                val end = minOf(decoration.range.end, contentEnd)
                if (start >= end) return@forEach
                val color = when (decoration.kind) {
                    EditorDecorationKind.SEARCH_MATCH -> ColorTokens.SEARCH_MATCH
                    EditorDecorationKind.ACTIVE_SEARCH_MATCH -> ColorTokens.ACTIVE_SEARCH_MATCH
                    EditorDecorationKind.BRACKET_MATCH -> ColorTokens.BRACKET_MATCH
                }
                val startX = textLeft + layout.xOf(start - lineStart) - state.scrollX
                val endX = textLeft + layout.xOf(end - lineStart) - state.scrollX
                val clippedStart = startX.coerceIn(textLeft, textRight)
                val clippedEnd = maxOf(endX, endX.coerceAtLeast(startX + 2))
                        .coerceIn(textLeft, textRight)
                if (clippedStart < clippedEnd) {
                    extractor.fill(clippedStart, top, clippedEnd, top + lineHeight, color)
                }
            }

            drawTokenText(
                extractor,
                viewModel,
                row,
                state.scrollX,
                textLeft,
                top,
                tabWidth,
            )
            drawWhitespace(
                extractor,
                layout,
                state,
                textLeft,
                textRight,
                top,
            )

            val region = regionsByLine[row.line]
            if (region != null && region.id in state.folding.collapsed) {
                val endX = textLeft + layout.width - state.scrollX + 6
                if (endX in textLeft until textRight) {
                    val placeholderWidth = metrics.width(region.placeholder) + 8
                    val right = minOf(textRight, endX + placeholderWidth)
                    extractor.fill(endX, top + 1, right, top + lineHeight - 1, ColorTokens.HOVER)
                    extractor.text(
                        font,
                        region.placeholder,
                        endX + 4,
                        top + 1,
                        ColorTokens.TEXT_SECONDARY,
                    )
                }
            }
        }
        extractor.disableScissor()
    }

    private fun indexDecorations(
        decorations: List<EditorDecoration>,
        index: LineIndex,
    ): Map<Int, List<EditorDecoration>> {
        if (decorations.isEmpty()) return emptyMap()
        val result = HashMap<Int, MutableList<EditorDecoration>>()
        decorations.forEach { decoration ->
            val firstLine = index.lineOf(decoration.range.start)
            val lastLine = index.lineOf(decoration.range.end)
            for (line in firstLine..lastLine) {
                result.getOrPut(line) { ArrayList() } += decoration
            }
        }
        return result
    }

    private fun drawTokenText(
        extractor: GuiGraphicsExtractor,
        viewModel: EditorViewModel,
        row: EditorRow,
        scrollX: Int,
        textLeft: Int,
        top: Int,
        tabWidth: Int,
    ) {
        val lineText = row.layout.logical
        val lineStart = viewModel.controller.lineIndex().lineStart(row.line)
        val lineEnd = lineStart + lineText.length
        val tokens = viewModel.tokensForLine(row.line)
        if (tokens.isEmpty()) {
            extractor.text(
                font,
                row.layout.display,
                textLeft - scrollX,
                top + 1,
                ColorTokens.TEXT_PRIMARY,
            )
            return
        }
        var cursor = lineStart
        tokens.forEach { token ->
            val start = token.range.start.coerceIn(lineStart, lineEnd)
            val end = token.range.end.coerceIn(start, lineEnd)
            if (start > cursor) {
                drawSegment(
                    extractor,
                    row.layout,
                    cursor - lineStart,
                    start - lineStart,
                    textLeft,
                    top,
                    scrollX,
                    ColorTokens.TEXT_PRIMARY,
                )
            }
            if (end > start) {
                drawSegment(
                    extractor,
                    row.layout,
                    start - lineStart,
                    end - lineStart,
                    textLeft,
                    top,
                    scrollX,
                    EditorTokenPalette.color(token.kind),
                )
            }
            cursor = maxOf(cursor, end)
        }
        if (cursor < lineEnd) {
            drawSegment(
                extractor,
                row.layout,
                cursor - lineStart,
                lineEnd - lineStart,
                textLeft,
                top,
                scrollX,
                ColorTokens.TEXT_PRIMARY,
            )
        }
    }

    private fun drawSegment(
        extractor: GuiGraphicsExtractor,
        layout: EditorLineLayout,
        start: Int,
        end: Int,
        textLeft: Int,
        top: Int,
        scrollX: Int,
        color: Int,
    ) {
        val value = layout.displayOf(start, end)
        if (value.isEmpty()) return
        extractor.text(
            font,
            value,
            textLeft + layout.xOf(start) - scrollX,
            top + 1,
            color,
        )
    }

    private fun drawWhitespace(
        extractor: GuiGraphicsExtractor,
        layout: EditorLineLayout,
        state: EditorViewState,
        textLeft: Int,
        textRight: Int,
        top: Int,
    ) {
        val mode = state.settings.whitespace
        if (mode == WhitespaceDisplay.NONE) return
        val text = layout.logical
        var lastContent = text.length - 1
        while (lastContent >= 0 && text[lastContent].isWhitespace()) lastContent--
        var index = 0
        while (index < text.length) {
            val character = text[index]
            if (character == ' ' || character == '\t') {
                val trailing = index > lastContent
                if (mode == WhitespaceDisplay.ALL || (mode == WhitespaceDisplay.TRAILING && trailing)) {
                    val x = textLeft + layout.xOf(index) - state.scrollX
                    if (x in textLeft until textRight) {
                        if (character == '\t') {
                            extractor.fill(
                                x,
                                top + lineHeight - 3,
                                minOf(x + spaceWidth * state.settings.tabWidth, textRight),
                                top + lineHeight - 2,
                                ColorTokens.TEXT_DISABLED,
                            )
                        } else {
                            extractor.fill(
                                x,
                                top + lineHeight - 3,
                                x + 1,
                                top + lineHeight - 2,
                                ColorTokens.TEXT_DISABLED,
                            )
                        }
                    }
                }
            }
            index++
        }
    }

    private fun drawCarets(
        extractor: GuiGraphicsExtractor,
        state: EditorViewState,
        index: LineIndex,
        rows: List<EditorRow>,
        textLeft: Int,
        textRight: Int,
        contentTop: Int,
        contentBottom: Int,
    ) {
        extractor.enableScissor(textLeft, contentTop, textRight, contentBottom)
        val primaryId = state.selections.primaryCaretId
        state.selections.selections.forEach { selection ->
            val line = index.lineOf(selection.caret)
            val row = rows.firstOrNull { it.line == line } ?: return@forEach
            val column = (selection.caret - index.lineStart(line))
                    .coerceIn(0, row.layout.logical.length)
            val x = (textLeft + row.layout.xOf(column) - state.scrollX)
                    .coerceIn(textLeft, textRight - 1)
            val color = if (selection.id == primaryId) {
                ColorTokens.CARET
            } else {
                ColorTokens.TEXT_SECONDARY
            }
            extractor.fill(x, row.top, x + 1, row.top + lineHeight, color)
        }
        extractor.disableScissor()
    }

    private fun drawReadOnlyBadge(
        extractor: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
    ) {
        val label = Component.translatable("screen.databench.editor.readonly").string
        val labelWidth = metrics.width(label)
        val left = x + width - labelWidth - 14
        val top = y + height - 14
        extractor.fill(
            left - 4, top - 2,
            x + width - 4, top + 11,
            ColorTokens.PANEL
        )
        extractor.text(
            font,
            label,
            left, top,
            ColorTokens.TEXT_SECONDARY
        )
    }

}
