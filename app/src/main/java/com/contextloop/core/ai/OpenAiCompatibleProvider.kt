package com.contextloop.core.ai

import com.contextloop.core.model.AiProvider
import com.contextloop.core.model.AiProviderConfig
import com.contextloop.core.model.AppResult
import com.contextloop.core.model.Difficulty
import com.contextloop.core.model.GeneratedSentenceDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class OpenAiCompatibleProvider : AiProvider {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun testConnection(config: AiProviderConfig): AppResult<String> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext AppResult.Failure("Please fill Base URL, API Key, and Model.")
        }
        val body = buildJsonObject {
            put("model", config.model)
            put("temperature", 0)
            put("max_tokens", 12)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "Reply with only: OK")
                })
            })
        }.toString()

        when (val response = executeChat(config, body)) {
            is AppResult.Success -> AppResult.Success("Connected successfully (${config.model})")
            is AppResult.Failure -> response
        }
    }

    override suspend fun generateSentences(
        config: AiProviderConfig,
        term: String,
        optionalMeaning: String,
        count: Int,
        existingSamples: List<String>
    ): AppResult<List<GeneratedSentenceDraft>> = withContext(Dispatchers.IO) {
        if (!config.isConfigured) {
            return@withContext AppResult.Failure("AI Provider is not configured. Open Settings first.")
        }
        val avoidBlock = if (existingSamples.isNotEmpty()) {
            existingSamples.takeLast(25).joinToString(separator = "\n") { "- $it" }
        } else {
            "(none yet)"
        }
        val meaningHint = if (optionalMeaning.isNotBlank()) " (User meaning note: $optionalMeaning)" else ""

        val systemPrompt = buildString {
            append("You are an expert English language educator and Persian translator. ")
            append("Generate natural, modern, spoken and written English sentences for contextual immersion learning. ")
            append("Return ONLY valid JSON: an object with a single key \"sentences\" containing an array of objects. ")
            append("Each object must have keys: english, persian, category, difficulty (EASY|MEDIUM|HARD), grammar.")
        }

        val userPrompt = buildString {
            append("Target vocabulary/expression: \"").append(term).append("\"").append(meaningHint).append("\n")
            append("Generate exactly ").append(count).append(" diverse, natural English sentences containing this target word or phrase (natural inflections allowed).\n")
            append("Rules:\n")
            append("- Cover distinct meanings, everyday conversation, work/study, idioms, figurative uses, questions, and varied tenses.\n")
            append("- NEVER produce sentences that differ only by swapping pronouns/subjects.\n")
            append("- Length: 6 to 22 words per sentence.\n")
            append("- Provide accurate, fluent, natural Persian (فارسی) translation for every sentence.\n")
            append("- Do NOT duplicate or closely mimic these existing sentences:\n")
            append(avoidBlock)
        }

        val payload = buildJsonObject {
            put("model", config.model)
            put("temperature", 0.85)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                })
            })
        }.toString()

        when (val result = executeChat(config, payload)) {
            is AppResult.Failure -> result
            is AppResult.Success -> parseDrafts(term, result.data)
        }
    }

    private fun executeChat(config: AiProviderConfig, jsonBody: String): AppResult<String> {
        val url = buildEndpointUrl(config.baseUrl)
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${config.apiKey}")
            .addHeader("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(jsonMediaType))
            .build()

        return runCatching {
            client.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val friendly = when (resp.code) {
                        401, 403 -> "Authentication failed (${resp.code}). Check your API Key."
                        404 -> "Endpoint or model not found (404). Check Base URL and Model name."
                        429 -> "Rate limit reached (429). Please wait and try again."
                        else -> "Server error (${resp.code}): ${raw.take(220)}"
                    }
                    return AppResult.Failure(friendly)
                }
                val root = json.parseToJsonElement(raw).jsonObject
                val content = root["choices"]
                    ?.jsonArray
                    ?.firstOrNull()
                    ?.jsonObject
                    ?.get("message")
                    ?.jsonObject
                    ?.get("content")
                    ?.jsonPrimitive
                    ?.contentOrNull
                if (content.isNullOrBlank()) {
                    AppResult.Failure("AI response had no message content.")
                } else {
                    AppResult.Success(content)
                }
            }
        }.getOrElse { ex ->
            AppResult.Failure("Network error: ${ex.message ?: ex::class.java.simpleName}", ex)
        }
    }

    private fun parseDrafts(term: String, rawContent: String): AppResult<List<GeneratedSentenceDraft>> {
        return runCatching {
            val cleaned = extractJsonBlock(rawContent)
            val element = json.parseToJsonElement(cleaned)
            val array: JsonArray = when (element) {
                is JsonArray -> element
                is JsonObject -> element["sentences"]?.jsonArray
                    ?: element.values.firstOrNull { it is JsonArray }?.jsonArray
                    ?: throw IllegalStateException("No JSON array found in AI response.")
                else -> throw IllegalStateException("Unexpected JSON format.")
            }
            val drafts = array.mapNotNull { item ->
                val obj = item.jsonObject
                val en = obj["english"]?.jsonPrimitive?.contentOrNull
                    ?: obj["english_sentence"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val fa = obj["persian"]?.jsonPrimitive?.contentOrNull
                    ?: obj["persian_translation"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                val category = obj["category"]?.jsonPrimitive?.contentOrNull
                    ?: obj["usage_category"]?.jsonPrimitive?.contentOrNull
                    ?: "General"
                val diffStr = obj["difficulty"]?.jsonPrimitive?.contentOrNull.orEmpty().uppercase()
                val diff = runCatching { Difficulty.valueOf(diffStr) }.getOrDefault(Difficulty.MEDIUM)
                val grammar = obj["grammar"]?.jsonPrimitive?.contentOrNull
                    ?: obj["grammar_structure"]?.jsonPrimitive?.contentOrNull
                    ?: "Natural"

                GeneratedSentenceDraft(
                    targetTerm = term,
                    englishText = en,
                    persianTranslation = fa,
                    usageCategory = category,
                    difficulty = diff,
                    grammarStructure = grammar
                )
            }
            if (drafts.isEmpty()) {
                AppResult.Failure("AI returned zero parseable sentences.")
            } else {
                AppResult.Success(drafts)
            }
        }.getOrElse { ex ->
            AppResult.Failure("Failed to parse AI JSON: ${ex.message}", ex)
        }
    }

    private fun extractJsonBlock(raw: String): String {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val firstObj = stripped.indexOf('{')
        val firstArr = stripped.indexOf('[')
        val start = when {
            firstObj >= 0 && firstArr >= 0 -> minOf(firstObj, firstArr)
            firstObj >= 0 -> firstObj
            firstArr >= 0 -> firstArr
            else -> return stripped
        }
        val end = maxOf(stripped.lastIndexOf('}'), stripped.lastIndexOf(']'))
        return if (end > start) stripped.substring(start, end + 1) else stripped
    }

    private fun buildEndpointUrl(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        return if (clean.endsWith("/chat/completions")) clean else "$clean/chat/completions"
    }
}
