package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.settings.EditorSettings

sealed interface WorkbenchIntent {

    data object RefreshWorkspace : WorkbenchIntent

    data class ScrollTree(val row: Int) : WorkbenchIntent

    data class SelectPath(val path: WorkspacePath) : WorkbenchIntent

    data class ToggleDirectory(val path: WorkspacePath) : WorkbenchIntent

    data class OpenFile(val path: WorkspacePath) : WorkbenchIntent

    data class ActivateDocument(val documentId: DocumentId) : WorkbenchIntent

    data class CloseDocument(val documentId: DocumentId) : WorkbenchIntent

    data class ConfirmCloseDocument(val documentId: DocumentId) : WorkbenchIntent

    data object SaveAll : WorkbenchIntent

    data class RevertDocument(val documentId: DocumentId) : WorkbenchIntent

    data class ConfirmRevertDocument(val documentId: DocumentId) : WorkbenchIntent

    data class CreateFile(
        val packId: PackId,
        val relativePath: String,
    ) : WorkbenchIntent

    data class RenameFile(
        val source: WorkspacePath,
        val targetRelativePath: String,
    ) : WorkbenchIntent

    data class DeleteFile(val path: WorkspacePath) : WorkbenchIntent

    data class ConfirmDeleteFile(val path: WorkspacePath) : WorkbenchIntent

    data class CreateDataPack(
        val name: String,
        val description: String,
    ) : WorkbenchIntent

    data object DiscardAll : WorkbenchIntent

    data object WorkspaceInvalidated : WorkbenchIntent

    data class PerformAction(val actionId: ActionId) : WorkbenchIntent

    data class ShowToolWindow(val id: ToolWindowId) : WorkbenchIntent

    data class HideToolWindow(val id: ToolWindowId) : WorkbenchIntent

    data class HideToolWindowZone(val zone: ToolWindowZone) : WorkbenchIntent

    data object HideAllToolWindows : WorkbenchIntent

    data object RestoreAllToolWindows : WorkbenchIntent

    data class ToggleToolWindowMaximized(val id: ToolWindowId) : WorkbenchIntent

    data class ToggleToolWindowPin(val zone: ToolWindowZone) : WorkbenchIntent

    data class SetZoneFraction(
        val zone: ToolWindowZone,
        val fraction: Double,
    ) : WorkbenchIntent

    data class SetZoneSplitFraction(
        val zone: ToolWindowZone,
        val fraction: Double,
    ) : WorkbenchIntent

    data class SetSideSplitFraction(val fraction: Double) : WorkbenchIntent

    data class SetStripeLabels(val visible: Boolean) : WorkbenchIntent

    data class SetNavigationBar(val position: NavigationBarPosition) :
        WorkbenchIntent

    data class SetStripeWidth(
        val anchor: ToolWindowAnchor,
        val width: Int,
    ) : WorkbenchIntent

    data class MoveToolWindow(
        val id: ToolWindowId,
        val zone: ToolWindowZone,
    ) : WorkbenchIntent

    data object ToggleStripeLabels : WorkbenchIntent

    data object CycleNavigationBar : WorkbenchIntent

    data class SetProjectFilter(val query: String) : WorkbenchIntent

    data object ExpandAll : WorkbenchIntent

    data object CollapseAll : WorkbenchIntent

    data class PinDocument(val documentId: DocumentId) : WorkbenchIntent

    data class CloseOtherDocuments(val documentId: DocumentId) : WorkbenchIntent

    data object CloseAllDocuments : WorkbenchIntent

    data class SplitRight(val documentId: DocumentId) : WorkbenchIntent

    data object Unsplit : WorkbenchIntent

    data class SetEditorSplitFraction(val fraction: Double) : WorkbenchIntent

    data class ActivateGroup(val group: EditorGroupId) : WorkbenchIntent

    data class ApplyEditorIntent(val intent: EditorIntent) : WorkbenchIntent

    data class UpdateEditorSettings(val settings: EditorSettings) : WorkbenchIntent

    data class SetUiScale(val scale: Float) : WorkbenchIntent

    data class OpenProblem(val problemId: Long) : WorkbenchIntent

    data object NextProblem : WorkbenchIntent

    data object PreviousProblem : WorkbenchIntent

}
