package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.data.AccountDatabase
import com.example.data.AppDatabase
import com.example.data.Expense
import com.example.data.FoodLog
import com.example.widget.BurnDownAppWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * BroadcastReceiver triggered by AlarmManager and system BOOT_COMPLETED
 * to process recurring expense/meal logs and refresh home screen widgets in the background.
 */
class BackgroundRecurringReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        Log.d(TAG, "BackgroundRecurringReceiver triggered with action: $action")

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                // If rebooted, ensure periodic alarm is rescheduled
                if (Intent.ACTION_BOOT_COMPLETED == action || Intent.ACTION_MY_PACKAGE_REPLACED == action) {
                    BackgroundScheduler.scheduleRecurringChecks(context)
                }

                // Process recurring items for all databases (default and user accounts)
                processRecurringForDatabase(AppDatabase.getDatabase(context))

                try {
                    val accountDb = AccountDatabase.getDatabase(context)
                    val accounts = accountDb.userAccountDao().getAllAccountsList()
                    for (account in accounts) {
                        if (account.dbFileName.isNotBlank()) {
                            val userDb = AppDatabase.getDatabaseForName(context, account.dbFileName)
                            processRecurringForDatabase(userDb)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error checking account databases in background: ${e.message}")
                }

                // Update burn down widget with new data
                try {
                    BurnDownAppWidget.updateAllWidgets(context)
                } catch (e: Exception) {
                    Log.e(TAG, "Error updating widgets in background: ${e.message}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error executing background receiver: ${e.message}", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun processRecurringForDatabase(db: AppDatabase) {
        val templates = try {
            db.recurringTemplateDao().getActiveRecurringTemplatesList()
        } catch (_: Exception) {
            emptyList()
        }

        if (templates.isEmpty()) return

        val now = System.currentTimeMillis()
        val cal = Calendar.getInstance()

        for (template in templates) {
            if (template.nextDueTimestamp in 1..now) {
                var dueTime = template.nextDueTimestamp
                var updatedNextDue = dueTime
                var iterations = 0

                while (dueTime in 1..now && iterations < MAX_CATCHUP_ITERATIONS) {
                    iterations++
                    if (template.type == "EXPENSE") {
                        db.expenseDao().insert(
                            Expense(
                                amount = template.amount,
                                purpose = template.purposeOrCategory,
                                notes = if (template.note.isNotBlank()) {
                                    "${template.note} (Auto-logged ${template.frequency.lowercase(Locale.getDefault())})"
                                } else {
                                    "(Auto-logged ${template.frequency.lowercase(Locale.getDefault())})"
                                },
                                timestamp = dueTime
                            )
                        )
                    } else if (template.type == "FOOD") {
                        db.foodLogDao().insert(
                            FoodLog(
                                name = template.foodName,
                                calories = template.calories,
                                protein = template.protein,
                                summary = if (template.summary.isNotBlank()) {
                                    "${template.summary} (Auto-logged ${template.frequency.lowercase(Locale.getDefault())})"
                                } else {
                                    "(Auto-logged ${template.frequency.lowercase(Locale.getDefault())})"
                                },
                                timestamp = dueTime
                            )
                        )
                    }

                    // Advance interval
                    cal.timeInMillis = dueTime
                    when (template.frequency.uppercase(Locale.getDefault())) {
                        "DAILY" -> cal.add(Calendar.DAY_OF_YEAR, 1)
                        "WEEKLY" -> cal.add(Calendar.WEEK_OF_YEAR, 1)
                        "MONTHLY" -> cal.add(Calendar.MONTH, 1)
                        else -> cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    dueTime = cal.timeInMillis
                    updatedNextDue = dueTime
                }

                // If cap was hit with ancient timestamp, advance past now to prevent runaway catch-up
                while (updatedNextDue in 1..now) {
                    cal.timeInMillis = updatedNextDue
                    when (template.frequency.uppercase(Locale.getDefault())) {
                        "DAILY" -> cal.add(Calendar.DAY_OF_YEAR, 1)
                        "WEEKLY" -> cal.add(Calendar.WEEK_OF_YEAR, 1)
                        "MONTHLY" -> cal.add(Calendar.MONTH, 1)
                        else -> cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    updatedNextDue = cal.timeInMillis
                }

                db.recurringTemplateDao().update(
                    template.copy(
                        lastLoggedTimestamp = now,
                        nextDueTimestamp = updatedNextDue
                    )
                )
            }
        }
    }

    companion object {
        private const val TAG = "BackgroundReceiver"
        private const val MAX_CATCHUP_ITERATIONS = 60
    }
}
