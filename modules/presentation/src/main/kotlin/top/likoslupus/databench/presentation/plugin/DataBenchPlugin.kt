package top.likoslupus.databench.presentation.plugin

import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.action.ActionContext
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.action.DataBenchAction
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.LiveSnippet
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

data class PluginInfo(
    val id: String,
    val name: UiText,
    val description: UiText,
    val version: String,
    val dependencies: Set<String> = emptySet(),
    val bundled: Boolean = false,
    val failure: String? = null,
)

/** Supply a provider through ServiceLoader. Instances belong to one workspace. */
interface DataBenchPlugin {

    val info: PluginInfo

    fun register(extensions: PluginExtensions)

    fun activate(): AutoCloseable =
        AutoCloseable {}

}

fun interface ProjectInspection {

    fun inspect(
        index: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot?,
        cancellation: CancellationToken,
    ): List<Diagnostic>

}

internal data class PluginAction(
    val action: DataBenchAction,
    val available: (ActionContext) -> Boolean,
    val perform: WorkbenchViewModel.() -> Unit,
)

class PluginExtensions internal constructor(
    private val plugin: PluginInfo,
) {

    internal val actions = linkedMapOf<ActionId, PluginAction>()
    internal val inspections = mutableListOf<ProjectInspection>()
    internal val snippets = mutableListOf<LiveSnippet>()

    fun action(
        action: DataBenchAction,
        available: (ActionContext) -> Boolean = { true },
        perform: WorkbenchViewModel.() -> Unit,
    ) {
        val id = action.id
        if (!plugin.bundled) {
            require(
                id.value.startsWith("plugin.${plugin.id}.") &&
                        id.value.length <= 180 &&
                        ActionRegistry.get(id) == null
            )
        }
        require(id !in actions) { "Duplicate action $id" }
        actions[id] = PluginAction(action, available, perform)
    }

    fun inspection(inspection: ProjectInspection) {
        inspections += inspection
    }

    fun snippet(snippet: LiveSnippet) {
        snippets += snippet
    }

}
