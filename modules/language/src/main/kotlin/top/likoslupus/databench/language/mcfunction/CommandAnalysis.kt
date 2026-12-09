package top.likoslupus.databench.language.mcfunction

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.CancellationToken

/**
 * One command text handed to the Minecraft-facing Brigadier adapter.
 *
 * [sourceOffset] is the absolute UTF-16 offset of `text[0]` in the document. The adapter returns
 * ranges relative to [text]; the pure language layer maps them back through [sourceOffset].
 */
data class CommandSourceLine(
    val lineNumber: Int,
    val text: String,
    val sourceOffset: Int,
) {

    init {
        require(lineNumber >= 0) { "lineNumber must not be negative" }
        require(sourceOffset >= 0) { "sourceOffset must not be negative" }
    }

}

data class CommandBatchAnalysisRequest(
    val lines: List<CommandSourceLine>,
    val cancellation: CancellationToken = CancellationToken.NONE,
)

data class CommandBatchAnalysis(
    val analyses: List<CommandLineAnalysis>,
    val elapsedNanos: Long = 0L,
)

enum class CommandArgumentKind {

    FUNCTION_OR_TAG,
    OBJECTIVE,
    LOOT_TABLE,
    PREDICATE,
    ITEM_MODIFIER,
    REGISTRY_RESOURCE,
    OTHER,

}

enum class CommandArgumentRole {

    REFERENCE,
    DECLARATION,

}

data class CommandArgumentAnalysis(
    val name: String,
    val kind: CommandArgumentKind,
    val role: CommandArgumentRole,
    val relativeRange: TextRange,
    val text: String,
    val registryId: String? = null,
    val acceptsTag: Boolean = false,
)

sealed interface CommandLineAnalysis {

    val arguments: List<CommandArgumentAnalysis>

    val cursor: Int

    data class Parsed(
        override val arguments: List<CommandArgumentAnalysis>,
        override val cursor: Int,
    ) : CommandLineAnalysis

    data class Invalid(
        override val arguments: List<CommandArgumentAnalysis>,
        override val cursor: Int,
        val message: String,
    ) : CommandLineAnalysis

    data class Dynamic(
        val reason: String,
    ) : CommandLineAnalysis {

        override val arguments: List<CommandArgumentAnalysis> = emptyList()
        override val cursor: Int = 0

    }

    data class Unavailable(
        val reason: String,
    ) : CommandLineAnalysis {

        override val arguments: List<CommandArgumentAnalysis> = emptyList()
        override val cursor: Int = 0

    }

    data class InternalFailure(
        val message: String,
    ) : CommandLineAnalysis {

        override val arguments: List<CommandArgumentAnalysis> = emptyList()
        override val cursor: Int = 0

    }

}
