package com.contextloop.core.ai

import com.contextloop.core.model.AiProvider
import com.contextloop.core.model.AiProviderConfig
import com.contextloop.core.model.AppResult
import com.contextloop.core.model.Difficulty
import com.contextloop.core.model.GeneratedSentenceDraft
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.Executors

/** Fully on-device sentence generation. No API key, account, subscription, or network is used after model download. */
class LocalLiteRtAiProvider(
    private val modelManager: LocalModelManager,
    cacheDirectory: String
) : AiProvider {

    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "contextloop-local-llm").apply { isDaemon = true }
    }
    private val dispatcher = worker.asCoroutineDispatcher()
    private val cacheDir = cacheDirectory
    private var engine: Engine? = null

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun testConnection(config: AiProviderConfig): AppResult<String> = withContext(dispatcher) {
        if (!modelManager.hasModel()) {
            return@withContext AppResult.Failure("Download the offline Qwen3 model in Settings first (${LocalModelManager.MODEL_SIZE_LABEL}).")
        }
        try {
            ensureEngine()
            AppResult.Success("On-device Qwen3 model is ready. No API key is used.")
        } catch (e: Exception) {
            AppResult.Failure("Could not load the on-device model: ${e.message}", e)
        }
    }

    override suspend fun generateSentences(
        config: AiProviderConfig,
        term: String,
        optionalMeaning: String,
        count: Int,
        existingSamples: List<String>
    ): AppResult<List<GeneratedSentenceDraft>> = withContext(dispatcher) {
        if (!modelManager.hasModel()) {
            return@withContext AppResult.Failure("Offline AI model is not installed. Open Settings → On-device AI and download the Qwen3 model first.")
        }
        try {
            val activeEngine = ensureEngine()
            val output = mutableListOf<GeneratedSentenceDraft>()
            val seen = (existingSamples + emptyList()).map(::normalize).toMutableSet()
            // Small batches are more reliable for a compact 0.6B model and keep prompts within its context window.
            var remaining = count.coerceAtLeast(1)
            var attempts = 0
            while (remaining > 0 && attempts < (count / 4 + 4)) {
                attempts++
                val batchCount = minOf(5, remaining + 2)
                val avoid = (existingSamples + output.map { it.englishText }).takeLast(35)
                    .joinToString("\n") { "- $it" }.ifBlank { "(none)" }
                val system = """
                    You are a careful English teacher and fluent Persian translator.
                    Produce useful, natural, modern English examples for vocabulary learning.
                    Return ONLY valid JSON, without markdown or explanations.
                    Required format: {"sentences":[{"english":"...","persian":"...","category":"...","difficulty":"EASY|MEDIUM|HARD","grammar":"..."}]}
                    Every English sentence must naturally contain the target word or phrase (normal inflections are allowed).
                    Persian translations must be accurate and fluent. Never invent unnatural collocations.
                    Do not produce near-duplicates or sentences that only swap pronouns.
                """.trimIndent()
                val prompt = buildString {
                    append("/no_think\n")
                    append("Target word or phrase: ").append(term).append('\n')
                    if (optionalMeaning.isNotBlank()) append("Meaning hint: ").append(optionalMeaning).append('\n')
                    append("Generate exactly ").append(batchCount).append(" different short, natural examples.\n")
                    append("Vary everyday contexts, meanings, collocations, grammar, and sentence types. Prefer 6–18 words.\n")
                    append("Do not repeat or imitate these examples:\n").append(avoid)
                }
                val conversation = activeEngine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        samplerConfig = SamplerConfig(topK = 20, topP = 0.9, temperature = 0.45)
                    )
                )
                val response = StringBuilder()
                conversation.use { chat ->
                    chat.sendMessageAsync(prompt).collect { chunk -> response.append(chunk.toString()) }
                }
                val parsed = parseDrafts(term, response.toString())
                val fresh = parsed.filter { draft ->
                    val key = normalize(draft.englishText)
                    key.isNotBlank() && seen.add(key)
                }
                output += fresh.take(remaining)
                remaining = count - output.size
                if (fresh.isEmpty()) break
            }
            if (output.isEmpty()) {
                AppResult.Failure("The on-device model did not return valid sentences. Try again or use a larger cloud model.")
            } else {
                AppResult.Success(output)
            }
        } catch (e: Exception) {
            AppResult.Failure("On-device AI error: ${e.message ?: e::class.java.simpleName}", e)
        }
    }

    private fun ensureEngine(): Engine {
        engine?.let { return it }
        val file = modelManager.modelFile
        check(file.exists()) { "Model file is missing." }
        // CPU is selected for broad device compatibility; LiteRT-LM can be switched to GPU after device testing.
        val created = Engine(
            EngineConfig(
                modelPath = file.absolutePath,
                backend = Backend.CPU(),
                cacheDir = cacheDir
            )
        )
        created.initialize()
        engine = created
        return created
    }

    private fun parseDrafts(term: String, raw: String): List<GeneratedSentenceDraft> {
        val cleaned = extractJson(raw)
        val root = json.parseToJsonElement(cleaned)
        val array: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> root["sentences"]?.jsonArray
                ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
                ?: return emptyList()
            else -> return emptyList()
        }
        return array.mapNotNull { item ->
            runCatching {
                val obj = item.jsonObject
                val english = obj["english"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val persian = obj["persian"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (english.isBlank() || persian.isBlank()) return@mapNotNull null
                val category = obj["category"]?.jsonPrimitive?.contentOrNull ?: "General"
                val difficulty = runCatching {
                    Difficulty.valueOf(obj["difficulty"]?.jsonPrimitive?.contentOrNull.orEmpty().uppercase())
                }.getOrDefault(Difficulty.MEDIUM)
                val grammar = obj["grammar"]?.jsonPrimitive?.contentOrNull ?: "Natural"
                GeneratedSentenceDraft(term, english, persian, category, difficulty, grammar)
            }.getOrNull()
        }
    }

    private fun extractJson(raw: String): String {
        val text = raw.trim()
            .removePrefix("```json").removePrefix("```JSON").removePrefix("```")
            .removeSuffix("```").trim()
        val start = minOf(text.indexOf('{').takeIf { it >= 0 } ?: Int.MAX_VALUE,
            text.indexOf('[').takeIf { it >= 0 } ?: Int.MAX_VALUE)
        if (start == Int.MAX_VALUE) return text
        val end = maxOf(text.lastIndexOf('}'), text.lastIndexOf(']'))
        return if (end > start) text.substring(start, end + 1) else text
    }

    private fun normalize(text: String): String = text.lowercase().replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
}

/** Selects local AI by default; cloud-compatible API remains an optional fallback. */
class HybridAiProvider(
    localModelManager: LocalModelManager,
    cacheDirectory: String
) : AiProvider {
    private val local = LocalLiteRtAiProvider(localModelManager, cacheDirectory)
    private val cloud = OpenAiCompatibleProvider()

    override suspend fun testConnection(config: AiProviderConfig): AppResult<String> =
        if (config.useLocalModel) local.testConnection(config) else cloud.testConnection(config)

    override suspend fun generateSentences(
        config: AiProviderConfig,
        term: String,
        optionalMeaning: String,
        count: Int,
        existingSamples: List<String>
    ): AppResult<List<GeneratedSentenceDraft>> =
        if (config.useLocalModel) local.generateSentences(config, term, optionalMeaning, count, existingSamples)
        else cloud.generateSentences(config, term, optionalMeaning, count, existingSamples)
}
