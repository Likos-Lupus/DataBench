package top.likoslupus.databench.presentation.action

import top.likoslupus.databench.presentation.state.UiText

enum class ActionScope {

    WORKBENCH,
    PROJECT,
    EDITOR,
    TAB,

}

data class ActionAvailability(
    val enabled: Boolean,
    val reason: UiText? = null,
) {

    companion object {

        val ENABLED = ActionAvailability(true)

    }

}

data class DataBenchAction(
    val id: ActionId,
    val label: UiText,
    val description: UiText? = null,
    val icon: ActionIcon? = null,
    val scope: ActionScope = ActionScope.WORKBENCH,
)

data class ActionUiState(
    val action: DataBenchAction,
    val shortcut: String?,
    val availability: ActionAvailability,
) {

    val id: ActionId
        get() = action.id

    val enabled: Boolean
        get() = availability.enabled

}
