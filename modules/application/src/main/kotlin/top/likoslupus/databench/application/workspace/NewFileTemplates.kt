package top.likoslupus.databench.application.workspace

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind

object NewFileTemplates {

    fun contentFor(
        path: WorkspacePath,
        profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
    ): String =
        when (WorkspacePathRules.extension(path.fileName ?: "")) {
            "mcfunction" -> ""
            "json" -> jsonResource(path)
            "mcmeta" -> packMcmeta(profile)
            else -> ""
        }

    private fun jsonResource(path: WorkspacePath): String {
        val descriptor = DataPackFileClassifier().classify(path)
        if (descriptor.isTag) return "{\"values\": []}\n"

        val content = when (descriptor.kind) {
            ResourceKind.ADVANCEMENT ->
                """{"criteria": {"trigger": {"trigger": "minecraft:impossible"}}}"""

            ResourceKind.RECIPE ->
                """{"type": "minecraft:crafting_shapeless", "ingredients": ["minecraft:stone"],""" +
                        """ "result": {"id": "minecraft:stone_button"}}"""

            ResourceKind.LOOT_TABLE -> """{"type": "minecraft:generic", "pools": []}"""
            ResourceKind.PREDICATE, ResourceKind.ITEM_MODIFIER -> "[]"
            else -> "{}"
        }
        return content + "\n"
    }

    fun packMcmeta(
        profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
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
