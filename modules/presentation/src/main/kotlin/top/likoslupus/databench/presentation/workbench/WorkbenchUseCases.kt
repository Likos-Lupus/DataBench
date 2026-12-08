package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.usecase.*

data class WorkbenchUseCases(
    val refreshWorkspace: RefreshWorkspace,
    val listDirectory: ListDirectory,
    val openDocument: OpenDocument,
    val revertDocument: RevertDocument,
    val saveAllDocuments: SaveAllDocuments,
    val createFile: CreateFile,
    val createDataPack: CreateDataPack,
    val renameFile: RenameFile,
    val deleteFile: DeleteFile,
)
