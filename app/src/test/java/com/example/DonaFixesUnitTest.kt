package com.example

import com.example.data.Expense
import com.example.data.FoodLog
import com.example.data.GeminiAssistantService
import com.example.data.LocalMetricsAggregator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.Calendar

class DonaFixesUnitTest {

    private fun createCalendarForDate(year: Int, monthIndex: Int, day: Int, hour: Int = 12): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, monthIndex) // 0-based, October = 9
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /**
     * Fix #1: Tests that Date-Range Filtering parses intervals like "oct 1 to oct 14",
     * filters records accordingly, and pre-aggregates total calories and meal counts locally.
     */
    @Test
    fun testFix1_PrecalculatedSummaryFiltersOct1To14() {
        val refCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 9) // October
            set(Calendar.DAY_OF_MONTH, 15)
        }

        val meals = listOf(
            FoodLog(id = 1, name = "Oatmeal & Banana", calories = 350, protein = 12, summary = "Breakfast", imagePath = null, timestamp = createCalendarForDate(2026, 9, 3)),
            FoodLog(id = 2, name = "Grilled Chicken Rice", calories = 650, protein = 48, summary = "Lunch", imagePath = null, timestamp = createCalendarForDate(2026, 9, 8)),
            FoodLog(id = 3, name = "Salmon with Quinoa", calories = 550, protein = 42, summary = "Dinner", imagePath = null, timestamp = createCalendarForDate(2026, 9, 12)),
            // Outside Oct 1..14 range:
            FoodLog(id = 4, name = "Late Month Pizza", calories = 900, protein = 30, summary = "Dinner", imagePath = null, timestamp = createCalendarForDate(2026, 9, 18)),
            FoodLog(id = 5, name = "Late Month Burger", calories = 800, protein = 25, summary = "Lunch", imagePath = null, timestamp = createCalendarForDate(2026, 9, 25))
        )

        val expenses = listOf(
            Expense(id = 1, amount = 150.0, purpose = "Food", notes = "Breakfast", timestamp = createCalendarForDate(2026, 9, 3)),
            Expense(id = 2, amount = 300.0, purpose = "Food", notes = "Dinner", timestamp = createCalendarForDate(2026, 9, 18))
        )

        val query = "how many calories did I eat from oct 1 to oct 14?"
        val metrics = LocalMetricsAggregator.calculateMetrics(
            query = query,
            expenses = expenses,
            foodLogs = meals,
            calorieMaintenance = 2000,
            referenceCal = refCal
        )

        // Verifications
        assertNotNull("Date range should be recognized", metrics.dateRange)
        assertEquals("Should filter exactly 3 meals in Oct 1..14", 3, metrics.filteredMeals.size)
        assertEquals("Total calories must match sum of Oct 1..14 meals", 1550, metrics.totalCalories)
        assertEquals("Total protein must match sum of Oct 1..14 meals", 102, metrics.totalProtein)

        // Verify meals outside range were excluded
        assertFalse(metrics.filteredMeals.any { it.name == "Late Month Pizza" })
        assertFalse(metrics.filteredMeals.any { it.name == "Late Month Burger" })

        // Verify summary contains compressed pre-calculated figures
        val summary = LocalMetricsAggregator.buildCompressedSummary(metrics, 2000)
        assertTrue(summary.contains("1550 kcal"))
        assertTrue(summary.contains("102g"))
    }

    /**
     * Fix #1: Tests that pre-calculated spending aggregation correctly filters transactions
     * within the specified date range and groups totals by category.
     */
    @Test
    fun testFix1_PrecalculatedSpendingIncluded() {
        val refCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 9)
            set(Calendar.DAY_OF_MONTH, 15)
        }

        val expenses = listOf(
            Expense(id = 1, amount = 1200.0, purpose = "Groceries", notes = "Supermarket", timestamp = createCalendarForDate(2026, 9, 2)),
            Expense(id = 2, amount = 450.0, purpose = "Dining", notes = "Ramen dinner", timestamp = createCalendarForDate(2026, 9, 6)),
            Expense(id = 3, amount = 350.0, purpose = "Transit", notes = "Taxi", timestamp = createCalendarForDate(2026, 9, 11)),
            // Outside Oct 1..14:
            Expense(id = 4, amount = 2500.0, purpose = "Utilities", notes = "Electric bill", timestamp = createCalendarForDate(2026, 9, 20))
        )

        val query = "what did I spend between oct 1 and oct 14?"
        val metrics = LocalMetricsAggregator.calculateMetrics(
            query = query,
            expenses = expenses,
            foodLogs = emptyList(),
            calorieMaintenance = 2000,
            referenceCal = refCal
        )

        assertEquals("Should include 3 expenses within date range", 3, metrics.filteredExpenses.size)
        assertEquals("Total spending should be 2000.00", 2000.0, metrics.totalExpenseAmount, 0.01)
        assertEquals("Groceries category spending", 1200.0, metrics.expenseCategoryBreakdown["Groceries"] ?: 0.0, 0.01)
        assertEquals("Dining category spending", 450.0, metrics.expenseCategoryBreakdown["Dining"] ?: 0.0, 0.01)
        assertEquals("Transit category spending", 350.0, metrics.expenseCategoryBreakdown["Transit"] ?: 0.0, 0.01)
        assertFalse("Utilities outside date range must be excluded", metrics.expenseCategoryBreakdown.containsKey("Utilities"))
    }

    /**
     * Fix #2: Tests that when no Gemini API keys are provided (empty slots),
     * Dona immediately falls back to presenting local pre-calculated metrics directly without failing.
     */
    @Test
    fun testFix2_NoKeysFallsBackToLocalPrecalculatedMetrics() = runBlocking {
        val assistantService = GeminiAssistantService()

        val meals = listOf(
            FoodLog(id = 1, name = "Protein Shake", calories = 300, protein = 35, summary = "Post workout", imagePath = null, timestamp = createCalendarForDate(2026, 9, 5))
        )
        val expenses = listOf(
            Expense(id = 1, amount = 250.0, purpose = "Coffee", notes = "Cafe", timestamp = createCalendarForDate(2026, 9, 5))
        )

        val result = assistantService.askAssistant(
            userPrompt = "how many calories oct 1 to oct 14?",
            conversationHistory = emptyList(),
            expenses = expenses,
            foodLogs = meals,
            calorieMaintenance = 2000,
            apiKeySlot1 = "",
            apiKeySlot2 = "",
            apiKeySlot3 = ""
        )

        assertTrue("Fallback must succeed even with no Gemini API keys", result.isSuccess)
        val res = result.getOrNull()
        assertNotNull(res)
        assertTrue("Slot used should indicate offline mode", res!!.successfulSlot.contains("Offline") || res.successfulSlot.contains("Local"))
        assertEquals("Pre-calculated Engine", res.successfulModel)
        assertTrue("Reply should state precalculated calories", res.reply.contains("300"))
    }

    /**
     * Fix #2: Tests that Gemini fast conversational models and Slot 3 -> 2 -> 1 key ordering are configured.
     */
    @Test
    fun testFix2_GeminiModelAndKeyOrdering() {
        assertEquals("gemini-3.5-flash-lite", GeminiAssistantService.FAST_CHAT_MODEL)
        assertEquals("gemini-3-flash-preview", GeminiAssistantService.PREVIEW_CHAT_MODEL)

        val dateRangeModels = GeminiAssistantService.getModelsForQuery("how much did I spend from oct 1 to oct 14?")
        assertEquals("Date range query must prioritize FAST_CHAT_MODEL first", GeminiAssistantService.FAST_CHAT_MODEL, dateRangeModels.first())

        val normalModels = GeminiAssistantService.getModelsForQuery("hello how are you")
        assertEquals("Standard query prioritizes FAST_CHAT_MODEL first", GeminiAssistantService.FAST_CHAT_MODEL, normalModels.first())

        val orderedKeys = GeminiAssistantService.buildOrderedKeySlots(
            apiKeySlot1 = "k1",
            apiKeySlot2 = "k2",
            apiKeySlot3 = "k3"
        )
        assertEquals(listOf("Slot 3" to "k3", "Slot 2" to "k2", "Slot 1" to "k1"), orderedKeys)
    }

    /**
     * Additional Fix: Tests that single date queries (e.g. "what did I eat on oct 8?")
     * filter ONLY that single day rather than the entire month.
     */
    @Test
    fun testFix_SingleDateQueryRecognized() {
        val refCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 9)
            set(Calendar.DAY_OF_MONTH, 15)
        }

        val meals = listOf(
            FoodLog(id = 1, name = "Oatmeal", calories = 350, protein = 12, summary = "Breakfast", imagePath = null, timestamp = createCalendarForDate(2026, 9, 3)),
            FoodLog(id = 2, name = "Grilled Chicken", calories = 650, protein = 48, summary = "Lunch", imagePath = null, timestamp = createCalendarForDate(2026, 9, 8)),
            FoodLog(id = 3, name = "Salmon", calories = 550, protein = 42, summary = "Dinner", imagePath = null, timestamp = createCalendarForDate(2026, 9, 12))
        )

        val query = "what did I eat on oct 8?"
        val metrics = LocalMetricsAggregator.calculateMetrics(
            query = query,
            expenses = emptyList(),
            foodLogs = meals,
            calorieMaintenance = 2000,
            referenceCal = refCal
        )

        assertNotNull(metrics.dateRange)
        assertEquals("Date range should be exactly 1 day", 1, metrics.dateRange?.daysCount)
        assertEquals("Should filter ONLY the meal on Oct 8", 1, metrics.filteredMeals.size)
        assertEquals("Grilled Chicken", metrics.filteredMeals.first().name)
        assertEquals(650, metrics.totalCalories)
    }

    /**
     * Additional Fix: Tests that asking for a date with no entries produces a natural sentence
     * instead of awkward robotic "0 kcal across 0 meals".
     */
    @Test
    fun testFix_NaturalZeroCountResponse() {
        val refCal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 9)
            set(Calendar.DAY_OF_MONTH, 15)
        }

        val reply = LocalMetricsAggregator.generateOfflineResponse(
            userPrompt = "what did I eat yesterday?",
            expenses = emptyList(),
            foodLogs = emptyList(),
            calorieMaintenance = 2000
        )

        assertTrue("Reply should be natural when no meals are found", reply.contains("haven't logged any meals") || reply.contains("no meals"))
        assertFalse("Should not have robotic '0 meals' phrasing", reply.contains("across 0 meals"))
    }

    /**
     * Requirement 1 & 2:
     * 1. The local database must have a timestamp like 1:46 pm
     * 2. Fix how the AI reads the date from local database. Make it something like "October 06 at 3:45pm"
     */
    @Test
    fun testDatabaseTimestampAndAiDateTimeFormatting() {
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, 9) // October
            set(Calendar.DAY_OF_MONTH, 6)
            set(Calendar.HOUR_OF_DAY, 13)
            set(Calendar.MINUTE, 46)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val ts146pm = cal.timeInMillis

        // 1. Database timestamp like 1:46 pm
        val exp = Expense(amount = 250.0, purpose = "Dining", timestamp = ts146pm)
        assertEquals("1:46 pm", exp.time)
        assertEquals("1:46 pm", exp.formattedTime)

        val food = FoodLog(name = "Lunch Bowl", calories = 500, protein = 35, summary = "Meal", timestamp = ts146pm)
        assertEquals("1:46 pm", food.time)
        assertEquals("1:46 pm", food.formattedTime)

        // 2. AI reading format: "October 06 at 3:45pm"
        cal.set(Calendar.HOUR_OF_DAY, 15)
        cal.set(Calendar.MINUTE, 45)
        val ts345pm = cal.timeInMillis

        val assistantService = GeminiAssistantService()
        assertEquals("October 06 at 3:45pm", assistantService.formatDatabaseDateTimeForAi(ts345pm))
        assertEquals("October 06 at 3:45pm", LocalMetricsAggregator.formatDatabaseDateTimeForAi(ts345pm))
    }

    /**
     * Camera Framing Fix Test:
     * Verifies that calculateCropRectInBitmap correctly calculates the bounding box
     * to crop away outer table areas while keeping the plate & ₱5 coin safe margin.
     */
    @Test
    fun testCropBitmapToFrame() {
        val bmpW = 1000
        val bmpH = 1000
        
        // Emulate a phone screen of 1080 x 2400
        val viewW = 1080f
        val viewH = 2400f
        val boxW = viewW * 0.82f // ~885.6
        val boxH = viewW * 0.82f // ~885.6
        val boxLeft = (viewW - boxW) / 2f
        val boxTop = (viewH - boxH) / 2.35f

        val rect = com.example.ui.calculateCropRectInBitmap(
            bmpW = bmpW,
            bmpH = bmpH,
            viewW = viewW,
            viewH = viewH,
            boxLeft = boxLeft,
            boxTop = boxTop,
            boxW = boxW,
            boxH = boxH,
            coinSafeMarginPercent = 0.07f
        )

        assertNotNull("Crop rectangle should not be null", rect)
        assertTrue("Crop width (${rect.width}) should be smaller than full bitmap width ($bmpW)", rect.width < bmpW)
        assertTrue("Crop height (${rect.height}) should be smaller than full bitmap height ($bmpH)", rect.height < bmpH)
        assertTrue("Crop X (${rect.x}) should be >= 0", rect.x >= 0)
        assertTrue("Crop Y (${rect.y}) should be >= 0", rect.y >= 0)
        assertTrue("Crop right edge should stay within bitmap bounds", rect.x + rect.width <= bmpW)
        assertTrue("Crop bottom edge should stay within bitmap bounds", rect.y + rect.height <= bmpH)
    }
}
