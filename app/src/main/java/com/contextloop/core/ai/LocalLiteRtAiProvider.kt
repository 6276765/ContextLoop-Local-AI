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

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun testConnection(config: AiProviderConfig): AppResult<String> =
        withContext(dispatcher) {
            if (!modelManager.hasModel()) {
                return@withContext AppResult.Failure(
                    "Download the offline Qwen3 model in Settings first (${LocalModelManager.MODEL_SIZE_LABEL})."
                )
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
            return@withContext AppResult.Failure(
                "Offline AI model is not installed. Open Settings → On-device AI and download the Qwen3 model first."
            )
        }

        try {
            val activeEngine = ensureEngine()
            val output = mutableListOf<GeneratedSentenceDraft>()
            val seen = existingSamples.map(::normalize).toMutableSet()
            var remaining = count.coerceAtLeast(1)
            var attempts = 0

            // Small batches reduce truncation and malformed output on compact on-device models.
            val maxAttempts = (count.coerceAtLeast(1) / 3) + 5

            while (remaining > 0 && attempts < maxAttempts) {
                attempts++
                val batchCount = minOf(3, remaining)
                val avoid = (existingSamples + output.map { it.englishText })
                    .takeLast(35)
                    .joinToString("\n") { "- $it" }
                    .ifBlank { "(none)" }

                val system = """
                    You are a careful English teacher and fluent Persian translator.
                    Create useful, natural, modern English example sentences for vocabulary learning.
                    Output ONLY one valid JSON object. Do not use markdown, code fences, comments, or explanations.
                    Use exactly this structure:
                    {"sentences":[{"english":"...","persian":"...","category":"...","difficulty":"EASY","grammar":"..."}]}
                    Return exactly $batchCount sentence objects.
                    Every English sentence must naturally contain the target word or phrase.
                    Persian translations must be accurate and fluent.
                    Do not create duplicates or merely change pronouns.
                    Close every JSON string, object, array, and the final JSON object correctly.
                """.trimIndent()

                val prompt = buildString {
                    append("/no_think\n")
                    append("Target word or phrase: ").append(term).append('\n')
                    if (optionalMeaning.isNotBlank()) {
                        append("Meaning hint: ").append(optionalMeaning).append('\n')
                    }
                    append("Create exactly ").append(batchCount)
                        .append(" short, natural examples. Prefer 6–18 words.\n")
                    append("Vary contexts and grammar. Do not repeat these examples:\n")
                    append(avoid)
                    append("\nReturn JSON only.")
                }

                val conversation = activeEngine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(system),
                        samplerConfig = SamplerConfig(
                            topK = 20,
                            topP = 0.9,
                            temperature = 0.25
                        )
                    )
                )

                val response = StringBuilder()
                conversation.use { chat ->
                    chat.sendMessageAsync(prompt).collect { chunk ->
                        response.append(chunk.toString())
                    }
                }

                val parsed = parseDrafts(term, response.toString())
                val fresh = parsed.filter { draft ->
                    val key = normalize(draft.englishText)
                    key.isNotBlank() && seen.add(key)
                }

                output += fresh.take(remaining)
                remaining = count - output.size

                // If a batch produced nothing, make another smaller attempt instead of stopping immediately.
            }

            if (output.isEmpty()) {
                AppResult.Failure(
                    "The offline model responded, but its answer could not be read. Please tap Generate again."
                )
            } else {
                AppResult.Success(output)
            }
        } catch (e: Exception) {
            AppResult.Failure(
                "On-device AI error: ${e.message ?: e::class.java.simpleName}",
                e
            )
        }
    }

    private fun ensureEngine(): Engine {
        engine?.let { return it }
        val file = modelManager.modelFile
        check(file.exists()) { "Model file is missing." }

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
        if (raw.isBlank()) return emptyList()

        // First try normal JSON parsing. This is the preferred path.
        val extracted = extractJson(raw)
        val strictResult = runCatching {
            val root = json.parseToJsonElement(extracted)
            val array = when (root) {
                is JsonArray -> root
                is JsonObject -> root["sentences"]?.jsonArray
                    ?: root.values.firstOrNull { it is JsonArray } as? JsonArray
                    ?: return@runCatching emptyList()
                else -> return@runCatching emptyList()
            }
            array.mapNotNull { item ->
                runCatching { item.jsonObject.toDraft(term) }.getOrNull()
            }
        }.getOrNull()

        if (!strictResult.isNullOrEmpty()) return strictResult

        // Recovery path: some small models truncate the outer JSON or add stray
        // punctuation. Read each sentence object independently so one bad item
        // does not discard all the valid sentences in the response.
        val sentenceParts = Regex("(?=\\\"english\\\"\\s*:)").split(raw)
        return sentenceParts.mapNotNull { part ->
            val english = extractStringField(part, "english") ?: return@mapNotNull null
            val persian = extractStringField(part, "persian") ?: return@mapNotNull null
            if (english.isBlank() || persian.isBlank()) return@mapNotNull null

            val category = extractStringField(part, "category") ?: "General"
            val difficultyText = extractStringField(part, "difficulty")
                ?: "MEDIUM"
            val difficulty = runCatching {
                Difficulty.valueOf(difficultyText.uppercase())
            }.getOrDefault(Difficulty.MEDIUM)
            val grammar = extractStringField(part, "grammar") ?: "Natural"

            GeneratedSentenceDraft(
                term,
                english.trim(),
                persian.trim(),
                category.trim(),
                difficulty,
                grammar.trim()
            )
        }.distinctBy { normalize(it.englishText) }
    }

    private fun JsonObject.toDraft(term: String): GeneratedSentenceDraft? {
        val english = this["english"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val persian = this["persian"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (english.isBlank() || persian.isBlank()) return null

        val category = this["category"]?.jsonPrimitive?.contentOrNull ?: "General"
        val difficulty = runCatching {
            Difficulty.valueOf(
                this["difficulty"]?.jsonPrimitive?.contentOrNull.orEmpty().uppercase()
            )
        }.getOrDefault(Difficulty.MEDIUM)
        val grammar = this["grammar"]?.jsonPrimitive?.contentOrNull ?: "Natural"

        return GeneratedSentenceDraft(term, english, persian, category, difficulty, grammar)
    }

    /**
     * Extracts a JSON string value and decodes escapes such as \\" and \\n.
     * This also works when the surrounding JSON object is incomplete.
     */
    private fun extractStringField(source: String, field: String): String? {
        val pattern = Regex(
            "\\\"${Regex.escape(field)}\\\"\\s*:\\s*\\\"((?:\\\\\\\\.|[^\\\"\\\\\\\\])*)\\\""
        )
        val encoded = pattern.find(source)?.groupValues?.getOrNull(1) ?: return null
        return runCatching {
            json.parseToJsonElement("\"$encoded\"").jsonPrimitive.content
        }.getOrNull()
    }

    /**
     * Finds the first complete JSON object/array while respecting quoted strings.
     * Text after the completed JSON (for example a model's closing punctuation) is ignored.
     */
    private fun extractJson(raw: String): String {
        val text = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val start = text.indexOfFirst { it == '{' || it == '[' }
        if (start < 0) return text

        val stack = ArrayDeque<Char>()
        var inString = false
        var escaped = false

        for (index in start until text.length) {
            val char = text[index]

            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }

            when (char) {
                '"' -> inString = true
                '{' -> stack.addLast('}')
                '[' -> stack.addLast(']')
                '}', ']' -> {
                    if (stack.isNotEmpty() && stack.last() == char) {
                        stack.removeLast()
                        if (stack.isEmpty()) return text.substring(start, index + 1)
                    } else {
                        return text.substring(start, index + 1)
                    }
                }
            }
        }

        // Return the incomplete tail so the per-sentence recovery can try to salvage it.
        return text.substring(start)
    }

    private fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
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
        if (config.useLocalModel) {
            local.generateSentences(config, term, optionalMeaning, count, existingSamples)
        } else {
            cloud.generateSentences(config, term, optionalMeaning, count, existingSamples)
        }
}
