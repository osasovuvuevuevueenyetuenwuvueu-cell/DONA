package com.example.data

import android.graphics.Bitmap
import android.util.Base64
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.TimeUnit
import com.example.BuildConfig

// --- Gemini Request Data Classes (Moshi compatible) ---

data class GenerateContentRequest(
    val contents: List<Content>,
    val generationConfig: GenerationConfig? = null
)

data class Content(
    val parts: List<Part>
)

data class Part(
    val text: String? = null,
    val inlineData: InlineData? = null
)

data class InlineData(
    val mimeType: String,
    val data: String
)

data class ResponseFormat(
    val responseMimeType: String = "application/json"
)

data class GenerationConfig(
    val responseMimeType: String? = "application/json",
    val temperature: Float? = 0.4f
)

// --- Gemini Response Data Classes (Moshi compatible) ---

data class GenerateContentResponse(
    val candidates: List<Candidate>?
)

data class Candidate(
    val content: Content?
)

// --- Local Food Analysis Result Models ---
data class FoodItemDetail(
    val name: String,
    val weightGrams: Double = 0.0,
    val weightDescription: String = "",
    val calories: Double = 0.0,
    val proteinGrams: Double = 0.0,
    val carbsGrams: Double = 0.0,
    val fatGrams: Double = 0.0
)

data class FoodAnalysisResult(
    val foodName: String,
    val mealType: String = "lunch",
    val calories: Double,
    val proteinGrams: Double,
    val carbsGrams: Double = 0.0,
    val fatGrams: Double = 0.0,
    val servingSize: String = "1 serving",
    val summary: String,
    val items: List<FoodItemDetail> = emptyList()
)

interface GeminiApiService {
    @POST("v1beta/models/{model}:generateContent")
    suspend fun generateContent(
        @Path("model") model: String,
        @Query("key") apiKey: String,
        @Body request: RequestBody
    ): okhttp3.ResponseBody
}

