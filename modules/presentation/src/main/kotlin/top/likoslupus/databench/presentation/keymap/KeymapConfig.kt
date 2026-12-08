package top.likoslupus.databench.presentation.keymap

import top.likoslupus.databench.presentation.action.ActionId

data class KeymapConflict(
    val gesture: KeyGesture,
    val actions: List<ActionId>,
)

data class KeymapConfig(
    val overrides: Map<ActionId, KeyGesture?> = emptyMap(),
) {

    fun bindingFor(action: ActionId): KeyGesture? =
        if (overrides.containsKey(action)) overrides[action] else KeymapDefaults.bindings[action]

    fun withBinding(action: ActionId, gesture: KeyGesture): KeymapConfig =
        copy(overrides = overrides + (action to gesture))

    fun withoutBinding(action: ActionId): KeymapConfig =
        copy(overrides = overrides + (action to null))

    fun reset(action: ActionId): KeymapConfig =
        copy(overrides = overrides - action)

    fun resetAll(): KeymapConfig =
        KeymapConfig()

    fun conflicts(): List<KeymapConflict> {
        val grouped = LinkedHashMap<KeyGesture, MutableList<ActionId>>()
        val actions = KeymapDefaults.bindings.keys + overrides.keys
        actions.forEach { action ->
            val gesture = bindingFor(action)
                ?: return@forEach
            grouped.getOrPut(gesture) { ArrayList() } += action
        }
        return grouped
                .filterValues { it.size > 1 }
                .map { (gesture, bound) -> KeymapConflict(gesture, bound.sortedBy { it.value }) }
                .sortedBy { it.gesture.displayName }
    }

    companion object {

        fun default(): KeymapConfig =
            KeymapConfig()

    }

}
