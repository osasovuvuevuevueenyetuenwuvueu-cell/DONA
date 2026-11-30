package com.example.ui

import androidx.compose.ui.graphics.Color
import java.util.Locale
import kotlin.math.abs

/**
 * Utility for assigning unique, vibrant, and easily distinguishable colors
 * to each expense category.
 */
object CategoryColorHelper {

    // Curated high-contrast palette of 25 easily distinguishable colors
    val DISTINCT_PALETTE = listOf(
        "#FF5722", // 0: Deep Coral Orange
        "#10B981", // 1: Emerald Green
        "#3B82F6", // 2: Royal Blue
        "#F59E0B", // 3: Amber Gold
        "#EC4899", // 4: Hot Pink
        "#8B5CF6", // 5: Bright Purple
        "#06B6D4", // 6: Electric Cyan
        "#EF4444", // 7: Crimson Red
        "#84CC16", // 8: Lime Green
        "#6366F1", // 9: Indigo
        "#14B8A6", // 10: Teal
        "#F97316", // 11: Vibrant Orange
        "#D946EF", // 12: Fuchsia / Magenta
        "#EAB308", // 13: Sunflower Yellow
        "#0EA5E9", // 14: Sky Blue
        "#A855F7", // 15: Violet
        "#4ADE80", // 16: Mint Green
        "#FB7185", // 17: Rose Pink
        "#38BDF8", // 18: Light Blue
        "#A3E635", // 19: Bright Lime
        "#F43F5E", // 20: Ruby
        "#C084FC", // 21: Lavender
        "#2DD4BF", // 22: Turquoise
        "#FBBF24", // 23: Marigold
        "#818CF8"  // 24: Periwinkle
    )

    // Preset mappings for common categories to ensure intuitive semantic colors
    private val PRESET_CATEGORY_COLORS = mapOf(
        "food & dining" to "#FF5722",      // Deep Coral Orange
        "food" to "#FF5722",
        "dining" to "#FF5722",
        "groceries" to "#10B981",          // Emerald Green
        "grocery" to "#10B981",
        "transportation" to "#3B82F6",     // Royal Blue
        "transport" to "#3B82F6",
        "commute" to "#3B82F6",
        "bills & utilities" to "#F59E0B",  // Amber Gold
        "bills" to "#F59E0B",
        "utilities" to "#F59E0B",
        "shopping" to "#EC4899",           // Hot Pink
        "personal" to "#EC4899",
        "entertainment" to "#8B5CF6",      // Bright Purple
        "health & fitness" to "#06B6D4",   // Electric Cyan
        "health" to "#06B6D4",
        "fitness" to "#06B6D4",
        "personal care" to "#FB7185",      // Rose Pink
        "education" to "#6366F1",          // Indigo
        "travel" to "#84CC16",             // Lime Green
        "housing & rent" to "#F97316",     // Vibrant Orange
        "rent" to "#F97316",
        "housing" to "#F97316",
        "subscriptions" to "#0EA5E9",      // Sky Blue
        "other" to "#64748B"               // Slate Gray
    )

    /**
     * Resolves the hex color string for a category name.
     * Ensures distinct categories receive different colors from the palette.
     */
    fun getColorHex(category: String, allCategories: List<String> = emptyList()): String {
        val trimmed = category.trim()
        val key = trimmed.lowercase(Locale.getDefault())
        if (PRESET_CATEGORY_COLORS.containsKey(key)) {
            return PRESET_CATEGORY_COLORS[key]!!
        }

        if (allCategories.isNotEmpty()) {
            val idx = allCategories.indexOfFirst { it.equals(trimmed, ignoreCase = true) }
            if (idx >= 0) {
                return DISTINCT_PALETTE[idx % DISTINCT_PALETTE.size]
            }
        }

        // Deterministic positive hash index
        val hash = abs(trimmed.hashCode())
        return DISTINCT_PALETTE[hash % DISTINCT_PALETTE.size]
    }

    /**
     * Resolves Compose Color for a category name.
     */
    fun getColor(category: String, allCategories: List<String> = emptyList()): Color {
        val hex = getColorHex(category, allCategories)
        return try {
            Color(android.graphics.Color.parseColor(hex))
        } catch (e: Exception) {
            Color(0xFF64748B)
        }
    }
}