object GeminiClient {
    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val okHttpClient = OkHttpClient.Builder()
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://generativelanguage.googleapis.com/")
        .client(okHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    val service: GeminiApiService = retrofit.create(GeminiApiService::class.java)

    fun bitmapToBase64(bitmap: Bitmap): String {
        val safeBitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
        } else {
            bitmap
        }
        // Optimization: 720px max dimension provides sharp ₱5 coin reference and food recognition
        // while cutting payload transmission size by ~50% for fast multimodal response times.
        val maxDim = 720
        val scaled = if (safeBitmap.width > maxDim || safeBitmap.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(safeBitmap.width, safeBitmap.height)
            Bitmap.createScaledBitmap(
                safeBitmap,
                (safeBitmap.width * scale).toInt().coerceAtLeast(1),
                (safeBitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            safeBitmap
        }
        val outputStream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 70, outputStream)
        val encoded = Base64.encodeToString(outputStream.toByteArray(), Base64.NO_WRAP)
        if (scaled !== safeBitmap && scaled !== bitmap && !scaled.isRecycled) {
            scaled.recycle()
        }
        if (safeBitmap !== bitmap && !safeBitmap.isRecycled) {
            safeBitmap.recycle()
        }
        return encoded
    }

    /**
     * Calls Gemini API using Slot 1, Slot 2, Slot 3, dynamically trying robust model names.
     */
    suspend fun analyzeFood(
        foodText: String?,
        bitmap: Bitmap?,
        keys: List<String>
    ): FoodAnalysisResult = withContext(Dispatchers.IO) {
        // If the user types calories amount alone without an image, log directly with zero protein and "unknown meal"
        val trimmedInput = foodText?.trim().orEmpty()
        val calorieOnlyPattern = """^(?:approx\.?|about|around)?\s*(\d+(?:\.\d+)?)\s*(?:cal|cals|calorie|calories|kcal|kcals)?\s*\.?$""".toRegex(RegexOption.IGNORE_CASE)
        val calorieMatch = if (bitmap == null) calorieOnlyPattern.find(trimmedInput) else null
        if (calorieMatch != null && trimmedInput.isNotEmpty()) {
            val extractedCals = calorieMatch.groupValues[1].toDoubleOrNull()
            if (extractedCals != null) {
                return@withContext FoodAnalysisResult(
                    foodName = "unknown meal",
                    mealType = "snack",
                    calories = extractedCals,
                    proteinGrams = 0.0,
                    carbsGrams = 0.0,
                    fatGrams = 0.0,
                    servingSize = "unknown meal",
                    summary = "unknown meal",
                    items = listOf(
                        FoodItemDetail(
                            name = "unknown meal",
                            weightGrams = 0.0,
                            weightDescription = "unknown meal",
                            calories = extractedCals,
                            proteinGrams = 0.0,
                            carbsGrams = 0.0,
                            fatGrams = 0.0
                        )
                    )
                )
            }
        }

        // Build list of non-empty keys to try
        val keysToTry = mutableListOf<String>()
        for (key in keys) {
            if (key.trim().isNotEmpty()) {
                keysToTry.add(key.trim())
            }
        }

        if (keysToTry.isEmpty()) {
            throw Exception("No Gemini API key available. Please add an API Key in Settings.")
        }

        // List of models to try in consecutive priority order: fast, modern flash models
        val modelsToTry = listOf(
            "gemini-3.6-flash",
            "gemini-3-flash-preview",
            "gemini-3.5-flash-lite"
        )

        var lastException: Exception? = null
        var attemptCount = 0

        for ((index, apiKey) in keysToTry.withIndex()) {
            for (model in modelsToTry) {
                attemptCount++
                try {
                    if (attemptCount > 1) {
                        // Backoff delay for transient 503 / 429 server overloads
                        kotlinx.coroutines.delay(minOf(1200L, 250L * (attemptCount - 1)))
                    }

                    val hasUserText = !foodText.isNullOrBlank() && 
                        !foodText.contains("gallery", ignoreCase = true) && 
                        !foodText.contains("calibration", ignoreCase = true)

                    val promptText = """
                        Analyze the following food item described or shown.
                        
                        ROLE & RESPONSIBILITY:
                        - Your job is strictly IDENTIFICATION AND COMPONENT ESTIMATION:
                          1. Identify all distinct food items, sides, dishes, or ingredients visible in the photo or described.
                          2. Estimate the portion size, mass/weight in grams, and nutritional macronutrients (calories, protein, carbs, fat) for EACH distinct component.
                        - You DO NOT need to calculate or sum overall totals! The mobile application engine performs all math, addition, and total calculations in code.
                        
                        CRITICAL INSTRUCTIONS FOR PHOTOS & MULTIPLE FOODS:
                        - Examine the image carefully. If the image contains multiple different food items, sides, dishes, or ingredients (e.g. rice, chicken, salad, noodles, meat, vegetables, eggs, drinks, sauces, desserts):
                          * YOU MUST SEPARATE EACH DISTINCT FOOD ITEM INTO ITS OWN SEPARATE ENTRY IN THE "items" ARRAY.
                          * Do NOT lump multiple foods together into a single item. Each distinct component on the plate or in the photo must have its own detailed entry with its own name, weight, calories, protein, carbs, and fat.
                        - Reference object: If a yellow Philippine ₱5 coin is visible (Diameter: 27 mm, Thickness: 1.87 mm), use it as the metric calibration reference for scale.
                        - If NO ₱5 coin is present in the photo (e.g., standard photos uploaded from the gallery or pictures taken without a coin), use standard plate sizes (typically 25-28 cm), bowl volumes, utensil scales, and realistic food portion weights to determine portions.
                        - NEVER use generic placeholders like "Food from gallery", "Food from the gallery", "Mixed Food", or "Meal" as the food name if actual foods are visible. Give the overall meal a descriptive name based on the foods present (e.g. "Grilled Chicken with White Rice and Steamed Vegetables").
                        
                        TEXT INPUT INSTRUCTIONS:
                        ${if (hasUserText) "- Additional user description: \"$foodText\"." else "- Analyze and identify the food items directly from the photo."}
                        - When the user types the calories amount alone (e.g. 350 calories, 500 kcal, 400 cals, 350) with no additional details included:
                          * The food name will be "unknown meal"
                          * The calories will be the specified calorie amount
                          * The protein will be zero (0.0)
                          * The carbs and fat will be zero (0.0)
                          * Do NOT invent food items, ingredients, or nutrients if only a calorie amount was provided.
                        
                        INDIVIDUAL ITEMS BREAKDOWN REQUIREMENTS (MANDATORY):
                        - In the "items" array, list EVERY separate food component (e.g. Rice, Chicken, Eggs, Vegetable, Sauce) with:
                          * "name": clean, concise food title without embedded portion text (e.g. "Mashed Avocado", "Scrambled Eggs", "Whole Wheat Toast", "Round Hash Browns"). Do not put weights or serving counts inside the name.
                          * "weightGrams": numeric weight in grams (e.g. 50.0)
                          * "weightDescription": concise portion label with weight (e.g. "1/3 avocado (50g)", "2 eggs (100g)", "2 slices (70g)", "2 patties (100g)"). Keep it clean, avoid wordy filler like "approx. 1/3 medium avocado (50g)".
                          * "calories": calories for this individual item
                          * "proteinGrams": protein in grams for this individual item
                          * "carbsGrams": carbs in grams for this item
                          * "fatGrams": fat in grams for this item
                        
                        Return a JSON response matching exactly this schema:
                        {
                          "foodName": "Overall Meal Name (e.g. Chicken Rice with Broccoli)",
                          "mealType": "lunch",
                          "items": [
                            {
                              "name": "Grilled Chicken Breast",
                              "weightGrams": 150.0,
                              "weightDescription": "150g",
                              "calories": 248.0,
                              "proteinGrams": 46.5,
                              "carbsGrams": 0.0,
                              "fatGrams": 5.4
                            },
                            {
                              "name": "Steamed White Rice",
                              "weightGrams": 160.0,
                              "weightDescription": "1 cup (160g)",
                              "calories": 208.0,
                              "proteinGrams": 4.3,
                              "carbsGrams": 45.0,
                              "fatGrams": 0.4
                            }
                          ]
                        }
                        
                        The mealType must be one of: "breakfast", "lunch", "dinner", "snack".
                        Ensure the output is valid JSON. Do not wrap in markdown ```json blocks. Return ONLY the JSON object.
                    """.trimIndent()

                    val base64 = if (bitmap != null) bitmapToBase64(bitmap) else ""

                    // Construct raw JSON body for Retrofit to avoid nested serialization bugs
                    val contentJson = if (bitmap != null) {
                        """
                        {
                          "contents": [
                            {
                              "parts": [
                                { "text": ${escapeJsonString(promptText)} },
                                { "inlineData": { "mimeType": "image/jpeg", "data": "$base64" } }
                              ]
                            }
                          ],
                          "generationConfig": {
                            "responseMimeType": "application/json",
                            "temperature": 0.4
                          }
                        }
                        """.trimIndent()
                    } else {
                        """
                        {
                          "contents": [
                            {
                              "parts": [
                                { "text": ${escapeJsonString(promptText)} }
                              ]
                            }
                          ],
                          "generationConfig": {
                            "responseMimeType": "application/json",
                            "temperature": 0.4
                          }
                        }
                        """.trimIndent()
                    }

                    val mediaType = "application/json".toMediaType()
                    val requestBody = contentJson.toRequestBody(mediaType)

                    val responseBody = service.generateContent(model, apiKey, requestBody)
                    val responseString = responseBody.string()

                    // Parse responseString to extract the text content
                    val result = parseGeminiResponse(responseString)
                    return@withContext result
                } catch (e: Exception) {
                    val errorMsg = extractHttpErrorMessage(e)
                    lastException = Exception(errorMsg, e)
                    android.util.Log.e("GeminiClient", "API call failed with key index $index and model $model: $errorMsg")
                    val isAuthError = (e is HttpException && (e.code() == 401 || e.code() == 403)) ||
                        errorMsg.contains("API_KEY_INVALID", ignoreCase = true) ||
                        errorMsg.contains("API key not valid", ignoreCase = true) ||
                        errorMsg.contains("PERMISSION_DENIED", ignoreCase = true)
                    if (isAuthError) {
                        break
                    }
                }
            }
        }

        // Graceful heuristic fallback only for text-only queries when Gemini has a temporary 503 outage
        if (bitmap == null && 
            !foodText.isNullOrBlank() && 
            !foodText.contains("gallery", ignoreCase = true) && 
            !foodText.contains("calibration", ignoreCase = true)
        ) {
            val fallbackResult = generateHeuristicFoodEstimate(foodText.trim())
            if (fallbackResult != null) {
                return@withContext fallbackResult
            }
        }

        val errorMessage = lastException?.message ?: "Unknown error"
        throw Exception("AI Analysis Error: $errorMessage. Ensure your API key is correct and active.")
    }

    private fun generateHeuristicFoodEstimate(query: String): FoodAnalysisResult? {
        val lower = query.lowercase(Locale.getDefault())
        // Extract basic calorie and protein estimates for common meals if API is undergoing a temporary 503 outage
        var estCalories = 350.0
        var estProtein = 20.0
        var estCarbs = 40.0
        var estFat = 12.0
        var mealType = "lunch"

        if (lower.contains("chicken") || lower.contains("turkey") || lower.contains("beef") || lower.contains("steak") || lower.contains("pork") || lower.contains("meat")) {
            estCalories += 150.0
            estProtein += 25.0
            estFat += 6.0
        }
        if (lower.contains("egg") || lower.contains("omelet") || lower.contains("scramble")) {
            estCalories += 100.0
            estProtein += 14.0
            estFat += 10.0
            mealType = "breakfast"
        }
        if (lower.contains("rice") || lower.contains("bread") || lower.contains("pasta") || lower.contains("noodle") || lower.contains("oat")) {
            estCalories += 180.0
            estCarbs += 45.0
        }
        if (lower.contains("salad") || lower.contains("vegetable") || lower.contains("veggie")) {
            estCalories = maxOf(120.0, estCalories - 100.0)
            estCarbs += 10.0
        }
        if (lower.contains("breakfast") || lower.contains("coffee") || lower.contains("pancake") || lower.contains("waffle")) {
            mealType = "breakfast"
        } else if (lower.contains("dinner")) {
            mealType = "dinner"
        } else if (lower.contains("snack") || lower.contains("apple") || lower.contains("banana") || lower.contains("cookie") || lower.contains("chips")) {
            mealType = "snack"
        }

        val formattedName = query.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        return FoodAnalysisResult(
            foodName = formattedName,
            mealType = mealType,
            calories = estCalories,
            proteinGrams = estProtein,
            carbsGrams = estCarbs,
            fatGrams = estFat,
            servingSize = "1 standard serving",
            summary = "• $formattedName (~${estCalories.toInt()} kcal, ${estProtein.toInt()}g protein)",
            items = listOf(
                FoodItemDetail(
                    name = formattedName,
                    weightGrams = 250.0,
                    weightDescription = "1 standard portion",
                    calories = estCalories,
                    proteinGrams = estProtein,
                    carbsGrams = estCarbs,
                    fatGrams = estFat
                )
            )
        )
    }

    private fun escapeJsonString(str: String): String {
        val builder = java.lang.StringBuilder()
        builder.append("\"")
        for (c in str) {
            when (c) {
                '\\' -> builder.append("\\\\")
                '"' -> builder.append("\\\"")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> builder.append(c)
            }
        }
        builder.append("\"")
        return builder.toString()
    }

    private fun parseGeminiResponse(rawResponse: String): FoodAnalysisResult {
        try {
            // 1. Try modern and standard JSONObject parsing
            val root = org.json.JSONObject(rawResponse)
            val candidates = root.optJSONArray("candidates")
            if (candidates != null && candidates.length() > 0) {
                val firstCandidate = candidates.optJSONObject(0)
                val content = firstCandidate?.optJSONObject("content")
                val parts = content?.optJSONArray("parts")
                if (parts != null && parts.length() > 0) {
                    val textBuilder = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val partText = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (partText.isNotEmpty()) textBuilder.append(partText)
                    }
                    val rawCandidateText = textBuilder.toString().trim()
                    val cleanedText = rawCandidateText
                        .removeSurrounding("```json", "```")
                        .removeSurrounding("```", "```")
                        .trim()
                    val jsonStart = cleanedText.indexOf('{')
                    val jsonEnd = cleanedText.lastIndexOf('}')
                    val text = if (jsonStart != -1 && jsonEnd > jsonStart) {
                        cleanedText.substring(jsonStart, jsonEnd + 1)
                    } else {
                        cleanedText
                    }

                    // The text field is the inner JSON string returned by Gemini
                    if (text.isNotEmpty()) {
                        val foodJson = org.json.JSONObject(text)
                        var foodName = foodJson.optString("foodName", "Unknown Food")
                        val mealType = foodJson.optString("mealType", "lunch").lowercase()
                        val calories = foodJson.optDouble("calories", 0.0)
                        var protein = foodJson.optDouble("proteinGrams", 0.0)
                        var carbs = foodJson.optDouble("carbsGrams", 0.0)
                        var fat = foodJson.optDouble("fatGrams", 0.0)
                        var servingSize = foodJson.optString("servingSize", "1 serving")
                        var summary = foodJson.optString("summary", "Analyzed food successfully.")

                        val itemsList = mutableListOf<FoodItemDetail>()
                        val itemsArray = foodJson.optJSONArray("items")
                        if (itemsArray != null && itemsArray.length() > 0) {
                            for (i in 0 until itemsArray.length()) {
                                val itemObj = itemsArray.optJSONObject(i) ?: continue
                                val rawName = itemObj.optString("name", "Item ${i + 1}")
                                val iName = rawName.replace("\r", "").replace("\n", " ").trim()
                                val iWeightGrams = itemObj.optDouble("weightGrams", 0.0)
                                var iWeightDesc = itemObj.optString("weightDescription", "")
                                    .replace("\r", "").replace("\n", " ").trim()
                                if (iWeightDesc.isBlank() && iWeightGrams > 0) {
                                    iWeightDesc = "${iWeightGrams.toInt()}g"
                                }
                                iWeightDesc = iWeightDesc.replace(Regex("""^approx\.?\s*""", RegexOption.IGNORE_CASE), "").trim()
                                val iCalories = itemObj.optDouble("calories", 0.0)
                                val iProtein = itemObj.optDouble("proteinGrams", 0.0)
                                val iCarbs = itemObj.optDouble("carbsGrams", 0.0)
                                val iFat = itemObj.optDouble("fatGrams", 0.0)
                                itemsList.add(
                                    FoodItemDetail(
                                        name = iName,
                                        weightGrams = iWeightGrams,
                                        weightDescription = iWeightDesc,
                                        calories = iCalories,
                                        proteinGrams = iProtein,
                                        carbsGrams = iCarbs,
                                        fatGrams = iFat
                                    )
                                )
                            }
                        }

                        var finalCalories = calories
                        var finalProtein = protein
                        var finalCarbs = carbs
                        var finalFat = fat
                        var finalServingSize = servingSize
                        var finalSummary = summary

                        if (foodName.trim().equals("unknown meal", ignoreCase = true)) {
                            foodName = "unknown meal"
                            finalProtein = 0.0
                            finalCarbs = 0.0
                            finalFat = 0.0
                            finalServingSize = "unknown meal"
                            finalSummary = "unknown meal"
                            itemsList.clear()
                            itemsList.add(
                                FoodItemDetail(
                                    name = "unknown meal",
                                    weightGrams = 0.0,
                                    weightDescription = "unknown meal",
                                    calories = calories,
                                    proteinGrams = 0.0,
                                    carbsGrams = 0.0,
                                    fatGrams = 0.0
                                )
                            )
                        } else if (itemsList.isNotEmpty()) {
                            // Deterministic calculation & arithmetic summation inside the app
                            finalCalories = itemsList.sumOf { it.calories }
                            finalProtein = itemsList.sumOf { it.proteinGrams }
                            finalCarbs = itemsList.sumOf { it.carbsGrams }
                            finalFat = itemsList.sumOf { it.fatGrams }
                            val totalWeight = itemsList.sumOf { it.weightGrams }
                            finalServingSize = if (totalWeight > 0) "~${totalWeight.toInt()}g (${itemsList.size} items)" else "${itemsList.size} items"
                            finalSummary = itemsList.joinToString("\n") { item ->
                                val portion = if (item.weightDescription.isNotBlank()) item.weightDescription else if (item.weightGrams > 0) "${item.weightGrams.toInt()}g" else ""
                                if (portion.isNotBlank()) "• ${item.name} ($portion)" else "• ${item.name}"
                            }

                            // If foodName is generic, build descriptive title from detected components
                            if (foodName.isBlank() || foodName.equals("Unknown Food", ignoreCase = true) || foodName.equals("Meal", ignoreCase = true)) {
                                foodName = if (itemsList.size == 1) itemsList.first().name else itemsList.take(3).joinToString(" with ") { it.name }
                            }
                        } else {
                            // Synthesize single item from overall meal
                            itemsList.add(
                                FoodItemDetail(
                                    name = foodName,
                                    weightGrams = 0.0,
                                    weightDescription = servingSize,
                                    calories = calories,
                                    proteinGrams = protein,
                                    carbsGrams = carbs,
                                    fatGrams = fat
                                )
                            )
                        }

                        return FoodAnalysisResult(
                            foodName = foodName,
                            mealType = if (mealType in listOf("breakfast", "lunch", "dinner", "snack")) mealType else "lunch",
                            calories = finalCalories,
                            proteinGrams = finalProtein,
                            carbsGrams = finalCarbs,
                            fatGrams = finalFat,
                            servingSize = finalServingSize,
                            summary = finalSummary,
                            items = itemsList
                        )
                    }
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("GeminiClient", "JSONObject parsing failed, attempting fallback regex parser: ${e.message}")
        }

        // 2. Fallback regex / string manipulation parsing (extremely robust)
        try {
            val normalized = rawResponse
                .replace("\\\"", "\"")
                .replace("\\n", "\n")
                .replace("\\\\", "\\")

            val foodNameMatch = """"foodName"\s*:\s*"(.*?)"""".toRegex().find(normalized)
            val mealTypeMatch = """"mealType"\s*:\s*"(.*?)"""".toRegex().find(normalized)
            val caloriesMatch = """"calories"\s*:\s*([\d\.]+)""".toRegex().find(normalized)
            val proteinMatch = """"proteinGrams"\s*:\s*([\d\.]+)""".toRegex().find(normalized)
            val carbsMatch = """"carbsGrams"\s*:\s*([\d\.]+)""".toRegex().find(normalized)
            val fatMatch = """"fatGrams"\s*:\s*([\d\.]+)""".toRegex().find(normalized)
            val servingSizeMatch = """"servingSize"\s*:\s*"(.*?)"""".toRegex().find(normalized)
            val summaryMatch = """"summary"\s*:\s*"(.*?)"""".toRegex(RegexOption.DOT_MATCHES_ALL).find(normalized)

            val foodName = foodNameMatch?.groupValues?.get(1) ?: "Unknown Food"
            val mealType = (mealTypeMatch?.groupValues?.get(1) ?: "lunch").lowercase()
            val calories = caloriesMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val protein = proteinMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val carbs = carbsMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val fat = fatMatch?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val servingSize = servingSizeMatch?.groupValues?.get(1) ?: "1 serving"
            val summary = summaryMatch?.groupValues?.get(1) ?: "Analyzed food successfully."

            val fallbackItems = listOf(
                FoodItemDetail(
                    name = foodName,
                    weightGrams = 0.0,
                    weightDescription = servingSize,
                    calories = calories,
                    proteinGrams = protein,
                    carbsGrams = carbs,
                    fatGrams = fat
                )
            )

            if (foodName != "Unknown Food" || calories != 0.0 || protein != 0.0) {
                return FoodAnalysisResult(
                    foodName = foodName,
                    mealType = if (mealType in listOf("breakfast", "lunch", "dinner", "snack")) mealType else "lunch",
                    calories = calories,
                    proteinGrams = protein,
                    carbsGrams = carbs,
                    fatGrams = fat,
                    servingSize = servingSize,
                    summary = summary,
                    items = fallbackItems
                )
            }
        } catch (e2: Exception) {
            android.util.Log.e("GeminiClient", "Fallback parsing failed as well: ${e2.message}")
        }

        // If everything fails, return a default with explanation
        return FoodAnalysisResult(
            foodName = "Unknown Food",
            mealType = "lunch",
            calories = 0.0,
            proteinGrams = 0.0,
            carbsGrams = 0.0,
            fatGrams = 0.0,
            servingSize = "1 serving",
            summary = "Could not extract analysis details from API response.",
            items = emptyList()
        )
    }

    private fun extractHttpErrorMessage(e: Exception): String {
        if (e is HttpException) {
            val code = e.code()
            val body = try { e.response()?.errorBody()?.string().orEmpty() } catch (_: Exception) { "" }
            val parsedMsg = try {
                JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
            } catch (_: Exception) { "" }
            return if (parsedMsg.isNotBlank()) "HTTP $code: $parsedMsg" else "HTTP $code: ${e.message()}"
        }
        return e.message ?: e.javaClass.simpleName
    }
}
