package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.DocumentSnapshot
import top.likoslupus.databench.core.document.EditorSelectionSet
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.presentation.settings.EditorSettings

data class EditorViewState(
    val documentId: DocumentId,
    val documentVersion: Long,
    val snapshot: DocumentSnapshot,
    val selections: EditorSelectionSet,
    val scrollLine: Int,
    val scrollX: Int,
    val readOnly: Boolean,
    val language: LanguageId,
    val settings: EditorSettings,
    val folding: EditorFoldingState,
    val search: EditorSearchState,
    val decorations: List<EditorDecoration>,
    val canUndo: Boolean,
    val canRedo: Boolean,
    val primaryLine: Int,
    val primaryColumn: Int,
    val selectionCount: Int,
    val selectionLength: Int,
    val scrollSegment: Int = 0,
    val analysis: EditorAnalysis = EditorAnalysis.EMPTY,
)
