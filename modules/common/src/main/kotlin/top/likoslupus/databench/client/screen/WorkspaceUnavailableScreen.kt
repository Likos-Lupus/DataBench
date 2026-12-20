package top.likoslupus.databench.client.screen

import net.minecraft.network.chat.Component
import top.likoslupus.databench.presentation.action.ActionIcon

class WorkspaceUnavailableScreen(
    reason: Reason,
    detail: String? = null,
    private val uiScale: Float = 1f,
) : WorkspaceMessageScreen(
    Component.translatable("screen.databench.workspace.title"),
    Component.translatable(reason.key),
    null,
    if (reason == Reason.ERROR) ActionIcon.ERROR else ActionIcon.WORKSPACE,
    detail,
) {

    enum class Reason(val key: String) {

        NO_WORLD("screen.databench.workspace.no_world"),
        CONNECTING("screen.databench.workspace.connecting"),
        REMOTE_SERVER("screen.databench.workspace.remote"),
        ERROR("screen.databench.workspace.error"),

    }

    override fun requestedUiScale() =
        uiScale

    override fun isPauseScreen(): Boolean = false

}
