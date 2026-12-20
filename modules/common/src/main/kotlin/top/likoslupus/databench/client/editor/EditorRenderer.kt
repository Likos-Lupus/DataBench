package top.likoslupus.databench.client.editor

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.client.widget.ScrollTrack
import top.likoslupus.databench.client.widget.ellipsize
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.*
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay

data class EditorRow(
    val line: Int,
    val top: Int,
    val layout: EditorLineLayout,
    val start: Int = 0,
    val end: Int = layout.logical.length,
) {

    val shift: Int get() = layout.xOf(start)

    val isLast: Boolean get() = end == layout.logical.length

    val width: Int get() = layout.xOf(end) - shift

    fun contains(column: Int) =
        column in start..<end || column == end && isLast

    internal fun inlayStart(textLeft: Int, textRight: Int, scrollX: Int, hintWidth: Int): Int? {
        if (!isLast || hintWidth <= 0) return null
        val endX = textLeft + width - scrollX
        val start = endX + SpacingTokens.L
        return start.takeIf { endX >= textLeft && start + hintWidth <= textRight }
    }

    fun columnAt(x: Int): Int {
        val result = layout.offsetAtX(x + shift).coerceIn(start, end)
        if (result != end || isLast || end <= start) return result
        return layout.logical.offsetByCodePoints(end, -1)
    }

}

data class ProblemMarker(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val offset: Int,
) {

    fun contains(x: Int, y: Int) =
        x in left..<right && y in top..<bottom

}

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
    val problems: List<ProblemMarker> = emptyList(),
    val analysis: EditorAnalysis = EditorAnalysis.EMPTY,
    val navigation: List<EditorNavigationMarker> = emptyList(),
    val documentVersion: Long = analysis.version,
    val commandLinks: (Int) -> List<CommandWikiLink> = { emptyList() },
) {

    fun rowAtY(mouseY: Int): EditorRow? {
        if (rows.isEmpty()) return null
        val index = (mouseY - contentTop) / lineHeight
        return rows[index.coerceIn(rows.indices)]
    }

    fun offsetAt(mouseX: Int, mouseY: Int): Int {
        val row = rowAtY(mouseY) ?: return 0
        val x = (mouseX - textLeft + scrollX).coerceAtLeast(0)
        val column = row.columnAt(x)
        return index.offsetOf(row.line, column)
    }

    fun rowForOffset(offset: Int): EditorRow? {
        val line = index.lineOf(offset)
        val column = index.columnOf(offset)
        return rows.firstOrNull { it.line == line && it.contains(column) }
    }

    fun rowFor(line: Int): EditorRow? =
        rows.firstOrNull { it.line == line }

    fun topFor(line: Int): Int =
        rowFor(line)?.top
            ?: (contentTop + (line - scrollLine) * lineHeight)

    fun xFor(offset: Int): Int {
        val row = rowForOffset(offset) ?: return textLeft
        val x = row.layout.xOf(index.columnOf(offset)) - row.shift
        return textLeft + x - scrollX
    }

}

