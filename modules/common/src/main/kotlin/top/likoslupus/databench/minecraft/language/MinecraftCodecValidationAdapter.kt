package top.likoslupus.databench.minecraft.language

import com.google.gson.JsonParser
import com.mojang.serialization.DataResult
import com.mojang.serialization.JsonOps
import net.minecraft.advancements.Advancement
import net.minecraft.client.server.IntegratedServer
import net.minecraft.resources.RegistryOps
import net.minecraft.world.item.crafting.Recipe
import net.minecraft.world.level.storage.loot.LootTable
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.application.port.MinecraftCodecValidationPort
import top.likoslupus.databench.language.document.ResourceKind
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

/**
 * Conservative Minecraft Codec bridge.
 *
 * Codec errors expose text but not source offsets, so failures are returned without a fabricated
 * range. All registry-aware work happens on the integrated server thread.
 */
class MinecraftCodecValidationAdapter(
    private val server: IntegratedServer,
) : MinecraftCodecValidationPort {

    override fun validate(request: CodecValidationRequest): CompletionStage<CodecValidationResult> {
        if (!server.isRunning || server.isStopped) {
            return CompletableFuture.completedFuture(
                CodecValidationResult.Unavailable("integrated server is not running")
            )
        }
        if (request.descriptor.kind !in SUPPORTED) {
            return CompletableFuture.completedFuture(
                CodecValidationResult.Unsupported(
                    "runtime Codec validation is not implemented for ${request.descriptor.kind}"
                )
            )
        }
        return try {
            server.submit<CodecValidationResult> {
                validateOnServerThread(request)
            }
        } catch (exception: Exception) {
            CompletableFuture.completedFuture(
                CodecValidationResult.Unavailable(
                    exception.message ?: "codec validation could not be scheduled"
                )
            )
        }
    }

    private fun validateOnServerThread(request: CodecValidationRequest): CodecValidationResult {
        val started = System.nanoTime()
        if (request.cancellation.isCancellationRequested()) {
            return CodecValidationResult.Unavailable("codec validation was cancelled")
        }
        val element = try {
            JsonParser.parseString(request.text)
        } catch (exception: Exception) {
            return CodecValidationResult.Invalid(
                messages = listOf(exception.message ?: "invalid JSON"),
                range = null,
                rawMessage = exception.message ?: "invalid JSON",
                elapsedNanos = System.nanoTime() - started,
            )
        }

        val result: DataResult<*> = try {
            val ops = RegistryOps.create(JsonOps.INSTANCE, server.registryAccess())
            when (request.descriptor.kind) {
                ResourceKind.ADVANCEMENT -> Advancement.CODEC.parse(ops, element)
                ResourceKind.RECIPE -> Recipe.CODEC.parse(ops, element)
                ResourceKind.LOOT_TABLE -> LootTable.DIRECT_CODEC.parse(ops, element)
                else -> return CodecValidationResult.Unsupported(
                    "runtime Codec validation is not implemented for ${request.descriptor.kind}"
                )
            }
        } catch (exception: Exception) {
            return CodecValidationResult.Unavailable(
                exception.message ?: exception::class.java.simpleName
            )
        }

        val error = result.error().map { it.message() }.orElse(null)
        return if (error == null) {
            CodecValidationResult.Valid(elapsedNanos = System.nanoTime() - started)
        } else {
            CodecValidationResult.Invalid(
                messages = listOf(error),
                range = null,
                rawMessage = error,
                elapsedNanos = System.nanoTime() - started,
            )
        }
    }

    private companion object {

        val SUPPORTED = setOf(
            ResourceKind.ADVANCEMENT,
            ResourceKind.RECIPE,
            ResourceKind.LOOT_TABLE,
        )

    }

}
