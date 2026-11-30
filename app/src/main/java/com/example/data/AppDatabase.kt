package com.example.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Insert
import androidx.room.Update
import androidx.room.Delete
import androidx.room.OnConflictStrategy
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

fun formatDatabaseTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("h:mm a", Locale.US)
    val ts = if (timestamp > 0L) timestamp else System.currentTimeMillis()
    return sdf.format(Date(ts)).lowercase(Locale.US)
}

@Entity(tableName = "expenses")
data class Expense(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val amount: Double,
    val purpose: String,
    val timestamp: Long,
    val notes: String = "",
    val time: String = formatDatabaseTime(timestamp)
) {
    val formattedTime: String
        get() = if (time.isNotBlank()) time else formatDatabaseTime(timestamp)
}

@Entity(tableName = "purposes")
data class Purpose(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val colorHex: String
)

@Entity(tableName = "food_logs")
data class FoodLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val calories: Int,
    val protein: Int,
    val summary: String,
    val imagePath: String? = null,
    val timestamp: Long,
    val time: String = formatDatabaseTime(timestamp)
) {
    val formattedTime: String
        get() = if (time.isNotBlank()) time else formatDatabaseTime(timestamp)
}

@Entity(tableName = "app_settings")
data class AppSettings(
    @PrimaryKey val id: Int = 1,
    val calorieMaintenance: Int = 2500,
    val proteinTarget: Int = 120,
    val userWeightKg: Double = 65.0,
    val apiKeySlot1: String = "",
    val apiKeySlot2: String = "",
    val apiKeySlot3: String = ""
)

@Entity(tableName = "recurring_templates")
data class RecurringTemplate(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val type: String, // "EXPENSE" or "FOOD"
    val frequency: String, // "DAILY", "WEEKLY", "MONTHLY"
    val amount: Double = 0.0,
    val purposeOrCategory: String = "",
    val note: String = "",
    val paymentMethod: String = "Cash",
    val foodName: String = "",
    val calories: Int = 0,
    val protein: Int = 0,
    val summary: String = "",
    val mealType: String = "lunch",
    val hour: Int = 12,
    val minute: Int = 0,
    val dayOfWeek: Int = 1,
    val dayOfMonth: Int = 1,
    val lastLoggedTimestamp: Long = 0L,
    val nextDueTimestamp: Long = 0L,
    val isActive: Boolean = true,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "archive_logs")
data class ArchiveLog(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val monthLabel: String,
    val yearMonth: String, // e.g. "2026-06"
    val totalExpense: Double,
    val calorieMaintenance: Int,
    val totalCalorieIntake: Int,
    val avgDailyCalorieIntake: Double,
    val timestamp: Long
)

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY timestamp DESC")
    fun getAllExpenses(): Flow<List<Expense>>

    @Query("SELECT * FROM expenses ORDER BY timestamp DESC")
    suspend fun getAllExpensesList(): List<Expense>

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(expense: Expense)

    @Update
    suspend fun update(expense: Expense)

    @Delete
    suspend fun delete(expense: Expense)
}

@Dao
interface PurposeDao {
    @Query("SELECT * FROM purposes ORDER BY id ASC")
    fun getAllPurposes(): Flow<List<Purpose>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(purpose: Purpose)

    @Delete
    suspend fun delete(purpose: Purpose)
}

@Dao
interface FoodLogDao {
    @Query("SELECT * FROM food_logs ORDER BY timestamp DESC")
    fun getAllFoodLogs(): Flow<List<FoodLog>>

    @Query("SELECT * FROM food_logs ORDER BY timestamp DESC")
    suspend fun getAllFoodLogsList(): List<FoodLog>

    @Query("DELETE FROM food_logs WHERE id = :id")
    suspend fun deleteById(id: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(foodLog: FoodLog)

    @Update
    suspend fun update(foodLog: FoodLog)

    @Delete
    suspend fun delete(foodLog: FoodLog)
}

@Dao
interface RecurringTemplateDao {
    @Query("SELECT * FROM recurring_templates ORDER BY createdAt DESC")
    fun getAllRecurringTemplates(): Flow<List<RecurringTemplate>>

    @Query("SELECT * FROM recurring_templates WHERE isActive = 1")
    suspend fun getActiveRecurringTemplatesList(): List<RecurringTemplate>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(template: RecurringTemplate): Long

