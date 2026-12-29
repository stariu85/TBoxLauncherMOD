package vad.dashing.tbox.assistant

internal data class AssistantTurn(
    val userText: String,
    val assistantReply: String,
)

internal sealed interface AssistantCloudResult {
    data class Answer(val text: String, val providerName: String) : AssistantCloudResult
    data class NotConfigured(val reason: String) : AssistantCloudResult
    data class Error(val message: String) : AssistantCloudResult
}

/**
 * Extension point for routing non-vehicle questions to a heavier cloud LLM.
 * Intentionally left unconfigured for the local-only test phase.
 */
internal interface AssistantCloudFallback {
    val isConfigured: Boolean

    suspend fun ask(
        query: String,
        vehicleContext: String,
        history: List<AssistantTurn>,
    ): AssistantCloudResult
}

internal object UnconfiguredAssistantCloudFallback : AssistantCloudFallback {
    override val isConfigured: Boolean = false

    override suspend fun ask(
        query: String,
        vehicleContext: String,
        history: List<AssistantTurn>,
    ): AssistantCloudResult = AssistantCloudResult.NotConfigured(
        reason = "Этот вопрос вне команд автомобиля, а облачная модель пока не подключена.",
    )
}
