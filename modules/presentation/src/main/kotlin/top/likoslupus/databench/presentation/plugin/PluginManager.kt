package top.likoslupus.databench.presentation.plugin

import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.LiveSnippet
import java.util.concurrent.CancellationException

class PluginManager(
    installed: List<DataBenchPlugin> = emptyList(),
    disabledIds: Set<String> = emptySet(),
    private val report: (String, Throwable) -> Unit = { _, _ -> },
) : AutoCloseable {

    private class Loaded(
        val plugin: DataBenchPlugin,
        var info: PluginInfo,
        val extensions: PluginExtensions,
    ) {

        var activation: AutoCloseable? = null

    }

    private data class Contributions(
        val actions: Map<ActionId, PluginAction> = emptyMap(),
        val inspections: List<Pair<String, ProjectInspection>> = emptyList(),
        val snippets: List<LiveSnippet> = emptyList(),
    )

    private val loaded = linkedMapOf<String, Loaded>()
    private val order = mutableListOf<Loaded>()
    private val owners = mutableMapOf<ActionId, String>()
    private val rejected = mutableListOf<PluginInfo>()
    @Volatile private var active = Contributions()
    private var closed = false

    var disabled: Set<String> = disabledIds.toSet()
        private set

    val entries: List<PluginInfo> get() = loaded.values.map { it.info } + rejected

    val snippets: List<LiveSnippet> get() = active.snippets

    internal val actions get() = active.actions

    internal val hasInspections get() = active.inspections.isNotEmpty()

    init {
        for (plugin in bundledPlugins()) register(plugin, true)
        for (plugin in installed) register(plugin, false)
        val remaining = loaded.values.toMutableList()
        while (remaining.isNotEmpty()) {
            val ready = remaining.filter { item ->
                item.info.dependencies.all { dependency ->
                    order.any { it.info.id == dependency }
                }
            }
            if (ready.isEmpty()) {
                for (item in remaining) item.info =
                    item.info.copy(
                        failure = "Missing or cyclic dependency: " +
                                item.info.dependencies.filter { dependency ->
                                    order.none { it.info.id == dependency }
                                }.joinToString()
                    )
                break
            }
            order.addAll(ready)
            remaining.removeAll(ready.toSet())
        }
        configure(disabledIds)
    }

    private fun register(plugin: DataBenchPlugin, bundled: Boolean) {
        var label = plugin.javaClass.name
        try {
            val supplied = plugin.info
            val info = supplied.copy(
                bundled = bundled,
                failure = null,
                dependencies = supplied.dependencies.toSet(),
            )
            label = info.id
            require(info.id.matches(Regex("[a-z][a-z0-9_.-]{1,95}"))) { "Invalid plugin id" }
            require(info.id !in loaded) { "Duplicate plugin id" }
            val extensions = PluginExtensions(info)
            plugin.register(extensions)
            require(extensions.actions.keys.none { it in owners }) { "Duplicate action id" }
            loaded[info.id] = Loaded(plugin, info, extensions)
            extensions.actions.keys.forEach { owners[it] = info.id }
        } catch (error: Throwable) {
            failure(label, error)
            rejected += PluginInfo(
                "failed.${rejected.size}",
                UiText.literal(label),
                UiText.literal(plugin.javaClass.name),
                "?",
                bundled = bundled,
                failure = error.message ?: error.javaClass.simpleName,
            )
        }
    }

    fun isEnabled(id: String) =
        loaded[id]?.activation != null

    fun toggle(disabled: Set<String>, id: String): Set<String> {
        if (loaded[id]?.info?.failure != null || id !in loaded) return disabled
        val result = disabled.toMutableSet()
        if (id in disabled) {
            val needed = mutableSetOf(id)
            for (item in order.asReversed()) if (item.info.id in needed)
                needed.addAll(item.info.dependencies)
            result.removeAll(needed)
        } else {
            result.add(id)
            for (item in order) if (item.info.dependencies.any { it in result })
                result.add(item.info.id)
        }
        return result
    }

    internal fun configure(ids: Set<String>) {
        check(!closed)
        val blocked = ids.toMutableSet()
        for (item in order) if (item.info.dependencies.any { it in blocked })
            blocked.add(item.info.id)
        disabled = blocked.toSet()
        for (item in order.asReversed()) if (item.info.id in blocked) deactivate(item)
        for (item in order) {
            val id = item.info.id
            if (item.activation != null || id in blocked) continue
            if (!item.info.dependencies.all(::isEnabled)) {
                item.info = item.info.copy(failure = "Dependency failed to activate")
                continue
            }
            try {
                item.activation = item.plugin.activate()
                item.info = item.info.copy(failure = null)
            } catch (error: Throwable) {
                failure(id, error)
                item.info = item.info.copy(failure = error.message ?: error.javaClass.simpleName)
            }
        }
        val enabled = order.filter { it.activation != null }
        active = Contributions(
            enabled.flatMap { it.extensions.actions.entries }.associate { it.key to it.value },
            enabled.flatMap { item -> item.extensions.inspections.map { item.info.id to it } },
            enabled.flatMap { it.extensions.snippets },
        )
    }

    internal fun contains(id: ActionId): Boolean =
        id !in owners || id in active.actions

    fun inspect(
        index: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot?,
        cancellation: CancellationToken = CancellationToken.NONE,
        onFailure: (String) -> Unit = {},
    ): List<Diagnostic> {
        val snapshot = active
        return buildList {
            for ((id, inspection) in snapshot.inspections) {
                cancellation.throwIfCancelled()
                if (snapshot !== active) throw CancellationException("Plugins changed")
                try {
                    val issues = inspection.inspect(index, runtime, cancellation)
                    for (issue in issues) {
                        val entry = index.files[issue.path] ?: continue
                        if (issue.stamp?.matches(entry.stamp) == false) continue
                        add(issue)
                    }
                } catch (error: Throwable) {
                    failure(id, error)
                    onFailure(id)
                }
            }
            cancellation.throwIfCancelled()
            if (snapshot !== active) throw CancellationException("Plugins changed")
        }
    }

    private fun failure(id: String, error: Throwable) {
        if (error is CancellationException ||
            (error is Error &&
                    error !is LinkageError &&
                    error !is AssertionError)
        )
            throw error
        report(id, error)
    }

    private fun deactivate(item: Loaded) {
        val lifecycle = item.activation ?: return
        item.activation = null
        try {
            lifecycle.close()
        } catch (error: Throwable) {
            failure(item.info.id, error)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        active = Contributions()
        order.asReversed().forEach(::deactivate)
    }

}
