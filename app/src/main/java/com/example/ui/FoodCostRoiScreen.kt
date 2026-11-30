package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.Expense
import com.example.data.FoodLog
import java.text.SimpleDateFormat
import java.util.*

enum class RoiFilterPeriod {
    Today, ThisWeek, ThisMonth, AllTime
}

data class MealRoiItem(
    val mealName: String,
    val dateStr: String,
    val calories: Int,
    val protein: Int,
    val estimatedCost: Double,
    val costPerGramProtein: Double,
    val costPer1000Calories: Double,
    val tier: RoiTier
)

enum class RoiTier {
    HighEfficiency, // 🟢 < ₱2.50 / g protein
    Balanced,       // 🟡 ₱2.50 - ₱5.00 / g protein
    Indulgence      // 🔴 > ₱5.00 / g protein
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodCostRoiScreen(
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    onBack: () -> Unit
) {
    var selectedPeriod by remember { mutableStateOf(RoiFilterPeriod.ThisWeek) }
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()) }

    // Filter by period
    val now = System.currentTimeMillis()
    val cal = Calendar.getInstance()

    val filteredExpenses = remember(expenses, selectedPeriod) {
        expenses.filter { exp ->
            val isFoodCategory = exp.purpose.contains("Food", ignoreCase = true) ||
                    exp.purpose.contains("Groceries", ignoreCase = true) ||
                    exp.purpose.contains("Dining", ignoreCase = true) ||
                    exp.purpose.contains("Meal", ignoreCase = true)

            if (!isFoodCategory) return@filter false

            when (selectedPeriod) {
                RoiFilterPeriod.Today -> {
                    cal.timeInMillis = now
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    exp.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.ThisWeek -> {
                    cal.timeInMillis = now
                    cal.add(Calendar.DAY_OF_YEAR, -7)
                    exp.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.ThisMonth -> {
                    cal.timeInMillis = now
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    exp.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.AllTime -> true
            }
        }
    }

    val filteredMeals = remember(foodLogs, selectedPeriod) {
        foodLogs.filter { meal ->
            when (selectedPeriod) {
                RoiFilterPeriod.Today -> {
                    cal.timeInMillis = now
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    meal.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.ThisWeek -> {
                    cal.timeInMillis = now
                    cal.add(Calendar.DAY_OF_YEAR, -7)
                    meal.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.ThisMonth -> {
                    cal.timeInMillis = now
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    meal.timestamp >= cal.timeInMillis
                }
                RoiFilterPeriod.AllTime -> true
            }
        }
    }

    val totalFoodSpend = filteredExpenses.sumOf { it.amount }
    val totalCalories = filteredMeals.sumOf { it.calories }
    val totalProtein = filteredMeals.sumOf { it.protein }

    val costPerGramProtein = if (totalProtein > 0) totalFoodSpend / totalProtein else 0.0
    val costPer1000Calories = if (totalCalories > 0) (totalFoodSpend / totalCalories) * 1000.0 else 0.0

    // Compute item-level ROI records
    val roiItems = remember(filteredMeals, filteredExpenses) {
        filteredMeals.map { meal ->
            // Check if there is an expense logged within 1 hour of the meal or matching note
            val matchingExpense = filteredExpenses.find { exp ->
                kotlin.math.abs(exp.timestamp - meal.timestamp) <= 3600_000 ||
                        exp.notes.contains(meal.name, ignoreCase = true)
            }
            val cost = matchingExpense?.amount ?: (
                if (totalFoodSpend > 0 && totalCalories > 0) {
                    totalFoodSpend * (meal.calories.toDouble() / totalCalories)
                } else 0.0
            )

            val perGram = if (meal.protein > 0 && cost > 0) cost / meal.protein else 0.0
            val per1000 = if (meal.calories > 0 && cost > 0) (cost / meal.calories) * 1000.0 else 0.0

            val tier = when {
                cost == 0.0 -> RoiTier.Balanced
                perGram < 2.5 -> RoiTier.HighEfficiency
                perGram <= 5.0 -> RoiTier.Balanced
                else -> RoiTier.Indulgence
            }

            MealRoiItem(
                mealName = meal.name,
                dateStr = dateFormat.format(Date(meal.timestamp)),
                calories = meal.calories,
                protein = meal.protein,
                estimatedCost = cost,
                costPerGramProtein = perGram,
                costPer1000Calories = per1000,
                tier = tier
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Food Cost vs. Calorie ROI", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Health & Wealth Cross-Analytics", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(vertical = 14.dp)
        ) {
            // Period Filter Selector
            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    RoiFilterPeriod.values().forEachIndexed { index, period ->
                        SegmentedButton(
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = RoiFilterPeriod.values().size),
                            onClick = { selectedPeriod = period },
                            selected = selectedPeriod == period
                        ) {
                            Text(
                                text = when (period) {
                                    RoiFilterPeriod.Today -> "Today"
                                    RoiFilterPeriod.ThisWeek -> "7 Days"
                                    RoiFilterPeriod.ThisMonth -> "Month"
                                    RoiFilterPeriod.AllTime -> "All"
                                },
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Dual Core Metrics Banner
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Cost per Gram of Protein
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cost / g Protein", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (totalProtein > 0) "₱%,.2f".format(costPerGramProtein) else "₱0.00",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = when {
                                    costPerGramProtein == 0.0 -> "No protein logged"
                                    costPerGramProtein < 2.5 -> "🟢 High Protein ROI"
                                    costPerGramProtein <= 5.0 -> "🟡 Balanced Ratio"
                                    else -> "🔴 Premium Cost"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    // Cost per 1,000 Calories
                    Card(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.LocalFireDepartment, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cost / 1,000 kcal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = if (totalCalories > 0) "₱%,.1f".format(costPer1000Calories) else "₱0.0",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "₱%,.0f food spent".format(totalFoodSpend),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Nutrition Value Spectrum Legend & Guidelines
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Insights, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Nutritional ROI Thresholds", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(10.dp).background(Color(0xFF22C55E), CircleShape))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("< ₱2.50 / g", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            Text("High ROI (Eggs, Chicken, Fish)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(10.dp).background(Color(0xFFEAB308), CircleShape))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("₱2.50 - ₱5.00 / g", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            Text("Balanced (Lean Beef, Dairy)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(10.dp).background(Color(0xFFEF4444), CircleShape))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("> ₱5.00 / g", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                            Text("Indulgence (Milk Tea, Fast Food)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Summary Totals Card
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Total Spent", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                            Text("₱%,.0f".format(totalFoodSpend), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, softWrap = false)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Total Calories", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                            Text("%,d kcal".format(totalCalories), fontWeight = FontWeight.Bold, color = Color(0xFFF97316), softWrap = false)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Total Protein", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                            Text("%,d g".format(totalProtein), fontWeight = FontWeight.Bold, color = Color(0xFF3B82F6), softWrap = false)
                        }
                    }
                }
            }

            // Header for Meal Breakdown
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Meal Cost vs. Protein Efficiency",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${roiItems.size} Meals",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (roiItems.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(44.dp))
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("No food logs or food expenses found for this period.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            } else {
                items(roiItems) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.mealName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.dateStr,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                Surface(
                                    color = when {
                                        item.estimatedCost == 0.0 -> MaterialTheme.colorScheme.surfaceVariant
                                        item.tier == RoiTier.HighEfficiency -> Color(0xFFDCFCE7)
                                        item.tier == RoiTier.Balanced -> Color(0xFFFEF9C3)
                                        else -> Color(0xFFFEE2E2)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = when {
                                            item.estimatedCost == 0.0 -> "⚪ Unlinked"
                                            item.tier == RoiTier.HighEfficiency -> "🟢 High ROI"
                                            item.tier == RoiTier.Balanced -> "🟡 Balanced"
                                            else -> "🔴 Indulgence"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when {
                                            item.estimatedCost == 0.0 -> MaterialTheme.colorScheme.onSurfaceVariant
                                            item.tier == RoiTier.HighEfficiency -> Color(0xFF15803D)
                                            item.tier == RoiTier.Balanced -> Color(0xFFA16207)
                                            else -> Color(0xFFB91C1C)
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            Spacer(modifier = Modifier.height(10.dp))

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("Cost / g Protein", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                                    Text(
                                        text = if (item.costPerGramProtein > 0) "₱%,.2f".format(item.costPerGramProtein) else "—",
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        softWrap = false
                                    )
                                }
                                Column {
                                    Text("Cost / 1k kcal", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                                    Text(
                                        text = if (item.costPer1000Calories > 0) "₱%,.1f".format(item.costPer1000Calories) else "—",
                                        fontWeight = FontWeight.Bold,
                                        softWrap = false
                                    )
                                }
                                Column {
                                    Text("Nutrition", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = false)
                                    Text("${item.calories} kcal • ${item.protein}g P", fontWeight = FontWeight.SemiBold, softWrap = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
