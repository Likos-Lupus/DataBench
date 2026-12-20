# DataBench plugins

Open **Settings → Plugins** to inspect versions, dependencies and activation errors. Space toggles
the selected plugin. Apply updates the current workspace. Disabling a prerequisite also disables its
dependents. Enabling a dependent enables the prerequisites it needs. Cancel discards pending
changes. Preferences are stored per game instance.

| ID                      | Contributions                                                               |
|-------------------------|-----------------------------------------------------------------------------|
| `databench.inspections` | Data pack diagnostics in File and Project Errors                            |
| `databench.hierarchy`   | Call hierarchy, callers and callees in Navigate and the editor context menu |
| `databench.tasks`       | Find TODO comments                                                          |
| `databench.templates`   | `asat`, `ifscore` and `macrocall` function templates                        |
| `databench.console`     | Dockable Console tool window, command completion, output search and Alt+6   |

Personal [live templates](SNIPPETS.md) work independently of bundled templates.

## Write a provider

This is an experimental client API for trusted code already installed with the game. Compile against
the matching DataBench version. Put the provider on the client mod class path. It runs with the same
privileges as a client mod. Keep executable code out of data packs. DataBench discovers services
when a workspace is created.

```kotlin
package demo

import top.likoslupus.databench.presentation.plugin.*
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.LiveSnippet

class ExamplePlugin : DataBenchPlugin {
    override val info = PluginInfo(
        "demo.example", UiText.literal("Demo"), UiText.literal("Add greeting"),
        "1.0", setOf("databench.templates"),
    )

    override fun register(extensions: PluginExtensions) {
        extensions.snippet(requireNotNull(LiveSnippet.parse("greet", "say hello")))
    }
}
```

Create the service descriptor
`META-INF/services/top.likoslupus.databench.presentation.plugin.DataBenchPlugin`
in your client resources. Its content is one fully qualified provider class per line.

```text
demo.ExamplePlugin
```

Use a public zero-argument constructor. Providers get one instance per workspace. Keep constructors
and `register` free of side effects. They run even for disabled providers so the workbench can
collect metadata. Start listeners in `activate()` and return an
`AutoCloseable` that unregisters them. Active plugins close in reverse dependency order when the
workspace ends. Bundle only the provider and its own dependencies.

## Extension points

- `extensions.action` takes a `DataBenchAction`, an optional availability predicate on
  `ActionContext` and a handler with a `WorkbenchViewModel` receiver. Use
  `plugin.<your-id>.<name>` as the action ID. Active actions appear in Find Action and Keymap. Keep
  availability checks inexpensive.
- `extensions.inspection` takes an index snapshot, optional runtime snapshot and cancellation token.
  Return diagnostics for files in that snapshot, with their current stamps and UTF-16 ranges. Both
  live diagnostics and explicit inspections run on workers. Check cancellation inside loops and
  avoid mutable shared state. Project Errors displays only error severity. An inspection failure is
  reported alongside results from the other providers.
- `extensions.snippet` accepts a parsed `LiveSnippet`. Invalid prefixes, unsupported language IDs
  and invalid fields cause parsing to return null.

See [the API](../modules/presentation/src/main/kotlin/top/likoslupus/databench/presentation/plugin/DataBenchPlugin.kt)
and [built-in providers](../modules/presentation/src/main/kotlin/top/likoslupus/databench/presentation/plugin/BundledPlugins.kt).
