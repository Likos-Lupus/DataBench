package top.likoslupus.databench.client.render

import net.minecraft.network.chat.Component
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

fun UiText.toComponent(): Component =
    when {
        literal -> Component.literal(key)
        else -> Component.translatable(key, *args.toTypedArray())
    }

fun UiMessage.toComponent(): Component {
    val base = text.toComponent()
    return when {
        detail.isNullOrBlank() -> base
        else -> base.copy().append(Component.literal(": $detail"))
    }
}