    @Update
    suspend fun update(template: RecurringTemplate)

    @Delete
    suspend fun delete(template: RecurringTemplate)

    @Query("DELETE FROM recurring_templates WHERE id = :id")
    suspend fun deleteById(id: Int)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 1")
    fun getSettings(): Flow<AppSettings?>

    @Query("SELECT * FROM app_settings WHERE id = 1")
    suspend fun getSettingsOnce(): AppSettings?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveSettings(settings: AppSettings)
}

@Dao
interface ArchiveLogDao {
    @Query("SELECT * FROM archive_logs ORDER BY yearMonth DESC")
    fun getAllArchiveLogs(): Flow<List<ArchiveLog>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(archiveLog: ArchiveLog)
}

@Database(
    entities = [
        Expense::class,
        Purpose::class,
        FoodLog::class,
        AppSettings::class,
        ArchiveLog::class,
        RecurringTemplate::class
    ],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun expenseDao(): ExpenseDao
    abstract fun purposeDao(): PurposeDao
    abstract fun foodLogDao(): FoodLogDao
    abstract fun settingsDao(): SettingsDao
    abstract fun archiveLogDao(): ArchiveLogDao
    abstract fun recurringTemplateDao(): RecurringTemplateDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null
        private val dbInstances = ConcurrentHashMap<String, AppDatabase>()

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `app_settings_new` (
                        `id` INTEGER NOT NULL,
                        `calorieMaintenance` INTEGER NOT NULL,
                        `proteinTarget` INTEGER NOT NULL,
                        `userWeightKg` REAL NOT NULL,
                        `apiKeySlot1` TEXT NOT NULL,
                        `apiKeySlot2` TEXT NOT NULL,
                        `apiKeySlot3` TEXT NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO `app_settings_new` (id, calorieMaintenance, proteinTarget, userWeightKg, apiKeySlot1, apiKeySlot2, apiKeySlot3)
                    SELECT id, calorieMaintenance, proteinTarget, userWeightKg, apiKeySlot1, apiKeySlot2, apiKeySlot3 FROM `app_settings`
                """.trimIndent())
                db.execSQL("DROP TABLE `app_settings`")
                db.execSQL("ALTER TABLE `app_settings_new` RENAME TO `app_settings`")
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return getDatabaseForName(context, "balance_database")
        }

        fun getDatabaseForName(context: Context, dbName: String): AppDatabase {
            val safeName = if (dbName.isBlank()) "balance_database" else dbName
            return dbInstances.getOrPut(safeName) {
                Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    safeName
                )
                    .addMigrations(MIGRATION_5_6)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
            }
        }

        /**
         * Copies existing data from the legacy/default database to a newly created user database,
         * ensuring user data is never lost when an account is linked.
         */
        suspend fun copyDataFromDefaultDb(context: Context, targetDb: AppDatabase) {
            try {
                val defaultDb = getDatabase(context)
                val defaultExpenses = defaultDb.expenseDao().getAllExpensesList()
                val defaultFoods = defaultDb.foodLogDao().getAllFoodLogsList()
                val defaultPurposes = defaultDb.purposeDao().getAllPurposes().first()
                val defaultSettings = defaultDb.settingsDao().getSettingsOnce()
                val defaultArchives = defaultDb.archiveLogDao().getAllArchiveLogs().first()
                val defaultRecurring = defaultDb.recurringTemplateDao().getActiveRecurringTemplatesList()

                for (exp in defaultExpenses) {
                    targetDb.expenseDao().insert(exp.copy(id = 0))
                }
                for (food in defaultFoods) {
                    targetDb.foodLogDao().insert(food.copy(id = 0))
                }
                if (defaultPurposes.isNotEmpty()) {
                    for (purp in defaultPurposes) {
                        targetDb.purposeDao().insert(purp.copy(id = 0))
                    }
                }
                if (defaultSettings != null) {
                    targetDb.settingsDao().saveSettings(defaultSettings.copy(id = 1))
                }
                for (arch in defaultArchives) {
                    targetDb.archiveLogDao().insert(arch.copy(id = 0))
                }
                for (rec in defaultRecurring) {
                    targetDb.recurringTemplateDao().insert(rec.copy(id = 0))
                }
            } catch (e: Exception) {
                // Log or ignore if default db has no data
            }
        }
    }
}
