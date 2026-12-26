package com.vitalcam.app.data.insight

import ai.koog.http.client.okhttp.OkHttpKoogHttpClient
import ai.koog.prompt.Prompt
import ai.koog.prompt.executor.clients.ConnectionTimeoutConfig
import ai.koog.prompt.executor.clients.openai.OpenAILLMClient
import ai.koog.prompt.executor.clients.openai.OpenAIClientSettings
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.params.LLMParams
import com.vitalcam.app.BuildConfig
import com.vitalcam.app.data.local.PhotoEntryEntity
import com.vitalcam.app.data.vitals.VitalsReading
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Generates a short wellbeing insight for a saved capture through the Koog
 * prompt-executor OpenAI-compatible client pointed at NVIDIA NIM
 * (integrate.api.nvidia.com exposes an OpenAI-compatible chat completions API).
 *
 * Insights are best-effort: without a NIM_API_KEY or on any failure the caller
 * simply gets null and the entry keeps a null insight.
 */
class InsightRepository(
    private val apiKey: String = BuildConfig.NIM_API_KEY,
    private val modelId: String = BuildConfig.NIM_MODEL,
) {
    val isEnabled: Boolean
        get() = apiKey.isNotBlank()

    private val client: OpenAILLMClient? by lazy {
        if (!isEnabled) {
            null
        } else {
            OpenAILLMClient(
                apiKey = apiKey,
                settings = OpenAIClientSettings(
                    baseUrl = NIM_BASE_URL,
                    timeoutConfig = ConnectionTimeoutConfig(
                        requestTimeoutMillis = REQUEST_TIMEOUT_MILLIS,
                        connectTimeoutMillis = CONNECT_TIMEOUT_MILLIS,
                        socketTimeoutMillis = REQUEST_TIMEOUT_MILLIS,
                    ),
                ),
                httpClientFactory = OkHttpKoogHttpClient.Factory(),
            )
        }
    }

    private val model = LLModel(provider = LLMProvider.OpenAI, id = modelId)

    suspend fun generateInsight(
        reading: VitalsReading,
        recentEntries: List<PhotoEntryEntity>,
    ): String? {
        val llm = client ?: return null
        val prompt = Prompt.build(
            id = PROMPT_ID,
            params = LLMParams(temperature = INSIGHT_TEMPERATURE, maxTokens = MAX_OUTPUT_TOKENS),
        ) {
            system(SYSTEM_PROMPT)
            user(buildUserPrompt(reading, recentEntries))
        }
        return llm.execute(prompt, model)
            .textContent()
            .trim()
            .takeIf(String::isNotEmpty)
    }

    private fun buildUserPrompt(
        reading: VitalsReading,
        recentEntries: List<PhotoEntryEntity>,
    ): String = buildString {
        appendLine("Current measurement:")
        appendLine("- Pulse: ${reading.pulseRateBpm?.toInt() ?: "unknown"} bpm")
        appendLine("- Breathing: ${reading.breathingRateBpm?.toInt() ?: "unknown"} breaths/min")
        appendLine("- Facial expression: ${reading.facialExpression ?: "unknown"}")
        appendLine("- Captured at: ${TIMESTAMP_FORMAT.format(Instant.ofEpochMilli(reading.observedAtMillis).atZone(ZoneId.systemDefault()))}")
        if (recentEntries.isNotEmpty()) {
            appendLine()
            appendLine("Recent entries (newest first):")
            recentEntries.take(RECENT_ENTRY_LIMIT).forEach { entry ->
                val pulse = entry.pulseRateBpm?.toInt()?.toString() ?: "unknown"
                val breathing = entry.breathingRateBpm?.toInt()?.toString() ?: "unknown"
                val expression = entry.facialExpression ?: "unknown"
                appendLine("- Pulse $pulse bpm, breathing $breathing/min, expression $expression")
            }
        }
    }

    private companion object {
        const val NIM_BASE_URL = "https://integrate.api.nvidia.com"
        const val PROMPT_ID = "vitalcam-capture-insight"
        const val REQUEST_TIMEOUT_MILLIS = 30_000L
        const val CONNECT_TIMEOUT_MILLIS = 10_000L
        const val RECENT_ENTRY_LIMIT = 5
        const val INSIGHT_TEMPERATURE = 0.4
        const val MAX_OUTPUT_TOKENS = 180
        val TIMESTAMP_FORMAT: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

        val SYSTEM_PROMPT = """
            You are VitalsCam, a friendly wellness companion inside a photo diary app.
            The user just captured a selfie with camera-measured pulse, breathing, and facial
            expression readings from the Presage SmartSpectra SDK.

            Write a short insight (2-3 sentences, under 60 words) about this measurement.
            Comment on how the readings relate to typical resting ranges and, when recent
            entries are provided, whether the values look stable or are trending.
            Be warm and concrete; do not invent data that was not provided.
            These are informational wellness measurements only: never diagnose, never give
            medical advice, and never claim the readings are clinically validated.
        """.trimIndent()
    }
}
