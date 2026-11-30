package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.AccountDatabase
import com.example.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

class BurnDownAppWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context)
    }

    companion object {
        fun updateAllWidgets(context: Context) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, BurnDownAppWidget::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
            if (appWidgetIds.isEmpty()) return

            CoroutineScope(Dispatchers.IO).launch {
                val db = resolveActiveDatabase(context)
                val expenses = try { db.expenseDao().getAllExpensesList() } catch (_: Exception) { emptyList() }
                val meals = try { db.foodLogDao().getAllFoodLogsList() } catch (_: Exception) { emptyList() }
                val settings = try { db.settingsDao().getSettingsOnce() } catch (_: Exception) { null }

                val startOfDay = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis

                val todayExpenses = expenses.filter { it.timestamp >= startOfDay }
                val todayMeals = meals.filter { it.timestamp >= startOfDay }

                val spentToday = todayExpenses.sumOf { it.amount }
                val caloriesToday = todayMeals.sumOf { it.calories }

                // Standard daily budget benchmark ₱1,500/day
                val dailyBudget = 1500.0
                val budgetRemaining = (dailyBudget - spentToday).coerceAtLeast(0.0)

                val calorieTarget = settings?.calorieMaintenance?.takeIf { it > 0 } ?: 2000
                val caloriesRemaining = (calorieTarget - caloriesToday).coerceAtLeast(0)

                // Current time fraction
                val cal = Calendar.getInstance()
                val currentHour = cal.get(Calendar.HOUR_OF_DAY)
                val dayFraction = (currentHour / 24f).coerceIn(0.1f, 1f)

                val budgetBurnPercent = (spentToday / dailyBudget).toFloat()
                val calorieBurnPercent = (caloriesToday.toFloat() / calorieTarget)

                val isBudgetAhead = budgetBurnPercent > (dayFraction + 0.2f)
                val isCalorieAhead = calorieBurnPercent > (dayFraction + 0.25f)

                val badgeText: String
                val pacingNote: String
                if (isBudgetAhead && isCalorieAhead) {
                    badgeText = "⚠️ High Burn"
                    pacingNote = "Spending & Calories running fast!"
                } else if (isBudgetAhead) {
                    badgeText = "⚠️ Budget Ahead"
                    pacingNote = "Midday spend pace is elevated"
                } else if (isCalorieAhead) {
                    badgeText = "⚠️ Calorie Ahead"
                    pacingNote = "Calories running high for midday"
                } else {
                    badgeText = "🟢 On Track"
                    pacingNote = "Balanced budget & calorie burn"
                }

                for (appWidgetId in appWidgetIds) {
                    val views = RemoteViews(context.packageName, R.layout.widget_burn_down)
                    views.setTextViewText(R.id.widget_budget_remaining, "₱%,.0f".format(Locale.US, budgetRemaining))
                    views.setTextViewText(R.id.widget_calories_remaining, "$caloriesRemaining kcal")
                    views.setTextViewText(R.id.widget_pacing_badge, badgeText)
                    views.setTextViewText(R.id.widget_pacing_note, pacingNote)

                    // Click opens MainActivity
                    val intent = Intent(context, MainActivity::class.java)
                    val pendingIntent = PendingIntent.getActivity(
                        context, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)

                    appWidgetManager.updateAppWidget(appWidgetId, views)
                }
            }
        }

        private suspend fun resolveActiveDatabase(context: Context): AppDatabase {
            return try {
                val authPrefs = context.getSharedPreferences("auth_prefs", Context.MODE_PRIVATE)
                val savedUserId = authPrefs.getLong("logged_in_user_id", -1L)
                if (savedUserId != -1L) {
                    val account = AccountDatabase.getDatabase(context).userAccountDao().getAccountById(savedUserId)
                    if (account != null && account.dbFileName.isNotBlank()) {
                        return AppDatabase.getDatabaseForName(context, account.dbFileName)
                    }
                }
                AppDatabase.getDatabase(context)
            } catch (_: Exception) {
                AppDatabase.getDatabase(context)
            }
        }
    }
}
