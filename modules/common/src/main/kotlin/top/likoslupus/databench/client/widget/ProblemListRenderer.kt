package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.MessageSeverity

internal fun drawProblemRow(
    extractor: GuiGraphicsExtractor,
    font: Font,
    row: ToolWindowRow,
    x: Int,
    top: Int,
    width: Int,
    height: Int,
    hovered: Boolean,
): String? {
    val group = row.problemGroup
    val child = row.id != null
    val label = row.label.toComponent().string
    val detail = row.detail.orEmpty()
    val suffix = row.suffix?.toComponent()?.string.orEmpty()
    val size = SizeTokens.ICON_NORMAL
    val iconY = top + (height - size) / 2
    val textY = top + (height - font.lineHeight) / 2
    val left = x + SpacingTokens.L
    val iconX = left + when {
        group != null -> size
        child -> if (width < 180) size else 2 * size
        else -> SpacingTokens.S
    }
    if (group != null && row.enabled) {
        val arrow = if (row.collapsed) ActionIcon.CHEVRON_RIGHT else ActionIcon.CHEVRON_DOWN
        IconRenderer.draw(extractor, arrow, left, iconY)
    }
    val icon = row.icon ?: when {
        group != null -> IconRenderer.fileIcon(label)
        row.severity == MessageSeverity.ERROR -> ActionIcon.ERROR
        row.severity == MessageSeverity.WARNING -> ActionIcon.WARNING
        else -> ActionIcon.INFO
    }
    IconRenderer.draw(extractor, icon, iconX, iconY)

    val textX = iconX + size + SpacingTokens.M
    val available = (x + width - SpacingTokens.XL - textX).coerceAtLeast(0)
    val tail = when {
        font.width(suffix) <= available / 2 -> suffix
        child -> font.ellipsize(suffix.substringBeforeLast(":", suffix), available / 2)
        else -> font.ellipsize(suffix.substringBefore(' '), available / 2)
    }
    val gap = SpacingTokens.L
    val budget = available - if (tail.isEmpty()) 0 else font.width(tail) + gap
    val text = font.ellipsize(label, budget)
    val color = if (child || group != null) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY
    extractor.text(font, text, textX, textY, color, false)
    var nextX = textX + font.width(text) + gap
    val subtitle = if (child) "" else font.ellipsize(detail, budget - (nextX - textX))
    if (subtitle.isNotBlank()) {
        extractor.text(font, subtitle, nextX, textY, ColorTokens.TEXT_SECONDARY, false)
        nextX += font.width(subtitle) + gap
    }
    if (tail.isNotBlank()) {
        extractor.text(font, tail, nextX, textY, ColorTokens.TEXT_SECONDARY, false)
    }
    if (!hovered || (text == label && subtitle == detail && tail == suffix)) return null
    return listOf(label, detail, suffix).filter { it.isNotBlank() }.joinToString("  ")
}
