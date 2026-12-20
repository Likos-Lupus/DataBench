package top.likoslupus.databench.client.screen

import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.widget.BreadcrumbSegment
import top.likoslupus.databench.client.widget.ToolWindowRow
import top.likoslupus.databench.core.workspace.model.PackKind
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.EditorBreadcrumb
import top.likoslupus.databench.presentation.workbench.ToolWindowId

internal object WorkbenchContentBuilder {

    fun contentRows(id: ToolWindowId, state: WorkbenchUiState): List<ToolWindowRow> =
        when (id) {
            ToolWindowId.PROBLEMS -> ProblemRows.build(state.problems)

            ToolWindowId.RUN -> state.run.actions.map { action ->
                ToolWindowRow(
                    label = action.action.label,
                    detail = if (action.enabled) {
                        action.shortcut
                    } else {
                        action.availability.reason?.toComponent()?.string
                    },
                    icon = action.action.icon,
                    enabled = action.enabled,
                    actionId = action.id,
                )
            } + listOfNotNull(state.run.summary?.let {
                ToolWindowRow(
                    it,
                    icon = if (state.run.running) ActionIcon.RECENT else ActionIcon.CONSOLE,
                )
            }) + state.run.output.map {
                ToolWindowRow(UiText.literal(it), icon = ActionIcon.CONSOLE)
            }

            ToolWindowId.STRUCTURE -> state.structure.map { result ->
                ToolWindowRow(
                    UiText.literal(result.title),
                    result.subtitle,
                    result.icon,
                    result = result,
                )
            }

            ToolWindowId.DATAPACK ->
                listOfNotNull(state.run.lastValidation, state.run.lastReload).map { result ->
                    ToolWindowRow(
                        label = result.label,
                        detail = result.detail?.toComponent()?.string,
                        icon = if (result.success) ActionIcon.SUCCESS else ActionIcon.ERROR,
                        severity = if (result.success) {
                            MessageSeverity.INFO
                        } else {
                            MessageSeverity.ERROR
                        },
                    )
                } + (state.dataPack?.let { pack ->
                    listOfNotNull(
                        ToolWindowRow(
                            label = UiText.literal(pack.name),
                            detail = pack.path.toString(),
                            icon = ActionIcon.PACK,
                        ),
                        ToolWindowRow(
                            label = UiText(
                                when (pack.kind) {
                                    PackKind.ZIP ->
                                        "screen.databench.pack.kind.zip"

                                    PackKind.DIRECTORY ->
                                        "screen.databench.pack.kind.directory"

                                    null -> "screen.databench.pack.kind.unknown"
                                },
                            ),
                            detail = UiText(
                                if (pack.readOnly) "screen.databench.readonly"
                                else "screen.databench.writable"
                            ).toComponent().string,
                            icon = ActionIcon.ZIP,
                        ),
                        pack.description?.let {
                            ToolWindowRow(
                                label = UiText.literal(it),
                                icon = ActionIcon.STRUCTURE,
                            )
                        },
                        pack.supportedFormats?.let {
                            ToolWindowRow(
                                label = UiText(
                                    "screen.databench.datapack.formats",
                                    it.min.toString(),
                                    it.max.toString(),
                                ),
                                icon = ActionIcon.STRUCTURE,
                            )
                        },
                        ToolWindowRow(
                            label = UiText(
                                when (pack.enabled) {
                                    true -> "screen.databench.datapack.runtime.enabled"
                                    false -> "screen.databench.datapack.runtime.disabled"
                                    null -> "screen.databench.datapack.runtime.unknown"
                                },
                            ),
                            icon = ActionIcon.RUN,
                        ),
                        pack.metadataError?.let {
                            ToolWindowRow(
                                label = UiText.literal(it),
                                severity = MessageSeverity.ERROR,
                            )
                        },
                        if (!pack.compatible) {
                            ToolWindowRow(
                                label = UiText(
                                    "screen.databench.datapack.incompatible",
                                    state.status.profile,
                                ),
                                severity = MessageSeverity.WARNING,
                            )
                        } else {
                            null
                        },
                    )
                } ?: emptyList()) + state.run.packs.map { pack ->
                    val status = if (pack.enabled) "enabled" else "disabled"
                    ToolWindowRow(
                        UiText.literal(pack.runtimeId),
                        Component.translatable("screen.databench.datapack.runtime.$status").string +
                                (pack.order?.let { "  #$it" } ?: ""),
                        icon = if (pack.compatible) ActionIcon.PACK else ActionIcon.WARNING,
                    )
                }

            ToolWindowId.SEARCH_RESULTS -> state.searchResults.results.map { result ->
                ToolWindowRow(
                    label = result.displayLabel ?: UiText.literal(result.title),
                    detail = result.subtitle,
                    result = result,
                    icon = result.icon ?: when (result.kind) {
                        SearchResultKind.ACTION -> ActionIcon.SEARCH
                        SearchResultKind.FILE -> ActionIcon.FILE
                        SearchResultKind.RECENT -> ActionIcon.RECENT
                        SearchResultKind.SYMBOLS -> ActionIcon.FUNCTION
                        SearchResultKind.REGISTRY -> ActionIcon.PACK
                    },
                    actionId = result.actionId,
                )
            }

            ToolWindowId.PROJECT, ToolWindowId.CONSOLE -> emptyList()
        }

    fun emptyText(id: ToolWindowId): UiText =
        when (id) {
            ToolWindowId.PROBLEMS -> UiText("screen.databench.problems.empty")
            ToolWindowId.RUN -> UiText("screen.databench.run.empty")
            ToolWindowId.STRUCTURE -> UiText("screen.databench.structure.empty")
            ToolWindowId.DATAPACK -> UiText("screen.databench.datapack.empty")
            ToolWindowId.SEARCH_RESULTS -> UiText("screen.databench.searchResults.empty")
            ToolWindowId.CONSOLE -> UiText("console.databench.empty")
            ToolWindowId.PROJECT -> UiText("screen.databench.project.empty")
        }

    fun breadcrumbs(
        state: WorkbenchUiState,
        context: List<EditorBreadcrumb> = emptyList(),
    ): List<BreadcrumbSegment> {
        val path = state.tabs.firstOrNull { it.documentId == state.activeDocumentId }?.path
            ?: state.project.selectedPath
        val result = ArrayList<BreadcrumbSegment>()
        result += BreadcrumbSegment(state.workspaceName)
        path?.segments?.forEachIndexed { index, segment ->
            val partial = WorkspacePath.parseFull(
                path.segments.take(index + 1).joinToString("/")
            )
            result += BreadcrumbSegment(
                label = segment,
                path = partial,
                isFile = index == path.segments.lastIndex && partial?.isPackRoot == false &&
                        (state.activeDocumentId != null ||
                                state.project.rows.any {
                                    it.path == path && !it.isDirectory
                                }),
            )
        }
        for (target in context) {
            if (target.document == state.activeDocumentId && target.path == path) {
                result += BreadcrumbSegment(target.label, path, target = target)
            }
        }
        return result
    }

}
