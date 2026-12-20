package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.editor.EditorLineLayout
import top.likoslupus.databench.client.render.FontMetricsCache
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.presentation.editor.CommandWikiLink
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.workbench.ConsoleSession
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import java.util.*

internal class ConsoleOutput(
    private val font: Font,
    private val session: ConsoleSession,
) {

    private data class Row(
        val line: EditorLineLayout,
        val base: Int,
        val from: Int,
        val to: Int,
        val color: Int,
        val command: Boolean,
    ) {

        val start get() = base + from

        val end get() = base + to

        fun xAt(offset: Int) =
            line.xOf((offset - base).coerceIn(from, to)) - line.xOf(from)

    }

    private val metrics = FontMetricsCache(font)
    private var cached = IdentityHashMap<ConsoleSession.Entry, List<EditorLineLayout>>()
    private var revision = -1L
    private var bounds = WorkbenchRect(0, 0, 0, 0)
    private val rows = ArrayList<Row>()
    private val text = StringBuilder()
    private var first = 0
    private var horizontal = 0
    private var widest = 0
    private var anchor = 0
    private var caret = 0
    private var selecting = false
    private val wheel = WheelSteps()
    private val drag = ScrollDrag()
    private var query = ""
    private var match = -1
    private val stride = font.lineHeight + 3

    private val left get() = bounds.x + 10 - horizontal

    private val available get() = (bounds.width - 22).coerceAtLeast(1)

    private val capacity get() = ((bounds.height - 2) / stride).coerceAtLeast(1)

    private val maximum get() = (rows.size - capacity).coerceAtLeast(0)

    private val track
        get() = ScrollTrack(bounds.right, bounds.y, bounds.height, capacity, rows.size, first)

    val following get() = first == maximum

    val noMatch get() = query.isNotEmpty() && match < 0

    val wrap get() = session.wrap

    fun place(rect: WorkbenchRect) {
        val bottom = following
        val resized = bounds.width != rect.width
        bounds = rect
        if (resized || revision != session.revision) rebuild(resized)
        first = if (bottom) maximum else first.coerceAtMost(maximum)
    }

    fun toggleWrap() {
        session.wrap = !wrap
        revision = -1L
        place(bounds)
    }

    private fun rebuild(resized: Boolean) {
        val top = rows.getOrNull(first)
        val previous = cached
        val entries = session.entries
        val shifted = previous.isNotEmpty() &&
                entries.firstOrNull()?.let {
                    previous[it]?.firstOrNull()
                } !== rows.firstOrNull()?.line
        val append = !resized && revision >= 0 && !shifted &&
                (entries.size - previous.size).toLong() == session.revision - revision
        val start = if (append) previous.size else 0
        if (!append) {
            cached = IdentityHashMap()
            rows.clear()
            widest = 0
            text.clear()
        }
        val previousLength = text.length
        for (entryIndex in start until entries.size) {
            val entry = entries[entryIndex]
            val lines = previous[entry] ?: entry.text.toComponent().string.lines().map {
                EditorLineLayout.build(it, 4, metrics.width(" "), metrics::width)
            }
            cached[entry] = lines
            val color = when (entry.severity) {
                MessageSeverity.WARNING -> ColorTokens.WARNING
                MessageSeverity.ERROR -> ColorTokens.ERROR
                MessageSeverity.INFO ->
                    if (entry.command) ColorTokens.SYNTAX_COMMAND else ColorTokens.CODE
            }
            for (line in lines) {
                if (rows.isNotEmpty()) text.append('\n')
                val cuts = line.wrapStarts(if (wrap) available else Int.MAX_VALUE, atWords = true)
                for (i in cuts.indices) {
                    val until = cuts.getOrNull(i + 1) ?: line.logical.length
                    if (top?.line === line && top.from in cuts[i]..until) first = rows.size
                    rows += Row(line, text.length, cuts[i], until, color, entry.command)
                }
                widest = maxOf(widest, line.width)
                text.append(line.logical)
            }
        }
        if (shifted) {
            resetSelection()
            match = -1
        }
        if (match < 0 && query.isNotEmpty()) {
            match = text.indexOf(
                query,
                (previousLength - query.length + 1).coerceAtLeast(0),
                ignoreCase = true
            )
        }
        horizontal = horizontal.coerceIn(0, maxHorizontal())
        revision = session.revision
    }

    fun end() {
        first = maximum
        horizontal = 0
    }

    private fun maxHorizontal() =
        if (wrap) 0 else (widest - available).coerceAtLeast(0)

    fun page(direction: Int) {
        first = (first + direction * capacity).coerceIn(0, maximum)
    }

    fun scroll(dx: Double, dy: Double, shift: Boolean) {
        if (!wrap && (shift || dx != 0.0)) {
            horizontal =
                (horizontal - wheel.take((if (shift) dy else dx) * 28)).coerceIn(0, maxHorizontal())
        } else {
            first = (first - wheel.take(dy * 3)).coerceIn(0, maximum)
        }
    }

    fun find(value: String, direction: Int = 0) {
        query = value
        if (value.isEmpty()) {
            match = -1
            return
        }
        match = if (direction < 0) {
            text.lastIndexOf(value, match - 1, ignoreCase = true).takeIf { it >= 0 }
                ?: text.lastIndexOf(value, ignoreCase = true)
        } else {
            val start = if (direction == 0 || match < 0) 0 else match + value.length
            text.indexOf(value, start, ignoreCase = true).takeIf { it >= 0 }
                ?: text.indexOf(value, ignoreCase = true)
        }
        if (match < 0) return
        val index = rows.indexOfLast { it.start <= match }
        first = (index - capacity / 2).coerceIn(0, maximum)
        horizontal = (rows[index].xAt(match) - available / 3).coerceIn(0, maxHorizontal())
    }

    fun resetSelection() {
        anchor = 0
        caret = 0
        selecting = false
    }

    fun selectAll() {
        anchor = 0
        caret = text.length
    }

    fun selected(): String =
        text.substring(minOf(anchor, caret), maxOf(anchor, caret))

    private fun row(y: Int): Row? {
        val index = (y - bounds.y - 2).coerceAtLeast(0) / stride
        return if (index < capacity) rows.getOrNull(first + index) else null
    }

    private fun offset(x: Int, y: Int): Int {
        val row = row(y) ?: return text.length
        return row.base + row.line.offsetAtX(x - left + row.line.xOf(row.from))
                .coerceIn(row.from, row.to)
    }

    fun click(x: Int, y: Int, doubleClick: Boolean) {
        if (drag.start(track, x, y) { first = it }) return
        if (doubleClick) {
            val row = row(y) ?: return
            anchor = row.base
            caret = row.base + row.line.logical.length
        } else {
            anchor = offset(x, y)
            caret = anchor
            selecting = true
        }
    }

    fun lineAt(y: Int) =
        row(y)?.line?.logical

    fun commandAt(x: Int, y: Int): ConsoleLink? {
        if (!bounds.contains(x, y) || track.contains(x, y)) return null
        val row = row(y)?.takeIf { it.command } ?: return null
        for (link in CommandWikiLink.inCommand(row.line.logical)) {
            val start = left + row.xAt(row.base + link.range.start)
            val end = left + row.xAt(row.base + link.range.end)
            if (x in start..<end) {
                val bottom =
                    bounds.y + 2 + ((y - bounds.y - 2).coerceAtLeast(0) / stride + 1) * stride
                return ConsoleLink(link, maxOf(bounds.x, start), minOf(bounds.right, end), bottom)
            }
        }
        return null
    }

    fun drag(x: Int, y: Int): Boolean {
        if (drag.move(track, y) { first = it }) return true
        if (!selecting) return false
        if (y < bounds.y) first = (first - 1).coerceAtLeast(0)
        if (y >= bounds.bottom) first = (first + 1).coerceAtMost(maximum)
        caret = offset(x, y.coerceIn(bounds.y, bounds.y + capacity * stride - 1))
        return true
    }

    fun release() {
        drag.end()
        selecting = false
    }

    fun render(g: GuiGraphicsExtractor, mx: Int, my: Int) {
        place(bounds)
        g.enableScissor(bounds.x, bounds.y, bounds.right, bounds.bottom)
        if (rows.isEmpty()) {
            font.split(Component.translatable("console.databench.empty"), available)
                    .take(capacity)
                    .forEachIndexed { i, line ->
                        g.text(
                            font,
                            line,
                            left,
                            bounds.y + 5 + i * stride,
                            ColorTokens.TEXT_SECONDARY,
                            false,
                        )
                    }
        }
        for (i in 0 until capacity) {
            val row = rows.getOrNull(first + i) ?: break
            val y = bounds.y + 2 + i * stride
            fun mark(start: Int, end: Int, color: Int) {
                if (start < row.end && end > row.start && start < end) {
                    g.fill(left + row.xAt(start), y, left + row.xAt(end), y + stride, color)
                }
            }
            if (match >= 0) mark(match, match + query.length, ColorTokens.ACTIVE_SEARCH_MATCH)
            mark(minOf(anchor, caret), maxOf(anchor, caret), ColorTokens.TEXT_SELECTION)
            g.text(font, row.line.displayOf(row.from, row.to), left, y + 2, row.color, false)
        }
        track.draw(g, track.contains(mx, my))
        g.disableScissor()
    }

}
