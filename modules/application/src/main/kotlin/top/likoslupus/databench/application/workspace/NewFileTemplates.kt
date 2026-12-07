package top.likoslupus.databench.application.workspace

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath

object NewFileTemplates {

    fun contentFor(
        path: WorkspacePath,
        profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
    ): String =
        when (WorkspacePathRules.extension(path.fileName ?: "")) {
            "mcfunction" -> ""

            "json" -> "{}\n"

            "mcmeta" -> packMcmeta(profile)

            else -> ""
        }

    fun packMcmeta(
        profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
    ): String {
        val format = profile.dataPackFormat
        return """
            {
              "pack": {
                "description": "DataBench",
                "min_format": [${format.major}, ${format.minor}],
                "max_format": [${format.major}, ${format.minor}]
              }
            }
        """.trimIndent()
    }

}
