package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.PackFormat
import top.likoslupus.databench.core.workspace.model.PackMetadata

data class MinecraftVersionProfile(
    val minecraftVersion: String,
    val dataPackFormat: PackFormat,
    val resourcePackFormat: PackFormat,
) {

    fun isCompatible(metadata: PackMetadata): Boolean {
        val legacy = metadata.legacyPackFormat
        if (legacy != null) {
            return legacy == dataPackFormat.major
        }

        val supported = metadata.supportedFormats
            ?: return false

        return supported.contains(dataPackFormat)
    }

    companion object {

        val CURRENT_26_1_2 = MinecraftVersionProfile(
            minecraftVersion = "26.1.2",
            dataPackFormat = PackFormat(major = 101, minor = 1),
            resourcePackFormat = PackFormat(major = 84),
        )

    }

}
