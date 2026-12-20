package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.ScrollDrag
import top.likoslupus.databench.client.widget.ScrollTrack
import top.likoslupus.databench.client.widget.WheelSteps
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal abstract class ActivityScreen(
    titleKey: String,
    private val icon: ActionIcon,
    back: DataBenchScreen,
    protected val model: WorkbenchViewModel,
) : ScaledScreen(Component.translatable(titleKey), back) {

    protected data class Line(val text: String, val color: Int, val icon: ActionIcon? = null)

    private data class Row(val line: Line, val text: String, val first: Boolean)

    protected abstract val contentRevision: Long
    protected abstract val emptyKey: String

    protected abstract fun lines(): List<Line>

    protected abstract fun clearHistory()

    private var rendered = Long.MIN_VALUE
    private var rows = emptyList<Row>()
    private var offset = 0
    private val drag = ScrollDrag()
    private val wheel = WheelSteps()

    private val track
        get() = ScrollTrack(width, top, capacity * ROW, capacity, rows.size, maxOffset - offset)

    private val capacity get() = ((height - 56) / ROW).coerceAtLeast(1)

    private val maxOffset get() = (rows.size - capacity).coerceAtLeast(0)

    private val top get() = (height - 10 - capacity * ROW).coerceAtLeast(42)

    override fun layoutPage() {
        drag.end()
        rendered = Long.MIN_VALUE
        val clear = Component.translatable("screen.databench.clearHistory")
        val size = font.width(clear) + 24
        addRenderableWidget(FlatButton(width - size - 48, 8, size, 24, clear, font, ::clearHistory))
        addRenderableWidget(
            FlatButton(
                width - 34,
                8,
                24,
                24,
                Component.translatable("gui.close"),
                font,
                ::onClose,
                icon = ActionIcon.CLOSE,
                showBackground = false,
            )
        )
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, 40, ColorTokens.PANEL)
        extractor.fill(0, 39, width, 40, ColorTokens.BORDER_STRONG)
        IconRenderer.draw(extractor, icon, 14, 12)
        extractor.text(font, title, 40, 16, ColorTokens.TEXT_PRIMARY, false)
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        if (rendered != contentRevision) {
            val previous = rows.size
            rows = lines().flatMap { line ->
                font.split(Component.literal(line.text), width - 68).mapIndexed { index, sequence ->
                    val text = buildString {
                        sequence.accept { _, _, codePoint ->
                            appendCodePoint(codePoint)
                            true
                        }
                    }
                    Row(line, text, first = index == 0)
                }
            }
            if (offset > 0 && rendered != Long.MIN_VALUE) offset += rows.size - previous
            offset = offset.coerceIn(0, maxOffset)
            rendered = contentRevision
        }
        if (rows.isEmpty()) {
            val help = font.split(Component.translatable(emptyKey), width - 64)
            val stride = font.lineHeight + 4
            val first = (height + 40 - help.size * stride) / 2
            help.forEachIndexed { i, line ->
                extractor.text(
                    font,
                    line,
                    (width - font.width(line)) / 2,
                    first + i * stride,
                    ColorTokens.TEXT_SECONDARY,
                    false,
                )
            }
            return
        }
        val first = maxOffset - offset
        for (i in 0 until capacity) {
            val row = rows.getOrNull(first + i) ?: break
            val y = top + i * ROW
            if (mouseY in y until y + ROW)
                extractor.fill(6, y, width - 9, y + ROW, ColorTokens.HOVER)
            if (row.first) row.line.icon?.let { IconRenderer.draw(extractor, it, 14, y + 2) }
            extractor.text(
                font,
                row.text,
                40,
                y + (ROW - font.lineHeight) / 2,
                row.line.color,
                false,
            )
        }
        track.draw(extractor, track.contains(mouseX, mouseY))
    }

    override fun pageDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        drag.move(track, event.y().toInt()) { offset = maxOffset - it } ||
                super.pageDragged(event, dragX, dragY)

    override fun pageReleased(event: MouseButtonEvent): Boolean =
        drag.end() || super.pageReleased(event)

    override fun pageClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            drag.start(track, event.x().toInt(), event.y().toInt()) { offset = maxOffset - it }
        )
            return true
        val line = event.y().toInt() - top
        if (line in 0 until capacity * ROW &&
            (doubleClick || event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT)
        ) {
            val row = rows.getOrNull(maxOffset - offset + line / ROW) ?: return false
            minecraft.keyboardHandler.clipboard = row.line.text
            return true
        }
        return super.pageClicked(event, doubleClick)
    }

    override fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        if (scrollY == 0.0) return false
        offset = (offset + wheel.take(scrollY) * 3).coerceIn(0, maxOffset)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.key()) {
            GLFW.GLFW_KEY_PAGE_UP -> offset = (offset + capacity).coerceAtMost(maxOffset)
            GLFW.GLFW_KEY_PAGE_DOWN -> offset = (offset - capacity).coerceAtLeast(0)
            GLFW.GLFW_KEY_L -> {
                if (event.modifiers() != GLFW.GLFW_MOD_CONTROL) return super.keyPressed(event)
                clearHistory()
            }

            else -> return super.keyPressed(event)
        }
        return true
    }

    private companion object {

        const val ROW = 20

    }

}

internal class NotificationScreen(back: DataBenchScreen, model: WorkbenchViewModel) :
    ActivityScreen("action.databench.notifications", ActionIcon.BELL, back, model) {

    private val time = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

    override val contentRevision get() = model.state.notifications.entries.lastOrNull()?.id ?: 0L

    override val emptyKey = "notification.databench.empty"

    override fun clearHistory() =
        model.clearNotifications()

    override fun lines(): List<Line> =
        model.state.notifications.entries.map { entry ->
            val prefix = time.format(Instant.ofEpochMilli(entry.timestampMillis))
            val body =
                listOfNotNull(entry.message.toComponent().string, entry.detail).joinToString("   ")
            val (color, icon) = when (entry.severity) {
                MessageSeverity.INFO -> ColorTokens.TEXT_PRIMARY to ActionIcon.INFO
                MessageSeverity.WARNING -> ColorTokens.WARNING to ActionIcon.WARNING
                MessageSeverity.ERROR -> ColorTokens.ERROR to ActionIcon.ERROR
            }
            Line("$prefix   $body", color, icon)
        }

    override fun onClose() {
        model.markNotificationsRead()
        super.onClose()
    }

}
