package top.likoslupus.databench.presentation.plugin

import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.*

private class Bundled(
    id: String,
    dependencies: Set<String> = emptySet(),
    private val install: PluginExtensions.() -> Unit,
) : DataBenchPlugin {

    override val info = PluginInfo(
        "databench.$id",
        UiText("plugin.databench.$id"),
        UiText("plugin.databench.$id.description"),
        "1.0",
        dependencies,
    )

    override fun register(extensions: PluginExtensions) =
        extensions.install()

}

private fun PluginExtensions.template(prefix: String, body: String, description: String) {
    snippet(checkNotNull(LiveSnippet.parse(prefix, body, description = description)))
}

private class WorkspaceInspections : ProjectInspection {

    private var previous: IndexSnapshot? = null
    private var environment: RuntimeLanguageSnapshot? = null
    private var issues: List<Diagnostic> = emptyList()

    @Synchronized
    override fun inspect(
        index: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot?,
        cancellation: CancellationToken,
    ): List<Diagnostic> {
        cancellation.throwIfCancelled()
        if (index === previous && runtime === environment) return issues
        val result = Inspections.inspect(index, runtime, cancellation = cancellation)
        cancellation.throwIfCancelled()
        previous = index
        environment = runtime
        issues = result
        return result
    }
}

internal fun bundledPlugins(): List<DataBenchPlugin> =
    listOf(
        Bundled("inspections") {
            inspection(WorkspaceInspections())
        },
        Bundled("hierarchy") {
            action(requireNotNull(ActionRegistry.get(ActionIds.CALL_HIERARCHY))) {
                navigateSymbol(ActionIds.CALL_HIERARCHY)
            }
            action(requireNotNull(ActionRegistry.get(ActionIds.CALLERS))) {
                showFunctionCalls(true)
            }
            action(requireNotNull(ActionRegistry.get(ActionIds.CALLEES))) {
                showFunctionCalls(false)
            }
        },
        Bundled("tasks") {
            action(requireNotNull(ActionRegistry.get(ActionIds.FIND_TODOS))) { findTodoItems() }
        },
        Bundled("templates") {
            template(
                "asat",
                "execute as \${1:@a} at @s run \${2:say hello}$0",
                description = "execute as … at @s",
            )
            template(
                "ifscore",
                "execute if score \${1:@s} \${2:points} matches \${3:1..} run \${4:say hello}$0",
                description = "execute if score … matches",
            )
            template(
                "macrocall",
                "function \${1:demo:run} with storage \${2:demo:args} \${3:params}$0",
                description = "function … with storage",
            )
        },
        Bundled("console") {
            action(requireNotNull(ActionRegistry.get(ActionIds.CONSOLE))) {
                val id = ToolWindowId.CONSOLE
                val intent = if (state.layout.isVisible(id)) {
                    WorkbenchIntent.HideToolWindow(id)
                } else {
                    WorkbenchIntent.ShowToolWindow(id)
                }
                dispatch(intent)
            }
        },
    )
