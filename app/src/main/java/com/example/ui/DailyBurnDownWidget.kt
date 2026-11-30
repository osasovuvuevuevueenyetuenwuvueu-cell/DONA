package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AppSettings
import com.example.data.Expense
import com.example.data.FoodLog
import java.util.Calendar

/**
 * Smart Daily Budget & Calorie "Burn-Down" Dynamic Widget and In-App Dials.
 * Displays remaining daily budget and calories side-by-side with real-time midday pacing analysis.
 */
@Composable
fun DailyBurnDownWidget(
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    settings: AppSettings,
    onOpenRoiClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cal = Calendar.getInstance()
    val currentHour = cal.get(Calendar.HOUR_OF_DAY)
    val currentMinute = cal.get(Calendar.MINUTE)

    // Fraction of waking/active day elapsed (from 7:00 AM to 11:00 PM, 16 hours)
    val dayMinutes = (currentHour * 60 + currentMinute).coerceIn(0, 1440)
    val timeOfDayFraction = (dayMinutes / 1440f).coerceIn(0.05f, 1f)

    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val startOfDay = cal.timeInMillis

    val todayExpenses = remember(expenses, startOfDay) {
        expenses.filter { it.timestamp >= startOfDay }
    }
    val todayMeals = remember(foodLogs, startOfDay) {
        foodLogs.filter { it.timestamp >= startOfDay }
    }

    val spentToday = todayExpenses.sumOf { it.amount }
    val caloriesToday = todayMeals.sumOf { it.calories }
    val proteinToday = todayMeals.sumOf { it.protein }

    val dailyBudget = 1500.0
    val budgetRemaining = (dailyBudget - spentToday).coerceAtLeast(0.0)
    val budgetProgress = (spentToday / dailyBudget).toFloat().coerceIn(0f, 1f)

    val calorieTarget = if (settings.calorieMaintenance > 0) settings.calorieMaintenance else 2000
    val caloriesRemaining = (calorieTarget - caloriesToday).coerceAtLeast(0)
    val calorieProgress = (caloriesToday.toFloat() / calorieTarget).coerceIn(0f, 1f)

    val proteinTarget = if (settings.proteinTarget > 0) settings.proteinTarget else 120
    val proteinProgress = (proteinToday.toFloat() / proteinTarget).coerceIn(0f, 1f)

    // Midday Pacing Warnings: Compares consumption rate vs time of day
    val isBudgetAhead = budgetProgress > (timeOfDayFraction + 0.18f)
    val isCalorieAhead = calorieProgress > (timeOfDayFraction + 0.22f)

    val animatedBudgetProgress by animateFloatAsState(targetValue = budgetProgress, animationSpec = tween(800), label = "budget")
    val animatedCalorieProgress by animateFloatAsState(targetValue = calorieProgress, animationSpec = tween(800), label = "cals")

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header with Pacing Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Icon(
                        imageVector = Icons.Default.Speed,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Daily Burn-Down & Pacing",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Surface(
                    color = when {
                        isBudgetAhead && isCalorieAhead -> Color(0xFFFEE2E2)
                        isBudgetAhead || isCalorieAhead -> Color(0xFFFEF3C7)
                        else -> Color(0xFFDCFCE7)
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = when {
                            isBudgetAhead && isCalorieAhead -> "⚠️ Double Burn Alert"
                            isBudgetAhead -> "⚠️ Budget Ahead"
                            isCalorieAhead -> "⚠️ Calorie Ahead"
                            else -> "🟢 Pacing on Track"
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        softWrap = false,
                        color = when {
                            isBudgetAhead && isCalorieAhead -> Color(0xFFB91C1C)
                            isBudgetAhead || isCalorieAhead -> Color(0xFFB45309)
                            else -> Color(0xFF15803D)
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Dual Radial Burn-Down Dials Side-by-Side
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Budget Dial
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(105.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 10.dp.toPx()
                            val radius = (size.minDimension - strokeW) / 2
                            // Background track
                            drawCircle(
                                color = Color(0xFFE2E8F0),
                                radius = radius,
                                style = Stroke(width = strokeW)
                            )
                            // Burn arc
                            drawArc(
                                color = if (budgetProgress > 0.9f) Color(0xFFEF4444) else Color(0xFF0284C7),
                                startAngle = -90f,
                                sweepAngle = animatedBudgetProgress * 360f,
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "₱%,.0f".format(budgetRemaining),
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                color = Color(0xFF0284C7)
                            )
                            Text("left", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Daily Budget", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("Spent ₱%,.0f / ₱%,.0f".format(spentToday, dailyBudget), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                // Divider
                Box(
                    modifier = Modifier
                        .height(80.dp)
                        .width(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )

                // Calorie Dial
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(105.dp), contentAlignment = Alignment.Center) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeW = 10.dp.toPx()
                            val radius = (size.minDimension - strokeW) / 2
                            // Background track
                            drawCircle(
                                color = Color(0xFFE2E8F0),
                                radius = radius,
                                style = Stroke(width = strokeW)
                            )
                            // Burn arc
                            drawArc(
                                color = if (calorieProgress > 1f) Color(0xFFEF4444) else Color(0xFFF97316),
                                startAngle = -90f,
                                sweepAngle = animatedCalorieProgress * 360f,
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "$caloriesRemaining",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 14.sp,
                                color = Color(0xFFF97316)
                            )
                            Text("kcal left", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("Daily Calories", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text("$caloriesToday / $calorieTarget kcal", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            // Protein Progress Bar
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Daily Protein Target", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Text("$proteinToday / $proteinTarget g", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3B82F6))
                }
                LinearProgressIndicator(
                    progress = { proteinProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = Color(0xFF3B82F6),
                    trackColor = Color(0xFFE2E8F0)
                )
            }

            // Smart Pacing Narrative Warning/Encouragement
            Surface(
                color = when {
                    isBudgetAhead && isCalorieAhead -> Color(0xFFFEF2F2)
                    isBudgetAhead || isCalorieAhead -> Color(0xFFFFFBEB)
                    else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = when {
                            isBudgetAhead || isCalorieAhead -> Icons.Default.WarningAmber
                            else -> Icons.Default.CheckCircleOutline
                        },
                        contentDescription = null,
                        tint = when {
                            isBudgetAhead && isCalorieAhead -> Color(0xFFEF4444)
                            isBudgetAhead || isCalorieAhead -> Color(0xFFF59E0B)
                            else -> Color(0xFF22C55E)
                        },
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = when {
                            isBudgetAhead && isCalorieAhead -> "Spending & calories are both running ahead of schedule for midday! Consider lower-cost, high-protein whole foods for dinner."
                            isBudgetAhead -> "You've utilized ${(budgetProgress * 100).toInt()}% of your daily budget with ${(100 - (timeOfDayFraction * 100)).toInt()}% of the day remaining."
                            isCalorieAhead -> "Calorie burn rate is accelerated. Prioritize lean protein and fiber to stay satiated without exceeding targets."
                            else -> "Balanced pacing! Spending and nutrition are well-synchronized with the hour of the day."
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 16.sp
                    )
                }
            }

            if (onOpenRoiClick != null) {
                OutlinedButton(
                    onClick = onOpenRoiClick,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.TrendingUp, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Food Cost vs. Calorie ROI Analytics", fontSize = 12.sp)
                }
            }
        }
    }
}
