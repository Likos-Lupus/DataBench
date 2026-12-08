package top.likoslupus.databench.presentation.action

fun interface ActionDispatcher {

    fun performAction(actionId: ActionId)

}
