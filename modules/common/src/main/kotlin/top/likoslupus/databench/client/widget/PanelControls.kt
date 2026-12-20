package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.theme.Surface
import kotlin.math.roundToInt

internal fun Font.ellipsize(text: String, available: Int): String {
    if (available <= 0) return ""
    if (width(text) <= available) return text
    val remaining = available - width("…")
    return if (remaining < 0) "" else plainSubstrByWidth(text, remaining) + "…"
}

internal class HoverHint {

    private var content: String? = null
    private var since = 0L

    fun show(
        extractor: GuiGraphicsExtractor,
        font: Font,
        text: String?,
        mouseX: Int,
        mouseY: Int,
        scale: Float,
    ) {
        val now = System.nanoTime()
        if (content != text) {
            content = text
            since = now
        }
        if (text != null && now - since >= 450_000_000L) {
            extractor.setTooltipForNextFrame(
                font,
                font.split(Component.literal(text), (extractor.guiWidth() - 28).coerceIn(1, 360)),
                (mouseX * scale).roundToInt(),
                (mouseY * scale).roundToInt(),
            )
        }
    }

}

internal data class ScrollTrack(
    val right: Int,
    val top: Int,
    val height: Int,
    val visible: Int,
    val total: Int,
    val offset: Int,
) {

    val maximum = (total - visible).coerceAtLeast(0)
    val active = maximum > 0 && height > 1
    val thumbHeight = (height.toLong() * visible / total.coerceAtLeast(1)).toInt()
            .coerceIn(minOf(SpacingTokens.XXL, height / 2), height)
    private val travel = height - thumbHeight
    val thumbTop = top + (travel.toDouble() * offset.coerceIn(
        0,
        maximum
    ) / maximum.coerceAtLeast(1)).roundToInt()

    fun contains(x: Int, y: Int): Boolean =
        active && x in right - SpacingTokens.L..<right && y in top..<top + height

    fun positionAt(y: Int): Int =
        (((y - top).toDouble() / travel.coerceAtLeast(1)).coerceIn(0.0, 1.0) * maximum).roundToInt()

    fun draw(extractor: GuiGraphicsExtractor, hovered: Boolean) {
        if (!active) return
        val width = if (hovered) SpacingTokens.M else SpacingTokens.S
        Surface.fill(
            extractor,
            right - width - 1,
            thumbTop,
            width,
            thumbHeight,
            if (hovered) ColorTokens.TEXT_DISABLED else ColorTokens.SCROLLBAR,
        )
    }

}

internal class WheelSteps {

    private var pending = 0.0

    fun take(delta: Double): Int {
        if (!delta.isFinite()) return 0
        if (delta * pending < 0) pending = 0.0
        pending += delta
        val whole = pending.toInt()
        pending -= whole
        return whole
    }

}

internal class ScrollDrag {

    private var anchor: Int? = null

    fun start(track: ScrollTrack, x: Int, y: Int, update: (Int) -> Unit): Boolean {
        if (!track.contains(x, y)) return false
        val delta = y - track.thumbTop
        if (delta in 0..<track.thumbHeight) {
            anchor = delta
        } else {
            anchor = track.thumbHeight / 2
            move(track, y, update)
        }
        return true
    }

    fun move(track: ScrollTrack, y: Int, update: (Int) -> Unit): Boolean {
        val delta = anchor ?: return false
        update(track.positionAt(y - delta))
        return true
    }

    fun end(): Boolean {
        val active = anchor != null
        anchor = null
        return active
    }

}
