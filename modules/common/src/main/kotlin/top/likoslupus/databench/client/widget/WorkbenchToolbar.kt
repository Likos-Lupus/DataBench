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
import top.likoslupus.databench.presentation.workbench.WorkbenchRects

internal fun WorkbenchChrome.drawToolbar(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    val bar = rects.toolbar
    extractor.fill(bar.x, bar.y, bar.right, bar.bottom, ColorTokens.TOOLBAR)
    extractor.fill(bar.x, bar.bottom - 1, bar.right, bar.bottom, ColorTokens.BORDER)
    val size = minOf(bar.height - SpacingTokens.L, SizeTokens.TOOLBAR_BUTTON)
    val middle = bar.y + bar.height / 2
    val y = middle - size / 2
    val gap = SpacingTokens.XS
    val menu = WorkbenchChrome.Hit(SpacingTokens.M, y, size, size, WorkbenchChrome.MENU_ACTION)
    val hits = ArrayList<WorkbenchChrome.Hit>()
    fun button(hit: WorkbenchChrome.Hit, icon: ActionIcon, caption: String? = null) {
        val action = current.actionStates[hit.action]
        val enabled = action?.enabled != false
        if (enabled) {
            hits += hit
            drawHover(extractor, hit, mouseX, mouseY)
        }
        val iconLeft = hit.x + (size - SizeTokens.ICON_NORMAL) / 2
        IconRenderer.draw(
            extractor,
            icon,
            iconLeft,
            middle - 8,
            tint = if (enabled) -1 else ColorTokens.DISABLED_ICON,
        )
        if (caption != null) {
            extractor.text(
                font,
                caption,
                hit.x + size,
                middle - font.lineHeight / 2,
                ColorTokens.TEXT_PRIMARY,
                false,
            )
            IconRenderer.draw(
                extractor,
                ActionIcon.CHEVRON_DOWN,
                hit.x + hit.w - 18,
                middle - 6,
                SizeTokens.ICON_SMALL,
            )
        }
        if (hit.contains(mouseX, mouseY)) {
            val hint = listOfNotNull(
                action?.action?.label?.toComponent()?.string
                    ?: Component.translatable("screen.databench.menu").string,
                action?.shortcut,
                action?.availability?.reason?.toComponent()?.string,
            ).joinToString("  ")
            extractor.setTooltipForNextFrame(
                font,
                Component.literal(hint),
                (mouseX * uiScale()).toInt(),
                (mouseY * uiScale()).toInt(),
            )
        }
    }
    button(menu, ActionIcon.MENU)
    val left = menu.x + size + gap
    var right = bar.right - SpacingTokens.M
    fun action(id: ActionId, icon: ActionIcon) {
        if (id !in current.actionStates || right - size < left + size * 2) return
        right -= size
        button(WorkbenchChrome.Hit(right, y, size, size, id), icon)
        if (id == ActionIds.NOTIFICATIONS && current.notifications.unread > 0) {
            extractor.fill(right + size - 9, y + 2, right + size - 3, y + 8, ColorTokens.PANEL)
            extractor.fill(right + size - 8, y + 3, right + size - 4, y + 7, ColorTokens.ACCENT)
        }
        right -= gap
    }
    action(ActionIds.SETTINGS_OPEN, ActionIcon.SETTINGS)
    action(ActionIds.NOTIFICATIONS, ActionIcon.BELL)
    action(ActionIds.NAVIGATION_SEARCH_EVERYWHERE, ActionIcon.SEARCH)
    action(ActionIds.FILE_SAVE_ALL, ActionIcon.SAVE)
    if (right - left >= size * 4) {
        right -= SpacingTokens.M
        extractor.fill(right, middle - 8, right + 1, middle + 8, ColorTokens.BORDER_STRONG)
        right -= SpacingTokens.M
        action(ActionIds.DATAPACK_RUN_FUNCTION, ActionIcon.RUN)
        action(ActionIds.DATAPACK_RELOAD, ActionIcon.REFRESH)
        action(ActionIds.DATAPACK_VALIDATE, ActionIcon.CHECK)
    }
    if (right - left >= size) {
        val text = font.ellipsize(current.workspaceName, right - left - size - 24)
                .takeIf(String::isNotBlank)
        val w = size + if (text != null) font.width(text) + 24 else 0
        button(
            WorkbenchChrome.Hit(left, y, w, size, ActionIds.WORKSPACE_OPEN),
            ActionIcon.WORKSPACE,
            text,
        )
    }
    toolbarHits = hits
}
