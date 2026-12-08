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
        description: String = "DataBench",
    ): String {
        val format = profile.dataPackFormat
        return /* language=JSON */ """
            {
              "pack": {
                "description": ${jsonString(description)},
                "min_format": [
                  ${format.major},
                  ${format.minor}
                ],
                "max_format": [
                  ${format.major},
                  ${format.minor}
                ]
              }
            }
        """.trimIndent()
    }

    private fun jsonString(value: String): String =
        buildString {
            append('"')
            value.forEach { character ->
                when (character) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> {
                        if (character < ' ') {
                            append("\\u")
                            append(character.code.toString(16).padStart(4, '0'))
                        } else {
                            append(character)
                        }
                    }
                }
            }
            append('"')
        }

}
