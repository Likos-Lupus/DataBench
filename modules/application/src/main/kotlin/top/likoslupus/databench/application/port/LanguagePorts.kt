package top.likoslupus.databench.application.port

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.mcfunction.CommandBatchAnalysis
import top.likoslupus.databench.language.mcfunction.CommandBatchAnalysisRequest
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import java.util.concurrent.CompletionStage

interface BrigadierCommandAnalysisPort {

    /** Parsed arguments depend only on command text within one runtime generation. */
    val reusableByText: Boolean get() = false

    fun analyze(request: CommandBatchAnalysisRequest): CompletionStage<CommandBatchAnalysis>

}

interface RuntimeLanguageDataPort {

    fun capture(): CompletionStage<RuntimeLanguageSnapshot>

    fun current(): RuntimeLanguageSnapshot?

    fun invalidate()

}

data class CodecValidationRequest(
    val stamp: AnalysisStamp,
    val descriptor: ResourceFileDescriptor,
    val text: String,
    val cancellation: CancellationToken = CancellationToken.NONE,
)

sealed interface CodecValidationResult {

    data class Valid(
        val elapsedNanos: Long,
    ) : CodecValidationResult

    data class Invalid(
        val messages: List<String>,
        val range: TextRange?,
        val rawMessage: String,
        val elapsedNanos: Long,
    ) : CodecValidationResult {

        init {
            require(messages.isNotEmpty()) { "invalid codec result must include a message" }
        }

    }

    data class Unsupported(
        val reason: String,
    ) : CodecValidationResult

    data class Unavailable(
        val reason: String,
    ) : CodecValidationResult

}

interface MinecraftCodecValidationPort {

    fun validate(request: CodecValidationRequest): CompletionStage<CodecValidationResult>

}
