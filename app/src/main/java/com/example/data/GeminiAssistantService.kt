package com.example.data

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import retrofit2.HttpException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class ChatMessage(
    val id: String = java.util.UUID.randomUUID().toString(),
    val role: String, // "user" or "assistant"
    val content: String,
    val timestamp: Long = System.currentTimeMillis(),
    val slotUsed: String? = null // e.g. "Slot 3 • Gemini 3.5 Flash-Lite"
)

data class GeminiAssistantResult(
    val reply: String,
    val successfulSlot: String,
    val successfulModel: String = "",
    val fallbackAttempts: List<String> = emptyList()
)

class GeminiAssistantService {

    companion object {
        private const val TAG = "GeminiAssistantService"

        const val FAST_CHAT_MODEL = "gemini-3.5-flash-lite"
        const val PREVIEW_CHAT_MODEL = "gemini-3-flash-preview"
        const val FALLBACK_CHAT_MODEL = "gemini-3.6-flash"

        /**
         * Gemini models ordered for fast conversational replies:
         * 1. gemini-3.5-flash-lite: Ultra-fast conversational latency & high throughput
         * 2. gemini-3-flash-preview: Fast modern preview fallback
         * 3. gemini-3.6-flash: Capable full flash fallback
         */
        val CONVERSATIONAL_MODELS = listOf(
            FAST_CHAT_MODEL,
            PREVIEW_CHAT_MODEL,
            FALLBACK_CHAT_MODEL
        )

        fun getModelsForQuery(@Suppress("UNUSED_PARAMETER") userPrompt: String): List<String> {
            return CONVERSATIONAL_MODELS
        }

        fun getReadableModelName(modelId: String): String = when (modelId) {
            FAST_CHAT_MODEL -> "Gemini 3.5 Flash-Lite"
            PREVIEW_CHAT_MODEL -> "Gemini 3 Flash Preview"
            FALLBACK_CHAT_MODEL -> "Gemini 3.6 Flash"
            else -> modelId
        }

        /**
         * Builds ordered key slots starting from API Key 3 -> API Key 2 -> API Key 1.
         */
        fun buildOrderedKeySlots(
            apiKeySlot1: String,
            apiKeySlot2: String,
            apiKeySlot3: String,
            fallbackEnvKey: String = ""
        ): List<Pair<String, String>> {
            fun cleanKey(raw: String): String = raw.trim().removeSurrounding("\"").removeSurrounding("'").trim()
            val keySlots = mutableListOf<Pair<String, String>>()
            val slot3Clean = cleanKey(apiKeySlot3)
            val slot2Clean = cleanKey(apiKeySlot2)
            val slot1Clean = cleanKey(apiKeySlot1)
            val envClean = cleanKey(fallbackEnvKey)

            if (slot3Clean.isNotBlank()) keySlots.add("Slot 3" to slot3Clean)
            if (slot2Clean.isNotBlank()) keySlots.add("Slot 2" to slot2Clean)
            if (slot1Clean.isNotBlank()) keySlots.add("Slot 1" to slot1Clean)
            if (envClean.isNotBlank() && keySlots.none { it.second == envClean }) {
                keySlots.add("Env Key" to envClean)
            }
            return keySlots
        }
    }

