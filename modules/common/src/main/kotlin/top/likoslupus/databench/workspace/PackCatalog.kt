package top.likoslupus.databench.workspace

import top.likoslupus.databench.core.workspace.model.FileEntry

fun interface PackCatalog {

    fun listPacks(): List<FileEntry>

}
