package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.presentation.action.ActionIcon

class ConfirmActionScreen(
    title: Component,
    message: Component,
    private val confirmLabel: Component = Component.translatable("gui.ok"),
    private val dangerous: Boolean = false,
    private val onConfirm: () -> Unit,
    private val onCancel: () -> Unit,
    private val onSave: (() -> Unit)? = null,
    back: Screen? = null,
) : WorkspaceMessageScreen(
    title,
    message,
    back,
    if (dangerous) ActionIcon.WARNING else ActionIcon.INFO,
) {

    override fun addButtons() {
        val confirm = if (onSave != null) {
            footer(
                Component.translatable("screen.databench.save_close"),
                onSave,
                onApply = onConfirm,
                applyLabel = confirmLabel,
            )
        } else footer(confirmLabel, onConfirm, danger = dangerous)
        if (!dangerous || onSave != null) setInitialFocus(confirm)
    }

    override fun onClose() =
        onCancel()

}
