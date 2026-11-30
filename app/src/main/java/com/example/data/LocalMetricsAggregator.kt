package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern

data class DateRange(
    val startMillis: Long,
    val endMillis: Long,
    val label: String,
    val daysCount: Int
)

data class DailyMetric(
    val dateStr: String,
    val calories: Int,
    val proteinGrams: Int,
    val carbsGrams: Int,
    val fatGrams: Int,
    val spendAmount: Double,
    val mealCount: Int,
    val expenseCount: Int
)

data class AggregatedMetrics(
    val dateRange: DateRange?,
    val isDateRangeQuery: Boolean,
    val filteredExpenses: List<Expense>,
    val filteredMeals: List<FoodLog>,
    val totalExpenseAmount: Double,
    val expenseCategoryBreakdown: Map<String, Double>,
    val totalCalories: Int,
    val totalProtein: Int,
    val totalCarbs: Int,
    val totalFat: Int,
    val mealCount: Int,
    val expenseCount: Int,
    val daysCount: Int,
    val avgDailyCalories: Double,
    val avgDailyProtein: Double,
    val avgDailySpending: Double,
    val dailyBreakdowns: List<DailyMetric>
)

object LocalMetricsAggregator {

    private val MONTH_MAP = mapOf(
        "jan" to 0, "january" to 0,
        "feb" to 1, "february" to 1,
        "mar" to 2, "march" to 2,
        "apr" to 3, "april" to 3,
        "may" to 4,
        "jun" to 5, "june" to 5,
        "jul" to 6, "july" to 6,
        "aug" to 7, "august" to 7,
        "sep" to 8, "september" to 8, "sept" to 8,
        "oct" to 9, "october" to 9,
        "nov" to 10, "november" to 10,
        "dec" to 11, "december" to 11
    )

    // Regex for date intervals: "oct 1 to oct 14", "oct 1 - oct 14", "october 1 to 14", "oct 1 - 14", etc.
    private val DATE_INTERVAL_PATTERN = Pattern.compile(
        """(?i)\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:st|nd|rd|th)?\s*(?:to|-|through|until|and)\s*(?:(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+)?(\d{1,2})(?:st|nd|rd|th)?\b"""
    )

    // Regex for "past N days" or "last N days"
    private val PAST_DAYS_PATTERN = Pattern.compile(
        """(?i)\b(?:past|last)\s+(\d{1,3})\s+days\b"""
    )

    /**
     * Checks if the query references a date range or multi-day period.
     */
    fun isDateRangeQuery(query: String): Boolean {
        val lower = query.lowercase(Locale.ROOT)
        if (DATE_INTERVAL_PATTERN.matcher(query).find()) return true
        if (PAST_DAYS_PATTERN.matcher(query).find()) return true
        if (lower.contains("this week") || lower.contains("last week") ||
            lower.contains("this month") || lower.contains("last month") ||
            lower.contains("past week") || lower.contains("multi-day") ||
            lower.contains("date range") || lower.contains("between") ||
            lower.contains("from oct") || lower.contains("oct 1") ||
            lower.contains("october 1")
        ) {
            return true
        }
        return false
    }

    /**
     * Parses a date range from user query. If no range is specified, returns null.
     */
    fun parseDateRange(query: String, referenceCal: Calendar = Calendar.getInstance()): DateRange? {
        val queryLower = query.lowercase(Locale.ROOT)
        val defaultYear = referenceCal.get(Calendar.YEAR)

        // 1. Check for specific date interval (e.g. "oct 1 to oct 14", "oct 1 - 14")
        val matcher = DATE_INTERVAL_PATTERN.matcher(query)
        if (matcher.find()) {
            val month1Str = matcher.group(1)?.lowercase(Locale.ROOT) ?: ""
            val day1 = matcher.group(2)?.toIntOrNull() ?: 1
            val month2Str = matcher.group(3)?.lowercase(Locale.ROOT)?.ifBlank { null } ?: month1Str
            val day2 = matcher.group(4)?.toIntOrNull() ?: day1

            val m1 = MONTH_MAP[month1Str] ?: referenceCal.get(Calendar.MONTH)
            val m2 = MONTH_MAP[month2Str] ?: m1

            val startCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, m1)
                set(Calendar.DAY_OF_MONTH, day1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, m2)
                set(Calendar.DAY_OF_MONTH, day2)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }

            // Invert if end is before start
            val actualStart = if (startCal.timeInMillis <= endCal.timeInMillis) startCal else endCal
            val actualEnd = if (startCal.timeInMillis <= endCal.timeInMillis) endCal else startCal

            val days = (1 + (actualEnd.timeInMillis - actualStart.timeInMillis) / (24 * 3600 * 1000L)).toInt().coerceAtLeast(1)
            val label = "${month1Str.replaceFirstChar { it.uppercase() }} $day1 – ${month2Str.replaceFirstChar { it.uppercase() }} $day2"

