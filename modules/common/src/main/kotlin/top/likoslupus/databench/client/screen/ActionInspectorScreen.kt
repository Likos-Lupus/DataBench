package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.client.widget.ToolWindowList
import top.likoslupus.databench.client.widget.ToolWindowRow
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class ActionInspectorScreen(
    private val viewModel: WorkbenchViewModel,
    back: Screen,
) : IdeDialog(
    Component.translatable("screen.databench.actions"),
    back,
    660,
    450,
    ActionIcon.STRUCTURE,
) {

    private var query = ""
    private lateinit var list: ToolWindowList

    override fun layoutPage() {
        super.layoutPage()
        val field = inputField(contentX, contentY, contentWidth, title, ActionIcon.SEARCH) {
            setMaxLength(128)
        }
        field.placeholder = Component.translatable("screen.databench.search.actions")
        val offset = IdeField.HEIGHT + SpacingTokens.M
        if (!::list.isInitialized) {
            list = ToolWindowList(
                contentX,
                contentY + offset,
                contentWidth,
                contentHeight - offset,
                ::rows,
                UiText("screen.databench.actions.empty"),
                font,
                onActivate = {},
                uiScale = { appliedUiScale },
            )
        }
        list.x = contentX
        list.y = contentY + offset
        list.setWidth(contentWidth)
        list.setHeight(contentHeight - offset)
        addRenderableWidget(list)
        field.setResponder {
            query = it
            list.setRowsProvider(::rows)
        }
        footer(Component.translatable("gui.done"), ::onClose, cancel = false)
        setInitialFocus(field)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (focused is IdeField) {
            when (event.key()) {
                GLFW.GLFW_KEY_DOWN,
                GLFW.GLFW_KEY_UP,
                GLFW.GLFW_KEY_PAGE_DOWN,
                GLFW.GLFW_KEY_PAGE_UP ->
                    return list.keyPressed(event)
            }
        }
        return super.keyPressed(event)
    }

    private fun rows(): List<ToolWindowRow> =
        viewModel.state.actionStates.values.mapNotNull {
            val label = it.action.label.toComponent().string
            val detail = listOfNotNull(
                it.shortcut,
                it.availability.reason?.toComponent()?.string
            ).joinToString("  ")
            val id = it.id.value
            if (!"$id $label $detail".contains(query, ignoreCase = true)) return@mapNotNull null
            ToolWindowRow(
                label = UiText.literal("$label  $id"),
                detail = detail,
                icon = it.action.icon,
                enabled = it.enabled,
            )
        }

}