class EditorRenderer(
    private val font: Font,
    private val metrics: FontMetricsCache,
) {

    val layoutEngine = EditorLayoutEngine(metrics)

    val lineHeight: Int =
        maxOf(SizeTokens.ICON_NORMAL, Typography.lineHeight(TextRole.CODE, font.lineHeight))
    val spaceWidth: Int = layoutEngine.spaceWidth
    private val baseline = (lineHeight - font.lineHeight) / 2
    private var lineMap: FoldedLines? = null

    private data class ViewportKey(
        val lines: FoldedLines,
        val index: LineIndex,
        val wrapWidth: Int?,
        val tabWidth: Int,
        val version: Long,
    )

    private var viewportKey: ViewportKey? = null
    private var visualRows: VisualRows? = null

    internal fun visibleLines(state: EditorViewState, index: LineIndex): FoldedLines {
        val previous = lineMap
        if (previous != null &&
            previous.folding === state.folding &&
            previous.lineCount == index.lineCount
        )
            return previous
        return FoldedLines(index.lineCount, state.folding).also { lineMap = it }
    }

    internal fun viewport(state: EditorViewState, index: LineIndex, width: Int): VisualRows {
        val wrapWidth = if (state.settings.softWrap)
            (textWidth(width, index.lineCount, state) - 1).coerceAtLeast(1)
        else null
        val key = ViewportKey(
            visibleLines(state, index),
            index,
            wrapWidth,
            state.settings.tabWidth,
            state.documentVersion,
        )
        if (key == viewportKey) visualRows?.let { return it }
        val text = state.snapshot.text
        return VisualRows(key.lines, index, wrapWidth) { line ->
            layoutEngine.layout(key.version, line, key.tabWidth) { index.lineText(text, line) }
        }.also {
            viewportKey = key
            visualRows = it
        }
    }

    fun rowCount(height: Int) =
        ((height - SpacingTokens.L) / lineHeight).coerceAtLeast(1)

    fun textWidth(width: Int, lineCount: Int, state: EditorViewState) =
        (width - gutterWidth(
            width,
            lineCount,
            state,
        ) - RIGHT_MARGIN - SpacingTokens.S).coerceAtLeast(1)

    internal fun track(
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        state: EditorViewState,
        index: LineIndex,
    ): ScrollTrack {
        val visual = viewport(state, index, width)
        val page = rowCount(height)
        val top = visual.clampTop(visual.position(state.scrollLine, state.scrollSegment), page)
        if (state.settings.softWrap) visual.step(top, page - 1)
        return ScrollTrack(x + width, y, height, page, visual.rowCount, visual.ordinal(top))
    }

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
        control: Boolean = false,
    ): EditorGeometry {
        val index = viewModel.controller.lineIndex()
        val contentTop = y + SpacingTokens.S
        val contentBottom = maxOf(contentTop + 1, y + height - SpacingTokens.S)
        val textRight = maxOf(x + 1, x + width - RIGHT_MARGIN)
        val textLeft =
            minOf(textRight - 1, x + gutterWidth(width, index.lineCount, state) + SpacingTokens.S)
        val gutterRight = maxOf(x, textLeft - SpacingTokens.S)
        val track = track(x, y, width, height, state, index)
        val viewport = viewport(state, index, width)
        val lines = viewport.lines
        val first = viewport.fromRow(track.offset)
        val scrollLine = first.line
        val rows = buildList {
            var row = first
            for (i in 0 until rowCount(height)) {
                add(viewport.row(row, contentTop + i * lineHeight))
                row = viewport.step(row, 1, false) ?: break
            }
        }
        val problems = ArrayList<ProblemMarker>()
        val navigation = ArrayList<EditorNavigationMarker>()
        val foldMarkers = ArrayList<EditorFoldMarker>()
        val geometry = EditorGeometry(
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
            problems = problems,
            navigation = navigation,
            analysis = state.analysis,
            documentVersion = state.documentVersion,
            commandLinks = viewModel::commandLinks,
            index = index,
            scrollLine = scrollLine,
            scrollX = state.scrollX,
        )
        extractor.enableScissor(x, y, x + width, y + height)
        extractor.fill(x, y, x + width, y + height, ColorTokens.EDITOR)
        extractor.fill(x, y, gutterRight, y + height, ColorTokens.GUTTER)
        if (focused && state.settings.highlightCurrentLine) {
            val column = index.columnOf(state.selections.primary.caret)
            rows.firstOrNull { it.line == state.primaryLine && it.contains(column) }?.let { row ->
                extractor.fill(
                    x,
                    row.top,
                    textRight,
                    row.top + lineHeight,
                    ColorTokens.CURRENT_LINE,
                )
            }
        }
        drawGutter(
            extractor,
            x,
            gutterRight,
            rows,
            state,
            lines.regions,
            foldMarkers,
            mouseX,
            mouseY,
        )
        drawProblems(
            extractor,
            x,
            textRight,
            gutterRight,
            rows,
            state,
            index,
            viewport,
            track,
            problems,
        )
        drawContent(
            extractor,
            index,
            textLeft,
            textRight,
            contentTop,
            contentBottom,
            rows,
            state,
            viewModel,
            lines.regions,
            foldMarkers,
            navigation,
            mouseX,
            mouseY,
            if (control) geometry.textMarkerAt(mouseX, mouseY)?.link?.range else null,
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
        track.draw(extractor, track.contains(mouseX, mouseY))
        extractor.disableScissor()
        return geometry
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

            else -> layoutEngine.layout(state.documentVersion, line, state.settings.tabWidth) {
                index.lineText(state.snapshot.text, line)
            }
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

    private fun gutterWidth(
        width: Int,
        lineCount: Int,
        state: EditorViewState,
    ): Int {
        val digits = maxOf(3, lineCount.toString().length)
        val numberWidth = if (state.settings.showLineNumbers) {
            metrics.width('0'.code) * digits + SpacingTokens.S
        } else {
            0
        }
        val available = (width - RIGHT_MARGIN - SpacingTokens.S).coerceAtLeast(0)
        val folds = if (state.folding.regions.isEmpty()) 0 else SizeTokens.ICON_NORMAL
        val markers = SizeTokens.ICON_SMALL + SpacingTokens.S * 2 + folds
        return minOf(numberWidth + markers, available / 2)
    }

    private fun drawGutter(
        extractor: GuiGraphicsExtractor,
        x: Int,
        gutterRight: Int,
        rows: List<EditorRow>,
        state: EditorViewState,
        regions: Map<Int, FoldRegion>,
        markers: MutableList<EditorFoldMarker>,
        mouseX: Int,
        mouseY: Int,
    ) {
        val showFolds = regions.isNotEmpty() &&
                gutterRight - x >= SizeTokens.ICON_NORMAL + SizeTokens.ICON_SMALL + SpacingTokens.S
        val numberRight =
            gutterRight - SpacingTokens.S - if (showFolds) SizeTokens.ICON_NORMAL else 0
        val numberLeft = x + SizeTokens.ICON_SMALL + SpacingTokens.S
        for (row in rows) {
            if (row.start != 0) {
                if (numberRight - numberLeft >= SizeTokens.ICON_SMALL) {
                    IconRenderer.draw(
                        extractor,
                        ActionIcon.CHEVRON_RIGHT,
                        numberRight - SizeTokens.ICON_SMALL,
                        row.top + (lineHeight - SizeTokens.ICON_SMALL) / 2,
                        SizeTokens.ICON_SMALL,
                        ColorTokens.LINE_NUMBER,
                    )
                }
                continue
            }
            if (state.settings.showLineNumbers) {
                val number = (row.line + 1).toString()
                val left = numberRight - metrics.width(number)
                if (left >= numberLeft) extractor.text(
                    font,
                    number,
                    left,
                    row.top + baseline,
                    if (row.line == state.primaryLine) {
                        ColorTokens.ACTIVE_LINE_NUMBER
                    } else {
                        ColorTokens.LINE_NUMBER
                    },
                    false,
                )
            }
            if (!showFolds) continue
            val region = regions[row.line] ?: continue
            if (region.endLine <= region.startLine) continue
            val collapsed = region.id in state.folding.collapsed
            val marker = EditorFoldMarker(
                region.id,
                collapsed,
                gutterRight - SizeTokens.ICON_NORMAL,
                row.top,
                gutterRight,
                row.top + lineHeight,
            )
            markers += marker
            if (marker.contains(mouseX, mouseY)) {
                Surface.fill(
                    extractor,
                    marker.x1,
                    row.top,
                    SizeTokens.ICON_NORMAL,
                    lineHeight,
                    ColorTokens.HOVER,
                )
            }
            IconRenderer.draw(
                extractor,
                if (collapsed) ActionIcon.CHEVRON_RIGHT else ActionIcon.CHEVRON_DOWN,
                marker.x1 + SpacingTokens.XS,
                row.top + (lineHeight - SizeTokens.ICON_SMALL) / 2,
                SizeTokens.ICON_SMALL,
            )
        }
    }

    private fun drawProblems(
        extractor: GuiGraphicsExtractor,
        x: Int,
        textRight: Int,
        gutterRight: Int,
        rows: List<EditorRow>,
        state: EditorViewState,
        index: LineIndex,
        viewport: VisualRows,
        track: ScrollTrack,
        markers: MutableList<ProblemMarker>,
    ) {
        val diagnostics = state.analysis.diagnostics
        if (diagnostics.isEmpty()) return
        for (row in rows) {
            if (gutterRight - x < SizeTokens.ICON_SMALL + SpacingTokens.XS) break
            val issue = diagnostics[row.line]?.firstOrNull {
                row.contains(index.columnOf(it.range!!.start))
            } ?: continue
            val icon = when (issue.severity) {
                DiagnosticSeverity.ERROR -> ActionIcon.ERROR
                DiagnosticSeverity.WARNING -> ActionIcon.WARNING
                DiagnosticSeverity.INFO -> ActionIcon.INFO
            }
            val left = x + SpacingTokens.XS
            IconRenderer.draw(
                extractor,
                icon,
                left,
                row.top + (lineHeight - SizeTokens.ICON_SMALL) / 2,
                SizeTokens.ICON_SMALL,
            )
            markers += ProblemMarker(
                x,
                row.top,
                left + SizeTokens.ICON_SMALL,
                row.top + lineHeight,
                issue.range!!.start,
            )
        }
        val bins = diagnostics.entries.groupBy { (line, _) ->
            val ordinal = viewport.ordinal(RowPosition(line))
            track.top + ((track.height - SpacingTokens.S).coerceAtLeast(0).toLong() * ordinal /
                    maxOf(track.total, track.visible)).toInt()
        }
        for ((top, entries) in bins) {
            val issue = entries.minBy { it.value.first().severity }.value.first()
            val left = textRight + 1
            extractor.fill(
                left,
                top,
                left + SpacingTokens.M,
                top + 3,
                EditorTokenPalette.color(issue.severity),
            )
            markers += ProblemMarker(
                left,
                top - 1,
                left + SpacingTokens.M,
                top + 4,
                issue.range!!.start,
            )
        }
    }

    private fun drawContent(
        extractor: GuiGraphicsExtractor,
        index: LineIndex,
        textLeft: Int,
        textRight: Int,
        contentTop: Int,
        contentBottom: Int,
        rows: List<EditorRow>,
        state: EditorViewState,
        viewModel: EditorViewModel,
        regionsByLine: Map<Int, FoldRegion>,
        markers: MutableList<EditorFoldMarker>,
        navigation: MutableList<EditorNavigationMarker>,
        mouseX: Int,
        mouseY: Int,
        linkRange: TextRange?,
    ) {
        val caret = state.selections.primary.caret
        val identity = if (state.selections.primary.isEmpty) state.analysis.spans[state.primaryLine]
                ?.firstOrNull { caret in it.range.start..it.range.end }?.identity else null
        extractor.enableScissor(textLeft, contentTop, textRight, contentBottom)
        rows.forEach { row ->
            val lineStart = index.lineStart(row.line)
            val layout = row.layout
            val top = row.top
            val left = textLeft - state.scrollX - row.shift
            val start = lineStart + row.start
            val end = lineStart + row.end
            val visibleFrom = if (left + layout.xOf(row.start) >= textLeft) row.start else {
                val offset = layout.offsetAtX(textLeft - left).coerceIn(row.start, row.end)
                if (offset > row.start) layout.logical.offsetByCodePoints(offset, -1) else offset
            }
            val visibleTo = if (left + layout.xOf(row.end) <= textRight) row.end else {
                val offset = layout.offsetAtX(textRight - left).coerceIn(row.start, row.end)
                if (offset < row.end) layout.logical.offsetByCodePoints(offset, 1) else offset
            }

            fun fill(range: TextRange, color: Int, eol: Boolean = false) {
                val from = maxOf(range.start, start)
                val to = minOf(range.end, end)
                val newline = eol && row.isLast && range.end > end && range.start <= end
                if (from >= to && !newline) return
                val fromX = (left + layout.xOf(from - lineStart)).coerceIn(textLeft, textRight)
                val toX =
                    (left + layout.xOf(to - lineStart) + if (newline) spaceWidth else 0).coerceIn(
                        textLeft,
                        textRight
                    )
                if (fromX < toX) extractor.fill(fromX, top, toX, top + lineHeight, color)
            }
            if (row.start == 0) {
                val indent = layout.logical.indexOfFirst { !it.isWhitespace() }.let {
                    if (it < 0)
                        layout.width
                    else layout.xOf(it)
                }
                val tab = state.settings.tabWidth * spaceWidth
                val firstGuide = (state.scrollX / tab + 1) * tab
                for (guide in firstGuide until minOf(indent, textRight - left) step tab) {
                    val gx = left + guide
                    extractor.fill(gx, top, gx + 1, top + lineHeight, ColorTokens.INDENT_GUIDE)
                }
            }
            val semantic = state.analysis.spans[row.line].orEmpty()
            if (identity != null) semantic.forEach {
                if (identity == it.identity) fill(it.range, ColorTokens.BRACKET_MATCH)
            }
            state.selections.selections.forEach { selection ->
                if (!selection.isEmpty)
                    fill(selection.normalizedRange(), ColorTokens.TEXT_SELECTION, true)
            }
            state.decorations.forRange(
                lineStart + visibleFrom,
                lineStart + visibleTo
            ) { range, kind ->
                val color = when (kind) {
                    EditorDecorationKind.SEARCH_MATCH -> ColorTokens.SEARCH_MATCH
                    EditorDecorationKind.ACTIVE_SEARCH_MATCH -> ColorTokens.ACTIVE_SEARCH_MATCH
                    EditorDecorationKind.BRACKET_MATCH -> ColorTokens.BRACKET_MATCH
                }
                fill(range, color)
            }
            drawTokenText(
                extractor,
                viewModel,
                row,
                left,
                semantic,
                linkRange,
                visibleFrom,
                visibleTo
            )
            drawWhitespace(
                extractor,
                row,
                state,
                left,
                textLeft,
                textRight,
                top,
                visibleFrom,
                visibleTo
            )
            for (issue in state.analysis.diagnostics[row.line].orEmpty()) {
                val range = issue.range ?: continue
                if (range.start >= end && !(row.isLast && range.start == end) ||
                    range.end <= start && !(range.isEmpty && range.start == start)
                ) continue
                val from = left + layout.xOf(maxOf(row.start, range.start - lineStart))
                val to = left + layout.xOf(minOf(row.end, range.end - lineStart))
                val color = EditorTokenPalette.color(issue.severity)
                for (px in maxOf(from, textLeft) until minOf(
                    textRight,
                    maxOf(to, from + SpacingTokens.S)
                ) step 2) {
                    val py = top + lineHeight - 2 + (px / 2 % 2)
                    extractor.fill(px, py, px + 2, py + 1, color)
                }
            }

            val region = regionsByLine[row.line]
            if (row.isLast && region != null && region.id in state.folding.collapsed) {
                val endX = left + layout.width + SpacingTokens.M
                if (endX in textLeft until textRight) {
                    val placeholderWidth = metrics.width(region.placeholder) + 8
                    val right = minOf(textRight, endX + placeholderWidth)
                    val marker =
                        EditorFoldMarker(region.id, true, endX, top, right, top + lineHeight)
                    markers += marker
                    val color = if (marker.contains(mouseX, mouseY)) {
                        ColorTokens.SELECTION
                    } else {
                        ColorTokens.PANEL
                    }
                    Surface.fill(extractor, endX, top, right - endX, lineHeight, color)
                    extractor.text(
                        font,
                        region.placeholder,
                        endX + 4,
                        top + baseline,
                        ColorTokens.TEXT_SECONDARY,
                        false,
                    )
                }
            } else if (row.isLast) {
                drawInlays(extractor, row, state, textLeft, textRight, navigation, mouseX, mouseY)
            }
        }
        extractor.disableScissor()
    }

    private fun drawInlays(
        extractor: GuiGraphicsExtractor,
        row: EditorRow,
        state: EditorViewState,
        textLeft: Int,
        textRight: Int,
        navigation: MutableList<EditorNavigationMarker>,
        mouseX: Int,
        mouseY: Int,
    ) {
        val hints = state.analysis.usages(row.line, state.settings)
        val context = state.analysis.inlay(row.line, state.settings)
        if (hints.isEmpty() && context == null) return
        var left = row.inlayStart(textLeft, textRight, state.scrollX, 1) ?: return
        val top = row.top
        for (hint in hints) {
            val key =
                if (hint.count == 1) "editor.databench.usage" else "editor.databench.usage_count"
            val count = Component.translatable(key, hint.count).string
            val label = if (hints.size > 1) hint.link.label + "  " + count else count
            val right = left + metrics.width(label)
            if (right > textRight) break
            val marker = EditorNavigationMarker(left, top, right, top + lineHeight, hint.link)
            navigation += marker
            val hovered = marker.contains(mouseX, mouseY)
            extractor.text(
                font,
                label,
                left,
                top + baseline,
                if (hovered) ColorTokens.LINK else ColorTokens.CODE_VISION,
                false,
            )
            if (hovered) extractor.fill(
                left,
                top + baseline + font.lineHeight,
                right,
                top + baseline + font.lineHeight + 1,
                ColorTokens.LINK,
            )
            left = right + SpacingTokens.XL
        }
        if (context == null) return
        val available = textRight - left - SpacingTokens.L
        if (available < metrics.width("…") + spaceWidth) return
        val macro = if (state.settings.showMacroHints) state.analysis.macroHints[row.line] else null
        val display = when {
            metrics.width(context) <= available -> context
            macro != null -> font.ellipsize(macro, available)
            available < metrics.width("→ abc…") -> return
            else -> font.ellipsize(context, available)
        }
        val width = metrics.width(display) + SpacingTokens.L
        if (macro != null)
            navigation += EditorNavigationMarker(
                left,
                top,
                left + width,
                top + lineHeight,
                null,
                macro,
            )
        Surface.fill(extractor, left, top, width, lineHeight, ColorTokens.PANEL)
        extractor.text(
            font,
            display,
            left + SpacingTokens.S,
            top + baseline,
            ColorTokens.TEXT_SECONDARY,
            false,
        )
    }

    private fun drawTokenText(
        extractor: GuiGraphicsExtractor,
        viewModel: EditorViewModel,
        row: EditorRow,
        left: Int,
        spans: List<SemanticSpan>,
        linkRange: TextRange?,
        from: Int,
        to: Int,
    ) {
        if (from >= to) return
        val base = viewModel.controller.lineIndex().lineStart(row.line)
        val tokens = viewModel.tokensForLine(row.line)
        var cursor = base + from
        val limit = base + to
        var token = if (from == 0) 0 else tokens.binarySearch {
            if (it.range.end <= cursor) -1 else 1
        }.inv()
        var span = 0
        while (cursor < limit) {
            while (token < tokens.size && tokens[token].range.end <= cursor) token++
            while (span < spans.size && spans[span].range.end <= cursor) span++
            val lexical = tokens.getOrNull(token)
            val semantic = spans.getOrNull(span)
            val color: Int
            val stop: Int
            when {
                semantic != null && cursor in semantic.range -> {
                    color = if (semantic.range == linkRange) {
                        ColorTokens.LINK
                    } else {
                        EditorTokenPalette.color(semantic.kind)
                    }
                    stop = minOf(limit, semantic.range.end)
                }

                lexical != null && cursor in lexical.range -> {
                    color = if (lexical.range == linkRange) {
                        ColorTokens.LINK
                    } else {
                        EditorTokenPalette.color(lexical.kind)
                    }
                    stop = minOf(limit, lexical.range.end, semantic?.range?.start ?: limit)
                }

                else -> {
                    color = ColorTokens.CODE
                    stop = minOf(
                        limit,
                        lexical?.range?.start ?: limit,
                        semantic?.range?.start ?: limit,
                    )
                }
            }
            val value = row.layout.displayOf(cursor - base, stop - base)
            if (value.isNotEmpty() && value.isNotBlank()) {
                extractor.text(
                    font,
                    value,
                    left + row.layout.xOf(cursor - base),
                    row.top + baseline,
                    color,
                    false,
                )
            }
            cursor = stop
        }
    }

    private fun drawWhitespace(
        extractor: GuiGraphicsExtractor,
        row: EditorRow,
        state: EditorViewState,
        left: Int,
        textLeft: Int,
        textRight: Int,
        top: Int,
        from: Int,
        to: Int,
    ) {
        val mode = state.settings.whitespace
        if (mode == WhitespaceDisplay.NONE) return
        val layout = row.layout
        val text = layout.logical
        val lastContent =
            if (mode == WhitespaceDisplay.TRAILING) layout.lastContent else text.length
        var index = from
        while (index < to) {
            val character = text[index]
            if (character == ' ' || character == '\t') {
                val trailing = index > lastContent
                if (mode == WhitespaceDisplay.ALL ||
                    (mode == WhitespaceDisplay.TRAILING && trailing)
                ) {
                    val x = left + layout.xOf(index)
                    if (x in textLeft until textRight) {
                        val right = minOf(textRight, left + layout.xOf(index + 1))
                        val center = top + lineHeight / 2
                        if (character == '\t' && right - x > 3) {
                            extractor.fill(
                                x + 1,
                                center,
                                right - 1,
                                center + 1,
                                ColorTokens.TEXT_DISABLED,
                            )
                            extractor.fill(
                                right - 3,
                                center - 1,
                                right - 2,
                                center + 2,
                                ColorTokens.TEXT_DISABLED,
                            )
                        } else {
                            val dot = (x + right) / 2
                            extractor.fill(
                                dot,
                                center,
                                dot + 1,
                                center + 1,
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
            val column = index.columnOf(selection.caret)
            val row = rows.firstOrNull { it.line == line && it.contains(column) } ?: return@forEach
            val x = textLeft + row.layout.xOf(column) - row.shift - state.scrollX
            if (x !in textLeft until textRight) return@forEach
            val color = if (selection.id == primaryId) {
                ColorTokens.CARET
            } else {
                ColorTokens.TEXT_SECONDARY
            }
            extractor.fill(x, row.top, x + 1, row.top + lineHeight, color)
        }
        extractor.disableScissor()
    }

    private companion object {

        const val RIGHT_MARGIN = SpacingTokens.XXL

    }

}