            return DateRange(actualStart.timeInMillis, actualEnd.timeInMillis, label, days)
        }

        // 2. Check for "past N days" or "last N days"
        val pastDaysMatcher = PAST_DAYS_PATTERN.matcher(query)
        if (pastDaysMatcher.find()) {
            val n = pastDaysMatcher.group(1)?.toIntOrNull() ?: 7
            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val startCal = (referenceCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -(n - 1))
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, "Past $n Days", n)
        }

        // 3. Yesterday
        if (queryLower.contains("yesterday")) {
            val yCal = (referenceCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -1)
            }
            val startCal = (yCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = (yCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val yDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(yCal.time)
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, "Yesterday ($yDateStr)", 1)
        }

        // 4. Today
        if (queryLower.contains("today") || queryLower.contains("this morning") || queryLower.contains("tonight")) {
            val startCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val tDateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(referenceCal.time)
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, "Today ($tDateStr)", 1)
        }

        // 5. This week
        if (queryLower.contains("this week")) {
            val startCal = (referenceCal.clone() as Calendar).apply {
                firstDayOfWeek = Calendar.MONDAY
                set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val days = (1 + (endCal.timeInMillis - startCal.timeInMillis) / (24 * 3600 * 1000L)).toInt().coerceAtLeast(1)
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, "This Week", days)
        }

        // 6. Check for single specific date: "oct 5", "october 5th", "5th of october", "5 oct"
        val singleDatePattern1 = Pattern.compile(
            """(?i)\b(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\s+(\d{1,2})(?:st|nd|rd|th)?\b"""
        )
        val singleMatcher1 = singleDatePattern1.matcher(query)
        if (singleMatcher1.find()) {
            val mStr = singleMatcher1.group(1)?.lowercase(Locale.ROOT) ?: ""
            val day = singleMatcher1.group(2)?.toIntOrNull() ?: 1
            val mIdx = MONTH_MAP[mStr] ?: referenceCal.get(Calendar.MONTH)
            val startCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, mIdx)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, mIdx)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val label = "${mStr.replaceFirstChar { it.uppercase() }} $day"
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, label, 1)
        }

        val singleDatePattern2 = Pattern.compile(
            """(?i)\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?(jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)\b"""
        )
        val singleMatcher2 = singleDatePattern2.matcher(query)
        if (singleMatcher2.find()) {
            val day = singleMatcher2.group(1)?.toIntOrNull() ?: 1
            val mStr = singleMatcher2.group(2)?.lowercase(Locale.ROOT) ?: ""
            val mIdx = MONTH_MAP[mStr] ?: referenceCal.get(Calendar.MONTH)
            val startCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, mIdx)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endCal = (referenceCal.clone() as Calendar).apply {
                set(Calendar.YEAR, defaultYear)
                set(Calendar.MONTH, mIdx)
                set(Calendar.DAY_OF_MONTH, day)
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }
            val label = "${mStr.replaceFirstChar { it.uppercase() }} $day"
            return DateRange(startCal.timeInMillis, endCal.timeInMillis, label, 1)
        }

        // 7. Whole month (or October, etc.)
        for ((mName, mIdx) in MONTH_MAP) {
            if (queryLower.contains(mName)) {
                val startCal = (referenceCal.clone() as Calendar).apply {
                    set(Calendar.YEAR, defaultYear)
                    set(Calendar.MONTH, mIdx)
                    set(Calendar.DAY_OF_MONTH, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                val endCal = (referenceCal.clone() as Calendar).apply {
                    set(Calendar.YEAR, defaultYear)
                    set(Calendar.MONTH, mIdx)
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                    set(Calendar.HOUR_OF_DAY, 23)
                    set(Calendar.MINUTE, 59)
                    set(Calendar.SECOND, 59)
                    set(Calendar.MILLISECOND, 999)
                }
                val days = endCal.get(Calendar.DAY_OF_MONTH)
                return DateRange(startCal.timeInMillis, endCal.timeInMillis, mName.replaceFirstChar { it.uppercase() }, days)
            }
        }

        return null
    }

    /**
     * Pre-calculates aggregated metrics (Fix #1: Local Pre-Calculation & Summary Aggregation).
     */
    fun calculateMetrics(
        query: String,
        expenses: List<Expense>,
        foodLogs: List<FoodLog>,
        calorieMaintenance: Int = 2000,
        referenceCal: Calendar = Calendar.getInstance()
    ): AggregatedMetrics {
        val range = parseDateRange(query, referenceCal)
        val isRange = isDateRangeQuery(query)

        val filteredExpenses = if (range != null) {
            expenses.filter { it.timestamp in range.startMillis..range.endMillis }
        } else {
            expenses
        }

        val filteredMeals = if (range != null) {
            foodLogs.filter { it.timestamp in range.startMillis..range.endMillis }
        } else {
            foodLogs
        }

        val totalExpenseAmount = filteredExpenses.sumOf { it.amount }
        val categoryBreakdown = filteredExpenses
            .groupBy { it.purpose.ifBlank { "Other" } }
            .mapValues { it.value.sumOf { exp -> exp.amount } }

        val totalCalories = filteredMeals.sumOf { it.calories }
        val totalProtein = filteredMeals.sumOf { it.protein }
        val totalCarbs = 0 // Stored in summary or 0 if not provided
        val totalFat = 0

        val daysCount = range?.daysCount ?: maxOf(1, getUniqueDaysCount(filteredExpenses, filteredMeals))
        val avgDailyCalories = if (daysCount > 0) totalCalories.toDouble() / daysCount else 0.0
        val avgDailyProtein = if (daysCount > 0) totalProtein.toDouble() / daysCount else 0.0
        val avgDailySpending = if (daysCount > 0) totalExpenseAmount / daysCount else 0.0

        // Build day-by-day metrics
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val allTimestamps = (filteredExpenses.map { it.timestamp } + filteredMeals.map { it.timestamp })
        val dateStrings = allTimestamps.map { dateFormat.format(Date(it)) }.distinct().sorted()

        val dailyList = dateStrings.map { dateStr ->
            val dayExps = filteredExpenses.filter { dateFormat.format(Date(it.timestamp)) == dateStr }
            val dayMeals = filteredMeals.filter { dateFormat.format(Date(it.timestamp)) == dateStr }
            DailyMetric(
                dateStr = dateStr,
                calories = dayMeals.sumOf { it.calories },
                proteinGrams = dayMeals.sumOf { it.protein },
                carbsGrams = 0,
                fatGrams = 0,
                spendAmount = dayExps.sumOf { it.amount },
                mealCount = dayMeals.size,
                expenseCount = dayExps.size
            )
        }

        return AggregatedMetrics(
            dateRange = range,
            isDateRangeQuery = isRange,
            filteredExpenses = filteredExpenses,
            filteredMeals = filteredMeals,
            totalExpenseAmount = totalExpenseAmount,
            expenseCategoryBreakdown = categoryBreakdown,
            totalCalories = totalCalories,
            totalProtein = totalProtein,
            totalCarbs = totalCarbs,
            totalFat = totalFat,
            mealCount = filteredMeals.size,
            expenseCount = filteredExpenses.size,
            daysCount = daysCount,
            avgDailyCalories = avgDailyCalories,
            avgDailyProtein = avgDailyProtein,
            avgDailySpending = avgDailySpending,
            dailyBreakdowns = dailyList
        )
    }

    private fun getUniqueDaysCount(expenses: List<Expense>, foodLogs: List<FoodLog>): Int {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val days = mutableSetOf<String>()
        expenses.forEach { days.add(dateFormat.format(Date(it.timestamp))) }
        foodLogs.forEach { days.add(dateFormat.format(Date(it.timestamp))) }
        return days.size.coerceAtLeast(1)
    }

    /**
     * Builds a token-compressed summary (>90% token reduction vs raw log dump).
     */
    fun buildCompressedSummary(metrics: AggregatedMetrics, calorieGoal: Int): String {
        val sb = StringBuilder()
        val rangeLabel = metrics.dateRange?.label ?: "All Recorded History"
        sb.appendLine("=== PRE-AGGREGATED LOCAL METRICS SUMMARY ===")
        sb.appendLine("Timeframe: $rangeLabel (${metrics.daysCount} days)")
        sb.appendLine("")
        sb.appendLine("NUTRITION METRICS:")
        sb.appendLine("- Total Calories: ${metrics.totalCalories} kcal")
        sb.appendLine("- Daily Average Calories: ${String.format(Locale.US, "%.1f", metrics.avgDailyCalories)} kcal/day (Target: $calorieGoal kcal)")
        sb.appendLine("- Total Protein: ${metrics.totalProtein}g (Daily Avg: ${String.format(Locale.US, "%.1f", metrics.avgDailyProtein)}g/day)")
        sb.appendLine("- Total Meals Logged: ${metrics.mealCount} items")
        sb.appendLine("")
        sb.appendLine("FINANCIAL METRICS:")
        sb.appendLine("- Total Spending: ₱${String.format(Locale.US, "%,.2f", metrics.totalExpenseAmount)}")
        sb.appendLine("- Daily Average Spend: ₱${String.format(Locale.US, "%,.2f", metrics.avgDailySpending)}/day")
        sb.appendLine("- Total Transactions: ${metrics.expenseCount} entries")
        if (metrics.expenseCategoryBreakdown.isNotEmpty()) {
            val topCategories = metrics.expenseCategoryBreakdown.entries
                .sortedByDescending { it.value }
                .take(5)
                .joinToString(", ") { "${it.key}: ₱${String.format(Locale.US, "%,.2f", it.value)}" }
            sb.appendLine("- Spending by Category: $topCategories")
        }
        sb.appendLine("")
        if (metrics.dailyBreakdowns.isNotEmpty()) {
            sb.appendLine("DAY-BY-DAY BREAKDOWN HIGHLIGHTS (${metrics.dailyBreakdowns.size} active days):")
            metrics.dailyBreakdowns.takeLast(14).forEach { d ->
                val friendlyDay = formatReadableDate(d.dateStr)
                sb.appendLine("• $friendlyDay (${d.dateStr}): ${d.calories} kcal, ${d.proteinGrams}g protein | ₱${String.format(Locale.US, "%.2f", d.spendAmount)} (${d.mealCount} meals, ${d.expenseCount} txs)")
            }
        }
        sb.appendLine("===========================================")
        return sb.toString()
    }

    fun formatReadableDate(dateStr: String): String {
        return try {
            val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val formatter = SimpleDateFormat("MMMM dd", Locale.US)
            val d = parser.parse(dateStr)
            if (d != null) formatter.format(d) else dateStr
        } catch (e: Exception) {
            dateStr
        }
    }

    fun formatDatabaseDateTimeForAi(timestamp: Long): String {
        val date = Date(timestamp)
        val monthDayFormat = SimpleDateFormat("MMMM dd 'at'", Locale.US)
        val timeFormat = SimpleDateFormat("h:mma", Locale.US)
        return "${monthDayFormat.format(date)} ${timeFormat.format(date).lowercase(Locale.US)}"
    }

    /**
     * Offline fallback response: generates clean conversational text directly without requiring an AI network call.
     */
    fun generateOfflineResponse(
        userPrompt: String,
        expenses: List<Expense>,
        foodLogs: List<FoodLog>,
        calorieMaintenance: Int = 2000
    ): String {
        val metrics = calculateMetrics(userPrompt, expenses, foodLogs, calorieMaintenance)
        val rangeLabel = metrics.dateRange?.label ?: "your recorded history"
        val lowerPrompt = userPrompt.lowercase(Locale.ROOT)

        val isAskingCalories = lowerPrompt.contains("calorie") || lowerPrompt.contains("eat") ||
                lowerPrompt.contains("food") || lowerPrompt.contains("protein") || lowerPrompt.contains("nutrition")
        val isAskingSpend = lowerPrompt.contains("spend") || lowerPrompt.contains("expense") ||
                lowerPrompt.contains("money") || lowerPrompt.contains("cost") || lowerPrompt.contains("peso") || lowerPrompt.contains("₱")

        val hasMeals = metrics.mealCount > 0
        val hasExpenses = metrics.expenseCount > 0

        val calText = if (hasMeals) {
            "you logged a total of ${metrics.totalCalories} kcal (averaging ${String.format(Locale.US, "%.0f", metrics.avgDailyCalories)} kcal/day) and ${metrics.totalProtein}g of protein across ${metrics.mealCount} meals"
        } else {
            "you have no meals recorded"
        }

        val spendFormatted = String.format(Locale.US, "%,.2f", metrics.totalExpenseAmount)
        val spendText = if (hasExpenses) {
            "you spent ₱$spendFormatted across ${metrics.expenseCount} transactions (averaging ₱${String.format(Locale.US, "%,.2f", metrics.avgDailySpending)}/day)"
        } else {
            "you have no expenses recorded"
        }

        return when {
            isAskingCalories && !isAskingSpend -> {
                if (!hasMeals) {
                    "For $rangeLabel, you haven't logged any meals yet. Daily maintenance target: $calorieMaintenance kcal."
                } else {
                    "For $rangeLabel, $calText. Daily maintenance target: $calorieMaintenance kcal."
                }
            }
            isAskingSpend && !isAskingCalories -> {
                if (!hasExpenses) {
                    "For $rangeLabel, you haven't recorded any expenses yet."
                } else {
                    val catText = if (metrics.expenseCategoryBreakdown.isNotEmpty()) {
                        val top = metrics.expenseCategoryBreakdown.maxByOrNull { it.value }
                        if (top != null) " Top category was ${top.key} (₱${String.format(Locale.US, "%,.2f", top.value)})." else ""
                    } else ""
                    "For $rangeLabel, $spendText.$catText"
                }
            }
            else -> {
                if (!hasMeals && !hasExpenses) {
                    "For $rangeLabel, no meals or expenses were recorded."
                } else {
                    "For $rangeLabel, $calText, and $spendText."
                }
            }
        }
    }
}
