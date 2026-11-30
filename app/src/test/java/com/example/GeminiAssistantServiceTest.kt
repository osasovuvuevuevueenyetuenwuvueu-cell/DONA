package com.example

import com.example.data.Expense
import com.example.data.FoodLog
import com.example.data.GeminiAssistantService
import com.example.data.LocalMetricsAggregator
import com.example.data.formatDatabaseTime
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Calendar

class GeminiAssistantServiceTest {

    private lateinit var assistantService: GeminiAssistantService

    private fun createTimestamp(year: Int, monthIndex: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthIndex)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Before
    fun setup() {
        assistantService = GeminiAssistantService()
    }

    @Test
    fun testDatabaseTimestampFormat() {
        val ts = createTimestamp(2026, 9, 6, 13, 46)
        val formatted = formatDatabaseTime(ts)
        assertEquals("1:46 pm", formatted)

        val expense = Expense(
            amount = 150.0,
            purpose = "Lunch",
            timestamp = ts
        )
        assertEquals("1:46 pm", expense.time)
        assertEquals("1:46 pm", expense.formattedTime)

        val food = FoodLog(
            name = "Chicken Rice",
            calories = 650,
            protein = 40,
            summary = "Lunch",
            timestamp = ts
        )
        assertEquals("1:46 pm", food.time)
        assertEquals("1:46 pm", food.formattedTime)
    }

    @Test
    fun testAiDatabaseDateTimeFormat() {
        val ts = createTimestamp(2026, 9, 6, 15, 45)
        val aiFormatted = assistantService.formatDatabaseDateTimeForAi(ts)
        assertEquals("October 06 at 3:45pm", aiFormatted)

        val aggregatorAiFormatted = LocalMetricsAggregator.formatDatabaseDateTimeForAi(ts)
        assertEquals("October 06 at 3:45pm", aggregatorAiFormatted)
    }

    @Test
    fun testGeminiModelPriorityOrder() {
        assertEquals("gemini-3.5-flash-lite", GeminiAssistantService.FAST_CHAT_MODEL)
        assertEquals("gemini-3-flash-preview", GeminiAssistantService.PREVIEW_CHAT_MODEL)
        assertEquals("gemini-3.6-flash", GeminiAssistantService.FALLBACK_CHAT_MODEL)

        val models = GeminiAssistantService.getModelsForQuery("how much did I spend yesterday?")
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3-flash-preview", "gemini-3.6-flash"),
            models
        )
    }

    @Test
    fun testApiKeyOrderStartsFrom3Then2Then1() {
        val ordered = GeminiAssistantService.buildOrderedKeySlots(
            apiKeySlot1 = "key-one",
            apiKeySlot2 = "key-two",
            apiKeySlot3 = "key-three"
        )
        assertEquals(
            listOf(
                "Slot 3" to "key-three",
                "Slot 2" to "key-two",
                "Slot 1" to "key-one"
            ),
            ordered
        )

        val partialOrdered = GeminiAssistantService.buildOrderedKeySlots(
            apiKeySlot1 = "key-one",
            apiKeySlot2 = "",
            apiKeySlot3 = "key-three"
        )
        assertEquals(
            listOf(
                "Slot 3" to "key-three",
                "Slot 1" to "key-one"
            ),
            partialOrdered
        )
    }
}