    /**
     * Executes conversational assistant query via Gemini API.
     * - API key order: Slot 3 -> Slot 2 -> Slot 1
     * - Model order: gemini-3.5-flash-lite -> gemini-3-flash-preview -> gemini-3.6-flash
     * - Uses local pre-calculated metrics & falls back to offline engine if keys/network fail.
     */
    suspend fun askAssistant(
        userPrompt: String,
        conversationHistory: List<ChatMessage>,
        expenses: List<Expense>,
        foodLogs: List<FoodLog>,
        calorieMaintenance: Int,
        apiKeySlot1: String,
        apiKeySlot2: String,
        apiKeySlot3: String,
        fallbackEnvKey: String = ""
    ): Result<GeminiAssistantResult> = withContext(Dispatchers.IO) {

        val keySlots = buildOrderedKeySlots(
            apiKeySlot1 = apiKeySlot1,
            apiKeySlot2 = apiKeySlot2,
            apiKeySlot3 = apiKeySlot3,
            fallbackEnvKey = fallbackEnvKey
        )

        if (keySlots.isEmpty()) {
            val offlineReply = LocalMetricsAggregator.generateOfflineResponse(
                userPrompt = userPrompt,
                expenses = expenses,
                foodLogs = foodLogs,
                calorieMaintenance = calorieMaintenance
            )
            return@withContext Result.success(
                GeminiAssistantResult(
                    reply = offlineReply,
                    successfulSlot = "Local (Offline)",
                    successfulModel = "Pre-calculated Engine",
                    fallbackAttempts = listOf("No Gemini API keys configured. Used local pre-calculated metrics directly.")
                )
            )
        }

        val systemPrompt = buildSystemPrompt(userPrompt, expenses, foodLogs, calorieMaintenance)
        val errors = mutableListOf<String>()
        val modelsToTry = getModelsForQuery(userPrompt)

        for ((slotName, apiKey) in keySlots) {
            var isKeyAuthError = false
            for (modelId in modelsToTry) {
                val readableModel = getReadableModelName(modelId)
                try {
                    Log.d(TAG, "Attempting Gemini completion on $slotName with $readableModel ($modelId)...")
                    val result = callGeminiCompletion(
                        apiKey = apiKey,
                        modelId = modelId,
                        systemPrompt = systemPrompt,
                        conversationHistory = conversationHistory,
                        userPrompt = userPrompt
                    )
                    Log.d(TAG, "Successfully received response from Gemini on $slotName using $readableModel")
                    return@withContext Result.success(
                        GeminiAssistantResult(
                            reply = result,
                            successfulSlot = slotName,
                            successfulModel = readableModel,
                            fallbackAttempts = errors.toList()
                        )
                    )
                } catch (e: Exception) {
                    val rawMsg = extractErrorMessage(e)
                    val errorMsg = "$slotName [$readableModel]: $rawMsg"
                    Log.w(TAG, "Failed request: $errorMsg", e)
                    errors.add(errorMsg)

                    // If API key is invalid or unauthorized, skip remaining models for this key slot
                    val isAuth = (e is HttpException && (e.code() == 401 || e.code() == 403)) ||
                        rawMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                        rawMsg.contains("API key not valid", ignoreCase = true) ||
                        rawMsg.contains("Unauthorized", ignoreCase = true) ||
                        rawMsg.contains("PERMISSION_DENIED", ignoreCase = true)

                    if (isAuth) {
                        isKeyAuthError = true
                        break
                    }
                }
            }
            if (isKeyAuthError) {
                Log.d(TAG, "$slotName rejected API key authentication, skipping remaining models for this slot.")
            }
        }

        // Offline Fallback when all network endpoints / quotas fail
        val offlineReply = LocalMetricsAggregator.generateOfflineResponse(
            userPrompt = userPrompt,
            expenses = expenses,
            foodLogs = foodLogs,
            calorieMaintenance = calorieMaintenance
        )
        Result.success(
            GeminiAssistantResult(
                reply = offlineReply,
                successfulSlot = "Local (Fallback)",
                successfulModel = "Pre-calculated Engine",
                fallbackAttempts = errors.toList()
            )
        )
    }

    private fun extractErrorMessage(e: Exception): String {
        if (e is HttpException) {
            val code = e.code()
            val body = try { e.response()?.errorBody()?.string().orEmpty() } catch (_: Exception) { "" }
            val parsedMsg = try {
                JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
            } catch (_: Exception) { "" }
            return if (parsedMsg.isNotBlank()) "HTTP $code: $parsedMsg" else "HTTP $code: $body"
        }
        return e.message ?: e.javaClass.simpleName
    }

