package top.likoslupus.databench.client.screen

import top.likoslupus.databench.presentation.plugin.PluginInfo
import top.likoslupus.databench.presentation.plugin.PluginManager

internal class PluginPreferences(
    private val manager: PluginManager,
) {

    enum class Status {

        ENABLED,
        DISABLED,
        WILL_ENABLE,
        WILL_DISABLE,
        FAILED,

    }

    var disabled = manager.disabled
        private set

    var entries = manager.entries.associateBy { it.id }
        private set

    fun sync() {
        disabled = manager.disabled
        entries = manager.entries.associateBy { it.id }
    }

    fun status(id: String): Status {
        val plugin = entries[id] ?: return Status.FAILED
        if (plugin.failure != null) return Status.FAILED
        val active = manager.isEnabled(id)
        return when {
            id in disabled -> if (active) Status.WILL_DISABLE else Status.DISABLED
            active -> Status.ENABLED
            else -> Status.WILL_ENABLE
        }
    }

    fun toggle(id: String): List<PluginInfo> {
        val before = disabled
        disabled = manager.toggle(before, id)
        return entries.values.filter { it.id != id && (it.id in before) != (it.id in disabled) }
    }

}
