package top.likoslupus.databench.client.screen

import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.workbench.WorkbenchEffect

internal class ReviewScreen(
    back: DataBenchScreen,
    private val review: WorkbenchEffect.Review,
) : WorkspaceMessageScreen(
    review.title.toComponent(),
    Component.literal(
        (listOfNotNull(review.notice?.toComponent()?.string) + review.lines).joinToString("\n")
    ),
    back,
    if (review.danger) ActionIcon.WARNING else ActionIcon.CODE,
) {

    override fun addButtons() {
        val apply = review.apply ?: return super.addButtons()
        val button = footer(
            Component.translatable("screen.databench.apply"),
            {
                onClose()
                apply()
            },
            danger = review.danger,
        )
        if (!review.danger) setInitialFocus(button)
    }

    override fun isPauseScreen() = false

}
