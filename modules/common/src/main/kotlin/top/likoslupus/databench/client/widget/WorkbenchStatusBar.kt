package top.likoslupus.databench.client.widget

import com.mojang.blaze3d.platform.cursor.CursorTypes
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.NavigationBarPosition
import top.likoslupus.databench.presentation.workbench.WorkbenchRects

internal fun WorkbenchChrome.drawBreadcrumbs(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    val bar = when (current.layout.navigationBar) {
        NavigationBarPosition.TOP -> rects.breadcrumbs ?: return
        NavigationBarPosition.STATUS -> rects.status
        NavigationBarPosition.HIDDEN -> return
    }
    val top = bar == rects.breadcrumbs
    if (top) extractor.fill(bar.x, bar.y, bar.right, bar.bottom, ColorTokens.PANEL)
    val end = if (top) bar.right else statusStart
    val segments = breadcrumbs()
    val mid = bar.y + bar.height / 2
    var left = bar.x + SpacingTokens.M
    var room = end - left - SpacingTokens.M
    if (segments.isEmpty() || room < 32) return
    val labelLimit = minOf(168, (room / 3).coerceAtLeast(64))
    fun labelAt(index: Int) =
        font.ellipsize(segments[index].label, minOf(labelLimit, room - 24))

    var first = segments.lastIndex
    var required = font.width(labelAt(first)) + 24
    while (first > 0) {
        val extra = font.width(labelAt(first - 1)) + 40
        if (required + extra > room) break
        required += extra
        first--
    }
    for (i in first..segments.lastIndex) {
        val segment = segments[i]
        val label = labelAt(i)
        val hit = WorkbenchChrome.Hit(
            left,
            bar.y + 2,
            font.width(label) + 24,
            bar.height - 4,
            null,
            segment,
        )
        drawHover(extractor, hit, mouseX, mouseY)
        if (hit.contains(mouseX, mouseY)) extractor.requestCursor(CursorTypes.POINTING_HAND)
        if (label != segment.label && hit.contains(mouseX, mouseY)) {
            extractor.setTooltipForNextFrame(
                font,
                Component.literal(segment.label),
                (mouseX * uiScale()).toInt(),
                (mouseY * uiScale()).toInt(),
            )
        }
        val icon = segment.target?.icon ?: when {
            segment.path == null -> ActionIcon.WORKSPACE
            segment.path.isPackRoot -> ActionIcon.PACK
            segment.isFile -> IconRenderer.fileIcon(segment.label)
            else -> ActionIcon.FOLDER
        }
        IconRenderer.draw(extractor, icon, left + 2, mid - 8)
        extractor.text(
            font,
            label,
            left + 20,
            mid - font.lineHeight / 2,
            if (segment.isFile || i == segments.lastIndex) {
                ColorTokens.TEXT_PRIMARY
            } else {
                ColorTokens.TEXT_SECONDARY
            },
            false,
        )
        breadcrumbHits += hit
        if (i < segments.lastIndex) {
            IconRenderer.draw(extractor, ActionIcon.CHEVRON_RIGHT, left + hit.w, mid - 8)
        }
        left += hit.w + 16
        room -= hit.w + 16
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
    val status = current.status
    val mid = bar.y + bar.height / 2
    extractor.fill(bar.x, bar.y, bar.right, bar.bottom, ColorTokens.PANEL)
    extractor.fill(bar.x, bar.y, bar.right, bar.y + 1, ColorTokens.BORDER)
    var cursor = bar.right - SpacingTokens.M
    val limit =
        if (current.layout.navigationBar == NavigationBarPosition.STATUS) bar.width / 3 else 0

    fun item(text: String, action: ActionId? = null, color: Int = ColorTokens.TEXT_SECONDARY) {
        val w = font.width(text) + SpacingTokens.XL
        if (text.isBlank() || cursor - w < limit) return
        cursor -= w
        val hit = WorkbenchChrome.Hit(cursor, bar.y + 2, w, bar.height - 4, action)
        if (action != null) {
            drawHover(extractor, hit, mouseX, mouseY)
            statusHits += hit
        }
        extractor.text(
            font,
            text,
            cursor + SpacingTokens.M,
            mid - font.lineHeight / 2,
            color,
            false,
        )
    }
    if (current.activeDocumentId != null) {
        if (status.readOnly) {
            cursor -= 20
            IconRenderer.draw(extractor, ActionIcon.LOCK, cursor, mid - 8)
        }
        if (status.dirty)
            item(
                Component.translatable("status.databench.modified").string,
                ActionIds.FILE_SAVE_ALL,
                ColorTokens.LINK,
            )
        item("${status.line}:${status.column}", color = ColorTokens.TEXT_PRIMARY)
        if (status.selectionCount > 1)
            item(Component.translatable("status.databench.carets", status.selectionCount).string)
        if (status.selectionLength > 0)
            item(Component.translatable("status.databench.selected", status.selectionLength).string)
        status.language?.let { item(it, ActionIds.TOOLWINDOW_STRUCTURE) }
        item(status.encoding)
        item(status.lineEndings)
    }
    if (status.busy)
        item(Component.translatable("screen.databench.working").string, color = ColorTokens.LINK)
    val problems = current.problems
    if (problems.errorCount > 0 || problems.warningCount > 0) {
        val key = if (problems.items.size == 1) {
            "status.databench.problem"
        } else {
            "status.databench.problems"
        }
        item(
            Component.translatable(key, problems.items.size).string,
            ActionIds.TOOLWINDOW_PROBLEMS,
            if (problems.errorCount > 0) ColorTokens.ERROR else ColorTokens.WARNING,
        )
    }
    item(status.profile, ActionIds.TOOLWINDOW_DATAPACK)
    val server = when (status.server) {
        "Integrated" -> Component.translatable("status.databench.server.integrated").string
        "Disconnected" -> Component.translatable("status.databench.server.disconnected").string
        else -> status.server
    }
    item(server, ActionIds.TOOLWINDOW_RUN)
    if (status.indexing.key != "status.databench.indexing.unavailable") {
        item(status.indexing.toComponent().string, ActionIds.TOOLWINDOW_PROBLEMS)
    }
    statusStart = cursor
}
