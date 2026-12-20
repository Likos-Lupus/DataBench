package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.WorkbenchRect
import top.likoslupus.databench.presentation.workbench.WorkspaceMessages

internal fun WorkbenchChrome.drawEmptyEditor(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rect: WorkbenchRect,
    mouseX: Int,
    mouseY: Int,
) {
    val message = when (val workspace = current.workspace) {
        is WorkspaceUiState.Failed -> WorkspaceMessages.error(workspace.error).toComponent()
        WorkspaceUiState.Invalidated ->
            Component.translatable("screen.databench.workspace.disconnected")

        WorkspaceUiState.Loading -> Component.translatable("screen.databench.workspace.loading")
        else -> null
    }
    if (message != null) {
        val text = font.ellipsize(message.string, rect.width - 16)
        extractor.text(
            font,
            text,
            rect.x + (rect.width - font.width(text)) / 2,
            rect.y + rect.height / 2 - font.lineHeight,
            ColorTokens.TEXT_SECONDARY,
            false,
        )
        return
    }
    val actions = listOf(
        ActionIds.NAVIGATION_SEARCH_EVERYWHERE,
        ActionIds.NAVIGATION_GO_TO_FILE,
        ActionIds.NAVIGATION_RECENT_FILES,
        ActionIds.NAVIGATION_FIND_ACTION,
        ActionIds.DATAPACK_NEW,
    ).mapNotNull { current.actionStates[it] }.filter { it.enabled }
            .take(rect.height / SizeTokens.TREE_ROW)
    val contentWidth = minOf(
        260,
        rect.width - 12,
        actions.maxOfOrNull {
            font.width(it.action.label.toComponent()) + font.width(it.shortcut.orEmpty()) + 42
        } ?: 0,
    )
    if (contentWidth < 48) return
    val left = rect.x + (rect.width - contentWidth) / 2
    var y = rect.y + (rect.height - actions.size * SizeTokens.TREE_ROW) / 2
    for (action in actions) {
        val hit = WorkbenchChrome.Hit(left, y, contentWidth, SizeTokens.TREE_ROW, action.id)
        drawHover(extractor, hit, mouseX, mouseY)
        val shortcut =
            action.shortcut.orEmpty().takeIf { font.width(it) < contentWidth / 2 }.orEmpty()
        val label = font.ellipsize(
            action.action.label.toComponent().string,
            contentWidth - font.width(shortcut) - 30
        )
        val top = y + (hit.h - font.lineHeight) / 2
        extractor.text(font, label, left + 8, top, ColorTokens.TEXT_SECONDARY, false)
        extractor.text(
            font,
            shortcut,
            left + hit.w - font.width(shortcut) - 8,
            top,
            ColorTokens.LINK,
            false,
        )
        emptyHits += hit
        y += hit.h
    }
}
