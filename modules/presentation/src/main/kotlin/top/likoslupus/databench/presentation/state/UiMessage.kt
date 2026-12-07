package top.likoslupus.databench.presentation.state

enum class MessageSeverity {

    INFO,
    WARNING,
    ERROR,

}

data class UiText(
    val key: String,
    val args: List<String> = emptyList(),
)

data class UiMessage(
    val text: UiText,
    val severity: MessageSeverity = MessageSeverity.INFO,
    val detail: String? = null,
)
