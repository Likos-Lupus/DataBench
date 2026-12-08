package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.NavigationBarPosition
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import top.likoslupus.databench.presentation.workbench.WorkbenchRects

internal fun WorkbenchChrome.drawBreadcrumbs(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    when (current.layout.navigationBar) {
        NavigationBarPosition.TOP -> rects.breadcrumbs?.let { bar ->
            extractor.fill(
                bar.x, bar.y,
                bar.right, bar.bottom,
                ColorTokens.PANEL_SECONDARY
            )
            extractor.fill(

                bar.x, bar.y,
                bar.right, bar.y + 1,
                ColorTokens.BORDER
            )
            drawSegments(
                extractor,
                bar,
                bar.right - SpacingTokens.S,
                mouseX, mouseY
            )
        }

        NavigationBarPosition.STATUS -> drawSegments(
            extractor,
            rects.status,
            rects.status.x + rects.status.width / 2,
            mouseX,
            mouseY,
        )

        NavigationBarPosition.HIDDEN -> Unit
    }
}

internal fun WorkbenchChrome.drawSegments(
    extractor: GuiGraphicsExtractor,
    bar: WorkbenchRect,
    maxX: Int,
    mouseX: Int,
    mouseY: Int,
) {
    val segments = breadcrumbs()
    if (segments.isEmpty())
        return

    val mid = bar.y + (bar.height - font.lineHeight) / 2
    var cursor = bar.x + SpacingTokens.L
    var shown = 0
    val totalWidth = segments.sumOf { font.width(it.label) } + (segments.size - 1) * 14
    if (totalWidth > maxX - cursor) {
        extractor.text(font, "…", cursor, mid, ColorTokens.TEXT_DISABLED)
        cursor += 10
        shown = (segments.size - 2).coerceAtLeast(0)
    }
    segments.drop(shown).forEachIndexed { index, segment ->
        val labelWidth = font.width(segment.label)
        if (cursor + labelWidth > maxX) return@forEachIndexed
        val hit = WorkbenchChrome.Hit(
            cursor - 2,
            bar.y,
            labelWidth + 4,
            bar.height,
            null,
            segment = segment
        )
        if (hit.contains(mouseX, mouseY)) {
            extractor.fill(
                hit.x,
                hit.y + 1,
                hit.x + hit.w,
                hit.y + hit.h - 1,
                ColorTokens.HOVER
            )
        }
        extractor.text(
            font,
            segment.label,
            cursor,
            mid,
            if (segment.isFile) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
        )
        breadcrumbHits += hit
        cursor += labelWidth
        if (index < segments.size - 1) {
            IconRenderer.draw(
                extractor,
                ActionIcon.CHEVRON_RIGHT,
                cursor + 1,
                mid - SizeTokens.ICON_SMALL / 2 + 1,
                SizeTokens.ICON_SMALL,
            )
            cursor += 14
        }
    }
}

internal fun WorkbenchChrome.drawStatus(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    val bar = rects.status
    extractor.fill(
        bar.x, bar.y,
        bar.right, bar.bottom,
        ColorTokens.PANEL_SECONDARY
    )
    extractor.fill(
        bar.x, bar.y,
        bar.right, bar.y + 1,
        ColorTokens.BORDER
    )
    val status = current.status
    val mid = bar.y + (bar.height - font.lineHeight) / 2

    if (current.layout.navigationBar != NavigationBarPosition.STATUS) {
        var left = bar.x + SpacingTokens.L

        fun leftStatus(text: String, color: Int = ColorTokens.TEXT_SECONDARY) {
            if (text.isEmpty())
                return

            extractor.text(font, text, left, mid, color)
            left += font.width(text) + SpacingTokens.M
        }

        if (status.busy) {
            leftStatus(
                Component.translatable("screen.databench.working").string,
                ColorTokens.ACCENT,
            )
        }

        if (status.readOnly) {
            leftStatus("RO", ColorTokens.TEXT_PRIMARY)
        }
    }

    val right = buildString {
        append("Ln ${status.line}, Col ${status.column}")
        if (status.selectionCount > 1) {
            append("  ")
            append(
                Component.translatable(
                    "status.databench.carets",
                    status.selectionCount,
                ).string
            )
        }
        if (status.selectionLength > 0) {
            append("  Sel ${status.selectionLength}")
        }
        status.language?.let { append("  $it") }
        append("  ${status.encoding}")
        append("  ${status.lineEndings}")
        append("  ${status.profile}")
        if (status.readOnly) {
            append("  RO")
        }
        if (status.dirty) {
            append("  ${Component.translatable("status.databench.modified").string}")
        }
    }
    val rightLeft = bar.right - SpacingTokens.L - font.width(right)
    extractor.text(font, right, rightLeft, mid, ColorTokens.TEXT_SECONDARY)

    var cursor = rightLeft - SpacingTokens.M
    fun rightStatus(
        text: String,
        action: ActionId,
    ) {
        if (text.isEmpty()) return
        val width = font.width(text)
        val left = cursor - width
        if (left < bar.x + bar.width / 2) return
        val hit = WorkbenchChrome.Hit(left - 2, bar.y, width + 4, bar.height, action)
        if (hit.contains(mouseX, mouseY)) {
            extractor.fill(
                hit.x,
                hit.y + 1,
                hit.x + hit.w,
                hit.y + hit.h - 1,
                ColorTokens.HOVER
            )
            extractor.text(
                font,
                text,
                left, mid,
                ColorTokens.TEXT_PRIMARY
            )
        } else {
            extractor.text(
                font,
                text,
                left, mid,
                ColorTokens.TEXT_SECONDARY
            )
        }
        statusHits += hit
        cursor = left - SpacingTokens.M
    }

    val serverLabel = when (status.server) {
        "Integrated" -> Component.translatable("status.databench.server.integrated").string
        "Disconnected" -> Component.translatable("status.databench.server.disconnected").string
        else -> status.server
    }
    rightStatus(serverLabel, ActionIds.TOOLWINDOW_RUN)
    rightStatus(status.indexing.toComponent().string, ActionIds.TOOLWINDOW_PROBLEMS)
}
