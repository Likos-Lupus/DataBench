package top.likoslupus.databench.presentation.state

enum class MessageSeverity {

    INFO,
    WARNING,
    ERROR,

}

data class UiText(
    val key: String,
    val args: List<String> = emptyList(),
    val literal: Boolean = false,
) {

    constructor(
        key: String,
        vararg args: String
    ) : this(key, args.toList())

    companion object {

        fun literal(value: String): UiText =
            UiText(value, literal = true)

    }

}

data class UiMessage(
    val text: UiText,
    val severity: MessageSeverity = MessageSeverity.INFO,
    val detail: String? = null,
)