    private suspend fun callGeminiCompletion(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        conversationHistory: List<ChatMessage>,
        userPrompt: String
    ): String {
        val rootJson = JSONObject()

        // 1. System Instruction (Database as ONLY source of truth)
        val systemParts = JSONArray().apply {
            put(JSONObject().apply { put("text", systemPrompt) })
        }
        rootJson.put("systemInstruction", JSONObject().apply {
            put("parts", systemParts)
        })

        // 2. Clean and sanitize past dialogue turns
        val validHistory = conversationHistory.filter { msg ->
            val content = msg.content.trim()
            content.isNotEmpty() &&
                !content.startsWith("⚠️") &&
                msg.slotUsed != "Failed" &&
                !(msg.role == "user" && content == userPrompt.trim())
        }

        val recentHistory = validHistory.takeLast(6)
        val contentsArray = JSONArray()

        // Gemini contents must start with a "user" turn and strictly alternate "user" -> "model"
        var lastRole: String? = null
        for (msg in recentHistory) {
            val role = if (msg.role == "user") "user" else "model"
            if (lastRole == null && role != "user") {
                continue
            }
            if (role != lastRole) {
                val contentObj = JSONObject().apply {
                    put("role", role)
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", msg.content.trim()) })
                    })
                }
                contentsArray.put(contentObj)
                lastRole = role
            }
        }

        // Ensure strict alternation before appending final user message
        if (lastRole == "user" && contentsArray.length() > 0) {
            contentsArray.remove(contentsArray.length() - 1)
        }

        // 3. Current user question
        contentsArray.put(JSONObject().apply {
            put("role", "user")
            put("parts", JSONArray().apply {
                put(JSONObject().apply { put("text", userPrompt.trim()) })
            })
        })

        rootJson.put("contents", contentsArray)
        rootJson.put("generationConfig", JSONObject().apply {
            put("temperature", 0.2)
            put("maxOutputTokens", 1024)
        })

        val requestBody = rootJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val responseBody = GeminiClient.service.generateContent(modelId, apiKey, requestBody)
        val responseText = responseBody.string()

        val jsonResponse = JSONObject(responseText)
        val candidates = jsonResponse.optJSONArray("candidates")
        if (candidates != null && candidates.length() > 0) {
            val firstCandidate = candidates.getJSONObject(0)
            val contentObj = firstCandidate.optJSONObject("content")
            val parts = contentObj?.optJSONArray("parts")
            if (parts != null && parts.length() > 0) {
                val textBuilder = StringBuilder()
                for (i in 0 until parts.length()) {
                    val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
                    if (partText.isNotEmpty()) {
                        textBuilder.append(partText)
                    }
                }
                val finalReply = textBuilder.toString().trim()
                if (finalReply.isNotEmpty()) {
                    return finalReply
                }
            }
        }

        throw Exception("Gemini returned an empty response.")
    }

    fun formatDatabaseDateTimeForAi(timestamp: Long): String {
        val date = Date(timestamp)
        val monthDayFormat = SimpleDateFormat("MMMM dd 'at'", Locale.US)
        val timeFormat = SimpleDateFormat("h:mma", Locale.US)
        return "${monthDayFormat.format(date)} ${timeFormat.format(date).lowercase(Locale.US)}"
    }

    private fun buildSystemPrompt(
        userPrompt: String,
        expenses: List<Expense>,
        foodLogs: List<FoodLog>,
        calorieMaintenance: Int
    ): String {
        val now = Calendar.getInstance()
        val dateOnlyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val timeFormat = SimpleDateFormat("h:mm a", Locale.US)
        val dayOfWeekFormat = SimpleDateFormat("EEEE", Locale.getDefault())

        val todayDateStr = dateOnlyFormat.format(now.time)
        val todayDayOfWeek = dayOfWeekFormat.format(now.time)
        val currentTimeStr = timeFormat.format(now.time)
        val nowFormatted = "$todayDateStr ($todayDayOfWeek) at $currentTimeStr"

        val yesterdayCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        val yesterdayDateStr = dateOnlyFormat.format(yesterdayCal.time)
        val yesterdayDayOfWeek = dayOfWeekFormat.format(yesterdayCal.time)

        val precalcMetrics = LocalMetricsAggregator.calculateMetrics(
            query = userPrompt,
            expenses = expenses,
            foodLogs = foodLogs,
            calorieMaintenance = calorieMaintenance,
            referenceCal = now
        )
        val compressedMetricsSummary = LocalMetricsAggregator.buildCompressedSummary(precalcMetrics, calorieMaintenance)

        val relevantExpenses = precalcMetrics.filteredExpenses.sortedByDescending { it.timestamp }.take(10)
        val expenseEntries = if (relevantExpenses.isEmpty()) {
            "(No relevant expenses recorded for this timeframe.)"
        } else {
            relevantExpenses.joinToString(separator = "\n") { exp ->
                val expDateStr = formatDatabaseDateTimeForAi(exp.timestamp)
                val notesStr = if (exp.notes.isNotBlank()) " | Note: ${exp.notes}" else ""
                "- [$expDateStr] Amount: ₱${String.format(Locale.US, "%.2f", exp.amount)} | Purpose: ${exp.purpose}$notesStr"
            }
        }

        val relevantFood = precalcMetrics.filteredMeals.sortedByDescending { it.timestamp }.take(10)
        val foodEntries = if (relevantFood.isEmpty()) {
            "(No relevant food intake recorded for this timeframe.)"
        } else {
            relevantFood.joinToString(separator = "\n") { food ->
                val foodDateStr = formatDatabaseDateTimeForAi(food.timestamp)
                val summaryStr = if (food.summary.isNotBlank()) " | Details: ${food.summary}" else ""
                "- [$foodDateStr] Food: ${food.name} | Calories: ${food.calories} kcal | Protein: ${food.protein}g$summaryStr"
            }
        }

        return """
You are Dona, the personal conversational AI companion for the Wealth & Health app, powered by Gemini.

CURRENT TEMPORAL ANCHORS:
- CURRENT MOMENT: $nowFormatted
- TODAY'S DATE: $todayDateStr ($todayDayOfWeek)
- YESTERDAY'S DATE: $yesterdayDateStr ($yesterdayDayOfWeek)

$compressedMetricsSummary

STRICT INSTRUCTION 1: CONVERSATIONAL & DIRECT
- You are a natural conversational AI. Speak directly, warmly, and concisely like an intelligent personal voice assistant.
- Use the PRE-AGGREGATED LOCAL METRICS SUMMARY above as your verified mathematical truth. Do NOT re-calculate or guess numbers.
- ONLY answer what is asked. Keep responses concise, spoken-friendly, and conversational (typically 1 to 3 natural sentences).

STRICT INSTRUCTION 2: TIME WORDS & DATE RANGES
- When the user asks about specific date ranges (e.g. "oct 1 to oct 14", "yesterday", "today"), report the exact pre-calculated metrics for that interval.
- If an item, expense, or food is NOT in the database, clearly state that there is no record of it.

STRICT INSTRUCTION 3: CONVERSATIONAL VALUES
- Always mention time in 12-hour AM/PM format.
- Speak and write monetary values conversationally and naturally (e.g., "₱150", "150 pesos", "about 500 pesos").

STRICT INSTRUCTION 4: READING DATES AND TIMESTAMPS FROM DATABASE
- When reading, referencing, or speaking about dates and timestamps from the local database, ALWAYS format them naturally like "October 06 at 3:45pm" (full month name, two-digit day, "at", and 12-hour time in lowercase am/pm like "3:45pm").
- For example: "On October 06 at 3:45pm, you spent ₱150 for Lunch" or "You logged Oatmeal on October 06 at 3:45pm".
- Never output raw unformatted timestamps, numeric ISO strings like "2026-10-06", or epoch milliseconds.

RELEVANT ITEM HIGHLIGHTS:
Expenses:
$expenseEntries

Food Intake:
$foodEntries
""".trimIndent()
    }
}
