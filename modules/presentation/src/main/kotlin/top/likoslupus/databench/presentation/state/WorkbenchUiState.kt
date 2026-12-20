package top.likoslupus.databench.presentation.state

import top.likoslupus.databench.application.runtime.RuntimePack
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.PackFormatRange
import top.likoslupus.databench.core.workspace.model.PackKind
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionUiState
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.workbench.ToolWindowId
import top.likoslupus.databench.presentation.workbench.ToolWindowLayoutState
import top.likoslupus.databench.presentation.workbench.ToolWindowZone

sealed interface WorkspaceUiState {

    data object Loading : WorkspaceUiState

    data class Ready(val packCount: Int) : WorkspaceUiState

    data object Invalidated : WorkspaceUiState

    data class Failed(val error: WorkspaceError) : WorkspaceUiState

}

data class ProjectTreeUiState(
    val rows: List<TreeRow> = emptyList(),
    val selectedPath: WorkspacePath? = null,
    val scrollRow: Int = 0,
    val filter: String = "",
    val totalRows: Int = 0,
)

data class EditorTabUiState(
    val documentId: DocumentId,
    val path: WorkspacePath,
    val name: String,
    val dirty: Boolean,
    val readOnly: Boolean,
    val pinned: Boolean = false,
    val group: EditorGroupId = EditorGroupId.PRIMARY,
)

data class EditorGroupUiState(
    val id: EditorGroupId,
    val tabs: List<DocumentId> = emptyList(),
    val activeDocumentId: DocumentId? = null,
)

data class WorkbenchActionState(
    val canRefresh: Boolean = false,
    val canSaveAll: Boolean = false,
    val canRevert: Boolean = false,
    val canCreateFile: Boolean = false,
    val canRename: Boolean = false,
    val canDelete: Boolean = false,
)

data class ToolWindowUiState(
    val id: ToolWindowId,
    val zone: ToolWindowZone,
    val open: Boolean,
    val active: Boolean,
    val pinned: Boolean,
    val maximized: Boolean,
    val badge: Int? = null,
)

enum class ProblemSeverity {

    ERROR,
    WARNING,
    INFO,

}

data class ProblemUiState(
    val id: Long,
    val severity: ProblemSeverity,
    val message: UiText,
    val detail: String? = null,
    val path: WorkspacePath? = null,
    val range: TextRange? = null,
    val source: String = "Workspace",
    val line: Int? = null,
    val column: Int? = null,
    val contentHash: Long? = null,
)

data class ProblemsUiState(
    val items: List<ProblemUiState> = emptyList(),
    val selectedId: Long? = null,
    val tab: ProblemsTab = ProblemsTab.FILE,
    val filePath: WorkspacePath? = null,
    val fileCount: Int = 0,
    val projectCount: Int = 0,
    val collapsed: Set<WorkspacePath> = emptySet(),
    val analyzingFile: Boolean = false,
    val inspection: InspectionProgress = InspectionProgress(),
) {

    val errorCount = if (tab == ProblemsTab.PROJECT_ERRORS) items.size else items.count {
        it.severity == ProblemSeverity.ERROR
    }

    val warningCount = if (tab == ProblemsTab.PROJECT_ERRORS) 0 else items.count {
        it.severity == ProblemSeverity.WARNING
    }

}

data class NotificationEntry(
    val id: Long,
    val timestampMillis: Long,
    val severity: MessageSeverity,
    val category: String,
    val message: UiText,
    val detail: String? = null,
)

data class NotificationsUiState(
    val unread: Int = 0,
    val entries: List<NotificationEntry> = emptyList(),
) {

    fun appended(entry: NotificationEntry, unread: Boolean = true): NotificationsUiState =
        copy(
            entries = (entries + entry).takeLast(MAX_ENTRIES),
            unread = (this.unread + if (unread) 1 else 0).coerceAtMost(MAX_ENTRIES),
        )

    companion object {

        private const val MAX_ENTRIES = 500

    }

}

data class RuntimeSummaryUiState(
    val success: Boolean,
    val label: UiText,
    val detail: UiText? = null,
)

data class RunUiState(
    val actions: List<ActionUiState> = emptyList(),
    val summary: UiText? = null,
    val output: List<String> = emptyList(),
    val packs: List<RuntimePack> = emptyList(),
    val running: Boolean = false,
    val lastValidation: RuntimeSummaryUiState? = null,
    val lastReload: RuntimeSummaryUiState? = null,
)

data class SearchUiState(
    val visible: Boolean = false,
    val query: String = "",
    val mode: SearchMode = SearchMode.ALL,
    val results: List<SearchResult> = emptyList(),
    val selectedIndex: Int = 0,
    val captureShortcut: Boolean = false,
)

data class SearchResultsUiState(
    val query: String = "",
    val results: List<SearchResult> = emptyList(),
)

data class StatusBarUiState(
    val workspaceName: String = "Workspace",
    val packName: String? = null,
    val line: Int = 1,
    val column: Int = 1,
    val selectionLength: Int = 0,
    val selectionCount: Int = 0,
    val language: String? = null,
    val encoding: String = "UTF-8",
    val lineEndings: String = "LF",
    val readOnly: Boolean = false,
    val dirty: Boolean = false,
    val profile: String = MinecraftVersionProfile.current.minecraftVersion,
    val server: String = "Integrated",
    val indexing: UiText = UiText("status.databench.indexing.unavailable"),
    val busy: Boolean = false,
)

data class DataPackUiState(
    val name: String,
    val path: WorkspacePath,
    val kind: PackKind?,
    val readOnly: Boolean,
    val description: String?,
    val supportedFormats: PackFormatRange?,
    val compatible: Boolean,
    val metadataError: String?,
    val enabled: Boolean?,
)

data class RecentFileUiState(
    val path: WorkspacePath,
)

data class ToastUiState(
    val id: Long,
    val message: UiMessage,
)

data class WorkbenchUiState(
    val generation: Long,
    val workspaceName: String = "Workspace",
    val workspace: WorkspaceUiState = WorkspaceUiState.Loading,
    val project: ProjectTreeUiState = ProjectTreeUiState(),
    val tabs: List<EditorTabUiState> = emptyList(),
    val activeDocumentId: DocumentId? = null,
    val editorGroups: List<EditorGroupUiState> = emptyList(),
    val activeGroup: EditorGroupId = EditorGroupId.PRIMARY,
    val editorSplitEnabled: Boolean = false,
    val editorSplitFraction: Double = 0.5,
    val layout: ToolWindowLayoutState = ToolWindowLayoutState(),
    val toolWindows: List<ToolWindowUiState> = emptyList(),
    val actions: WorkbenchActionState = WorkbenchActionState(),
    val actionStates: Map<ActionId, ActionUiState> = emptyMap(),
    val editor: EditorSettings = EditorSettings(),
    val uiScale: Float = 0.5f,
    val dataPack: DataPackUiState? = null,
    val problems: ProblemsUiState = ProblemsUiState(),
    val notifications: NotificationsUiState = NotificationsUiState(),
    val run: RunUiState = RunUiState(),
    val search: SearchUiState = SearchUiState(),
    val structure: List<SearchResult> = emptyList(),
    val searchResults: SearchResultsUiState = SearchResultsUiState(),
    val status: StatusBarUiState = StatusBarUiState(),
    val recentFiles: List<RecentFileUiState> = emptyList(),
    val showNotifications: Boolean = true,
    val notification: ToastUiState? = null,
    val busy: Boolean = false,
    val revision: Long = 0L,
)
