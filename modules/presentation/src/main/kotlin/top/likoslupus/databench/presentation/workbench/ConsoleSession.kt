package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiText

class ConsoleSession {

    data class Entry(val text: UiText, val severity: MessageSeverity, val command: Boolean)

    private val commands = ArrayDeque<String>()
    private val lines = ArrayDeque<Entry>()
    private var position = 0
    private var draft = ""
    var wrap = true
    var input = ""

    var revision = 0L
        private set

    val entries: List<Entry> get() = lines.toList()

    val history: List<String> get() = commands.reversed()

    fun submit(send: (String) -> Unit): Boolean {
        val command = input.trim().removePrefix("/").trimStart()
        if (command.isEmpty()) return false
        if (command.length > 255 || input.any { it.isISOControl() }) {
            record(Entry(UiText("console.databench.invalid"), MessageSeverity.WARNING, false))
            return false
        }
        try {
            send(command)
        } catch (error: Exception) {
            record(
                Entry(
                    UiText("console.databench.failed", error.message.orEmpty()),
                    MessageSeverity.ERROR,
                    false,
                )
            )
            return false
        }
        record(Entry(UiText.literal("/$command"), MessageSeverity.INFO, true))
        if (commands.lastOrNull() != command) {
            commands.addLast(command)
            if (commands.size > 100) commands.removeFirst()
        }
        position = commands.size
        draft = ""
        input = ""
        return true
    }

    fun history(delta: Int): String {
        if (position == commands.size) draft = input
        position = (position + delta).coerceIn(0, commands.size)
        input = commands.getOrNull(position) ?: draft
        return input
    }

    fun recall(index: Int): String {
        if (index !in commands.indices) return input
        return history(commands.lastIndex - index - position)
    }

    fun receive(line: String, severity: MessageSeverity = MessageSeverity.INFO) {
        if (line.isNotBlank()) record(Entry(UiText.literal(line.take(4096)), severity, false))
    }

    private fun record(entry: Entry) {
        lines.addLast(entry)
        if (lines.size > 300) lines.removeFirst()
        revision++
    }

    fun clearOutput() {
        lines.clear()
        revision++
    }

    fun clear() {
        clearOutput()
        commands.clear()
        wrap = true
        input = ""
        draft = ""
        position = 0
    }

}
