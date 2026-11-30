package com.example.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.*
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.*

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val archiveMutex = Mutex()
    private val recurringMutex = Mutex()
    private val cloudSyncMutex = Mutex()
    // --- Firebase Cloud Repository (Authentication & Firestore) ---
    val firebaseRepo = FirebaseRepository(application)
    val firebaseUser: StateFlow<FirebaseUser?> = firebaseRepo.currentUserState
    val isFirebaseReady: StateFlow<Boolean> = firebaseRepo.isFirebaseReady
    val firebaseInitError: StateFlow<String?> = firebaseRepo.initializationError

    @OptIn(ExperimentalCoroutinesApi::class)
    val firestoreExpenses: StateFlow<List<FirestoreExpense>> = firebaseUser
        .flatMapLatest { user ->
            if (user != null) {
                firebaseRepo.observeExpenses(user.uid)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val firestoreMeals: StateFlow<List<FirestoreMeal>> = firebaseUser
        .flatMapLatest { user ->
            if (user != null) {
                firebaseRepo.observeMeals(user.uid)
            } else {
                flowOf(emptyList())
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val accountDao = AccountDatabase.getDatabase(application).userAccountDao()
    private val authPrefs = application.getSharedPreferences("auth_prefs", Context.MODE_PRIVATE)
    private val KEY_LOGGED_IN_USER_ID = "logged_in_user_id"

    // User Account State
    private val _currentAccount = MutableStateFlow<UserAccount?>(null)
    val currentAccount: StateFlow<UserAccount?> = _currentAccount.asStateFlow()

    val allAccounts: StateFlow<List<UserAccount>> = accountDao.getAllAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Resolves the active Room database. If a user is logged in, returns their personal database
     * so that all data is linked to their specific account.
     */
    fun getActiveDb(): AppDatabase {
        val account = _currentAccount.value
        return if (account != null) {
            AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
        } else {
            AppDatabase.getDatabase(getApplication())
        }
    }

    // Expose lists of data from Room, reacting dynamically to the currently logged in user account
    @OptIn(ExperimentalCoroutinesApi::class)
    val expenses: StateFlow<List<Expense>> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.expenseDao().getAllExpenses()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val purposes: StateFlow<List<Purpose>> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.purposeDao().getAllPurposes()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val foodLogs: StateFlow<List<FoodLog>> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.foodLogDao().getAllFoodLogs()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val settings: StateFlow<AppSettings> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.settingsDao().getSettings().map { it ?: AppSettings() }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppSettings())

    @OptIn(ExperimentalCoroutinesApi::class)
    val archiveLogs: StateFlow<List<ArchiveLog>> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.archiveLogDao().getAllArchiveLogs()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val recurringTemplates: StateFlow<List<RecurringTemplate>> = _currentAccount
        .flatMapLatest { account ->
            val db = if (account != null) {
                AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
            } else {
                AppDatabase.getDatabase(getApplication())
            }
            db.recurringTemplateDao().getAllRecurringTemplates()
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // UI state for food analysis process
    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _analysisError = MutableStateFlow<String?>(null)
    val analysisError: StateFlow<String?> = _analysisError.asStateFlow()

    private val _lastAnalysisResult = MutableStateFlow<FoodAnalysisResult?>(null)
    val lastAnalysisResult: StateFlow<FoodAnalysisResult?> = _lastAnalysisResult.asStateFlow()

    // --- Gemini AI Assistant State ---
    private val geminiAssistantService = GeminiAssistantService()

    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isAssistantThinking = MutableStateFlow(false)
    val isAssistantThinking: StateFlow<Boolean> = _isAssistantThinking.asStateFlow()

    private val _lastSlotUsed = MutableStateFlow<String?>(null)
    val lastSlotUsed: StateFlow<String?> = _lastSlotUsed.asStateFlow()

    private val _assistantError = MutableStateFlow<String?>(null)
    val assistantError: StateFlow<String?> = _assistantError.asStateFlow()

    init {
        viewModelScope.launch {
            val savedUserId = authPrefs.getLong(KEY_LOGGED_IN_USER_ID, -1L)
            if (savedUserId != -1L) {
                val account = accountDao.getAccountById(savedUserId)
                if (account != null) {
                    _currentAccount.value = account
                }
            }

            val activeDb = getActiveDb()
            // Default settings
            val currentSettings = activeDb.settingsDao().getSettingsOnce()
            if (currentSettings == null) {
                activeDb.settingsDao().saveSettings(AppSettings())
            }

            // Default purposes
            activeDb.purposeDao().getAllPurposes().first().let { currentPurposes ->
                if (currentPurposes.isEmpty()) {
                    val defaults = listOf(
                        Purpose(name = "Food", colorHex = "#FFB692"),
                        Purpose(name = "Commute", colorHex = "#4FDBC8"),
                        Purpose(name = "Personal", colorHex = "#45D8F2"),
                        Purpose(name = "Groceries", colorHex = "#FF8B4D"),
                        Purpose(name = "Bills", colorHex = "#E0E0E0")
                    )
                    defaults.forEach { activeDb.purposeDao().insert(it) }
                }
            }

            // Automatically sync cloud records whenever an authenticated Firebase user is active
            launch {
                firebaseUser.filterNotNull().collectLatest { user ->
                    val sanitizedUsername = (user.email ?: "user").substringBefore("@").filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user" }
                    val existing = accountDao.getAccountByUsername(sanitizedUsername)
                    if (existing == null) {
                        val salt = PasswordHasher.generateSalt()
                        val hash = PasswordHasher.hashPassword("cloud_user", salt)
                        val dbName = "balance_user_${sanitizedUsername.lowercase()}.db"
                        val newAccount = UserAccount(
                            username = sanitizedUsername.lowercase(),
                            displayName = (user.email ?: "user").substringBefore("@"),
                            passwordHash = hash,
                            salt = salt,
                            dbFileName = dbName,
                            createdAt = System.currentTimeMillis(),
                            lastLoginAt = System.currentTimeMillis()
                        )
                        val insertedId = accountDao.insertAccount(newAccount)
                        _currentAccount.value = newAccount.copy(id = insertedId)
                        authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                    } else {
                        _currentAccount.value = existing
                    }
                    syncCloudDataToLocalDb()
                }
            }

            // Perform check and generation of archive logs for past months
            archivePastMonths()
            processRecurringLogs()
        }
    }

    // --- Account Management Operations ---

    fun createAccount(
        username: String,
        password: String,
        copyExistingData: Boolean = true,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanUsername = username.trim()
        if (cleanUsername.length < 3) {
            onResult(false, "Username or email must be at least 3 characters.")
            return
        }
        val isEmail = cleanUsername.contains("@") && android.util.Patterns.EMAIL_ADDRESS.matcher(cleanUsername).matches()
        if (!isEmail && !cleanUsername.matches(Regex("^[a-zA-Z0-9_.-]+$"))) {
            onResult(false, "Username can only contain letters, numbers, underscores, dashes, and periods.")
            return
        }
        if (password.length < 4) {
            onResult(false, "Password must be at least 4 characters.")
            return
        }

        viewModelScope.launch {
            try {
                val existing = accountDao.getAccountByUsername(cleanUsername)
                if (existing != null) {
                    onResult(false, "Username '$cleanUsername' is already registered. Please choose another username or log in.")
                    return@launch
                }

                val salt = PasswordHasher.generateSalt()
                val hash = PasswordHasher.hashPassword(password, salt)
                val sanitized = cleanUsername.lowercase().replace(Regex("[^a-z0-9_]"), "_")
                val dbName = "balance_user_${sanitized}.db"

                val newAccount = UserAccount(
                    username = cleanUsername.lowercase(),
                    displayName = cleanUsername,
                    passwordHash = hash,
                    salt = salt,
                    dbFileName = dbName,
                    createdAt = System.currentTimeMillis(),
                    lastLoginAt = System.currentTimeMillis()
                )

                val insertedId = accountDao.insertAccount(newAccount)
                val fullAccount = newAccount.copy(id = insertedId)

                // Setup personal linked database
                val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                if (copyExistingData) {
                    AppDatabase.copyDataFromDefaultDb(getApplication(), userDb)
                }

                // Ensure baseline purposes & settings exist in user database
                val currentSettings = userDb.settingsDao().getSettingsOnce()
                if (currentSettings == null) {
                    userDb.settingsDao().saveSettings(AppSettings())
                }
                val currentPurposes = userDb.purposeDao().getAllPurposes().first()
                if (currentPurposes.isEmpty()) {
                    val defaults = listOf(
                        Purpose(name = "Food", colorHex = "#FFB692"),
                        Purpose(name = "Commute", colorHex = "#4FDBC8"),
                        Purpose(name = "Personal", colorHex = "#45D8F2"),
                        Purpose(name = "Groceries", colorHex = "#FF8B4D"),
                        Purpose(name = "Bills", colorHex = "#E0E0E0")
                    )
                    defaults.forEach { userDb.purposeDao().insert(it) }
                }

                authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                _currentAccount.value = fullAccount
                clearChatHistory()
                archivePastMonths()

                // Persist account credentials to Cloud Firestore so they survive app deletion/reinstall
                try {
                    firebaseRepo.saveUserAccountMetadata(
                        username = cleanUsername.lowercase(),
                        displayName = cleanUsername.substringBefore("@"),
                        passwordHash = hash,
                        salt = salt
                    )
                } catch (_: Exception) {}

                // If user entered an email, also create Firebase Auth account
                if (cleanUsername.contains("@") && android.util.Patterns.EMAIL_ADDRESS.matcher(cleanUsername).matches()) {
                    try {
                        firebaseRepo.signUp(cleanUsername, password)
                    } catch (_: Exception) {}
                }

                syncCloudDataToLocalDb()
                onResult(true, "Account created! Linked to personal database $dbName and Firebase Cloud.")
            } catch (e: Exception) {
                onResult(false, e.message ?: "Failed to create account.")
            }
        }
    }

    fun login(
        username: String,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        val cleanUsername = username.trim()
        if (cleanUsername.isBlank() || password.isBlank()) {
            onResult(false, "Please enter both username and password.")
            return
        }

        viewModelScope.launch {
            try {
                val account = accountDao.getAccountByUsername(cleanUsername)
                if (account == null) {
                    // Check if account metadata exists in Cloud Firestore backup (after reinstallation)
                    val remote = firebaseRepo.getUserAccountMetadata(cleanUsername)
                    if (remote != null) {
                        val rHash = remote["passwordHash"] as? String ?: ""
                        val rSalt = remote["salt"] as? String ?: ""
                        val rDisplayName = remote["displayName"] as? String ?: cleanUsername
                        val isValid = PasswordHasher.verifyPassword(password, rSalt, rHash)
                        if (isValid) {
                            val sanitized = cleanUsername.lowercase().replace(Regex("[^a-z0-9_]"), "_")
                            val dbName = "balance_user_${sanitized}.db"
                            val restoredAccount = UserAccount(
                                username = cleanUsername.lowercase(),
                                displayName = rDisplayName,
                                passwordHash = rHash,
                                salt = rSalt,
                                dbFileName = dbName,
                                createdAt = System.currentTimeMillis(),
                                lastLoginAt = System.currentTimeMillis()
                            )
                            val insertedId = accountDao.insertAccount(restoredAccount)
                            val fullAccount = restoredAccount.copy(id = insertedId)
                            authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                            _currentAccount.value = fullAccount
                            clearChatHistory()

                            val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                            if (userDb.settingsDao().getSettingsOnce() == null) {
                                userDb.settingsDao().saveSettings(AppSettings())
                            }

                            // Restore all past cloud expenses and meals into the local database
                            syncCloudDataToLocalDb()
                            archivePastMonths()

                            onResult(true, "Welcome back, $rDisplayName! Restored from cloud backup.")
                            return@launch
                        } else {
                            onResult(false, "Incorrect password for '$cleanUsername'.")
                            return@launch
                        }
                    }

                    onResult(false, "No account found with username '$cleanUsername'. Please check spelling or create an account.")
                    return@launch
                }

                val isValid = PasswordHasher.verifyPassword(password, account.salt, account.passwordHash)
                if (!isValid) {
                    onResult(false, "Incorrect password for '$cleanUsername'.")
                    return@launch
                }

                val updated = account.copy(lastLoginAt = System.currentTimeMillis())
                accountDao.updateAccount(updated)

                authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, account.id).apply()
                _currentAccount.value = updated
                clearChatHistory()

                val userDb = AppDatabase.getDatabaseForName(getApplication(), account.dbFileName)
                if (userDb.settingsDao().getSettingsOnce() == null) {
                    userDb.settingsDao().saveSettings(AppSettings())
                }

                // If an email was used, also authenticate with Firebase Auth
                if (cleanUsername.contains("@")) {
                    try {
                        firebaseRepo.logIn(cleanUsername, password)
                    } catch (_: Exception) {}
                }

                // Cloud-sync any remote changes
                syncCloudDataToLocalDb()
                archivePastMonths()

                onResult(true, "Welcome back, ${account.displayName}!")
            } catch (e: Exception) {
                onResult(false, e.message ?: "Login failed.")
            }
        }
    }

    fun logout() {
        authPrefs.edit().remove(KEY_LOGGED_IN_USER_ID).apply()
        _currentAccount.value = null
        clearChatHistory()
    }

    fun switchAccount(
        targetAccount: UserAccount,
        password: String,
        onResult: (Boolean, String) -> Unit
    ) {
        login(targetAccount.username, password, onResult)
    }

    // --- Expense Operations ---
    fun addExpense(
        amount: Double,
        purpose: String,
        notes: String = "",
        date: Date = Date(),
        paymentMethod: String = "Cash",
        recurringFrequency: String = "NONE"
    ) {
        viewModelScope.launch {
            val activeDb = getActiveDb()
            val noteWithRecurring = if (recurringFrequency.isNotBlank() && !recurringFrequency.equals("NONE", ignoreCase = true)) {
                if (notes.isNotBlank()) "$notes (${recurringFrequency.lowercase()} recurring)" else "(${recurringFrequency.lowercase()} recurring)"
            } else {
                notes
            }

            activeDb.expenseDao().insert(
                Expense(
                    amount = amount,
                    purpose = purpose,
                    timestamp = date.time,
                    notes = noteWithRecurring
                )
            )
            val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
            if (uid != null) {
                firebaseRepo.addExpense(
                    uid,
                    FirestoreExpense(
                        amount = amount,
                        category = purpose,
                        note = noteWithRecurring,
                        paymentMethod = paymentMethod,
                        timestamp = Timestamp(date)
                    )
                )
            }

            // If user selected recurring daily, weekly or monthly, create recurring template
            val freqUpper = recurringFrequency.trim().uppercase(Locale.getDefault())
            if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                val cal = Calendar.getInstance().apply { time = date }
                val nextDue = calculateNextDue(freqUpper, date.time)
                activeDb.recurringTemplateDao().insert(
                    RecurringTemplate(
                        type = "EXPENSE",
                        frequency = freqUpper,
                        amount = amount,
                        purposeOrCategory = purpose,
                        note = notes,
                        paymentMethod = paymentMethod,
                        hour = cal.get(Calendar.HOUR_OF_DAY),
                        minute = cal.get(Calendar.MINUTE),
                        dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
                        dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                        lastLoggedTimestamp = date.time,
                        nextDueTimestamp = nextDue,
                        isActive = true
                    )
                )
            }

            archivePastMonths()
        }
    }

    fun updateExpense(expense: Expense) {
        viewModelScope.launch {
            getActiveDb().expenseDao().update(expense)
            archivePastMonths()
        }
    }

    fun deleteExpense(expense: Expense) {
        viewModelScope.launch {
            getActiveDb().expenseDao().delete(expense)
            val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
            if (uid != null) {
                try {
                    val remoteExpenses = firebaseRepo.getExpensesOnce(uid)
                    val matching = remoteExpenses.find {
                        Math.abs(it.timestamp.toDate().time - expense.timestamp) < 2000 &&
                        it.amount == expense.amount
                    }
                    if (matching != null && matching.id.isNotBlank()) {
                        firebaseRepo.deleteExpense(uid, matching.id)
                    }
                } catch (_: Exception) {}
            }
            archivePastMonths()
        }
    }

    // --- Purpose & Category Operations ---
    fun addPurpose(name: String, colorHex: String = "#4FDBC8") {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val current = getActiveDb().purposeDao().getAllPurposes().first()
            if (current.none { it.name.equals(trimmed, ignoreCase = true) }) {
                getActiveDb().purposeDao().insert(Purpose(name = trimmed, colorHex = colorHex))
            }
        }
    }

    fun deletePurpose(purpose: Purpose) {
        viewModelScope.launch {
            getActiveDb().purposeDao().delete(purpose)
        }
    }

    fun deleteCategoryByName(name: String) {
        viewModelScope.launch {
            val all = getActiveDb().purposeDao().getAllPurposes().first()
            val target = all.find { it.name.equals(name.trim(), ignoreCase = true) }
            if (target != null) {
                getActiveDb().purposeDao().delete(target)
            }
        }
    }

    // --- Food Log Operations ---
    fun addFoodLog(
        name: String,
        calories: Int,
        protein: Int,
        summary: String,
        imagePath: String? = null,
        date: Date = Date(),
        mealType: String = "lunch",
        recurringFrequency: String = "NONE"
    ) {
        viewModelScope.launch {
            val activeDb = getActiveDb()
            val summaryWithRecurring = if (recurringFrequency.isNotBlank() && !recurringFrequency.equals("NONE", ignoreCase = true)) {
                if (summary.isNotBlank()) "$summary (${recurringFrequency.lowercase()} recurring)" else "(${recurringFrequency.lowercase()} recurring)"
            } else {
                summary
            }

            activeDb.foodLogDao().insert(
                FoodLog(
                    name = name,
                    calories = calories,
                    protein = protein,
                    summary = summaryWithRecurring,
                    imagePath = imagePath,
                    timestamp = date.time
                )
            )
            val uid = firebaseRepo.currentUid
            if (uid != null) {
                firebaseRepo.addMeal(
                    uid,
                    FirestoreMeal(
                        foodName = name,
                        mealType = mealType,
                        calories = calories.toDouble(),
                        proteinGrams = protein.toDouble(),
                        carbsGrams = 0.0,
                        fatGrams = 0.0,
                        servingSize = summaryWithRecurring.ifBlank { "1 serving" },
                        source = if (recurringFrequency.isNotBlank() && !recurringFrequency.equals("NONE", ignoreCase = true)) "recurring_${recurringFrequency.lowercase()}" else "manual",
                        timestamp = Timestamp(date)
                    ),
                    null
                )
            }

            // If user selected recurring daily, weekly or monthly, create recurring template
            val freqUpper = recurringFrequency.trim().uppercase(Locale.getDefault())
            if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                val cal = Calendar.getInstance().apply { time = date }
                val nextDue = calculateNextDue(freqUpper, date.time)
                activeDb.recurringTemplateDao().insert(
                    RecurringTemplate(
                        type = "FOOD",
                        frequency = freqUpper,
                        foodName = name,
                        calories = calories,
                        protein = protein,
                        summary = summary,
                        mealType = mealType,
                        hour = cal.get(Calendar.HOUR_OF_DAY),
                        minute = cal.get(Calendar.MINUTE),
                        dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
                        dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                        lastLoggedTimestamp = date.time,
                        nextDueTimestamp = nextDue,
                        isActive = true
                    )
                )
            }

            archivePastMonths()
        }
    }

    fun updateFoodLog(foodLog: FoodLog) {
        viewModelScope.launch {
            getActiveDb().foodLogDao().update(foodLog)
            archivePastMonths()
        }
    }

    fun deleteFoodLog(foodLog: FoodLog) {
        viewModelScope.launch {
            getActiveDb().foodLogDao().delete(foodLog)
            val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
            if (uid != null) {
                try {
                    val remoteMeals = firebaseRepo.getMealsOnce(uid)
                    val matching = remoteMeals.find {
                        Math.abs(it.timestamp.toDate().time - foodLog.timestamp) < 3000 &&
                        it.foodName.equals(foodLog.name, ignoreCase = true)
                    }
                    if (matching != null && matching.id.isNotBlank()) {
                        firebaseRepo.deleteMeal(uid, matching.id)
                    }
                } catch (_: Exception) {}
            }
            archivePastMonths()
        }
    }

    // --- Recurring Schedule Engine ---

    private fun calculateNextDue(frequency: String, fromTimestamp: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = fromTimestamp }
        when (frequency.uppercase(Locale.getDefault())) {
            "DAILY" -> cal.add(Calendar.DAY_OF_YEAR, 1)
            "WEEKLY" -> cal.add(Calendar.WEEK_OF_YEAR, 1)
            "MONTHLY" -> cal.add(Calendar.MONTH, 1)
            else -> cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun processRecurringLogs() {
        viewModelScope.launch {
            recurringMutex.withLock {
                try {
                    val activeDb = getActiveDb()
                    val templates = activeDb.recurringTemplateDao().getActiveRecurringTemplatesList()
                    val now = System.currentTimeMillis()
                    val cal = Calendar.getInstance()
                    val maxCatchupIterations = 60

                    for (template in templates) {
                        if (template.nextDueTimestamp in 1..now) {
                            var dueTime = template.nextDueTimestamp
                            var updatedNextDue = dueTime
                            var iterations = 0

                            while (dueTime in 1..now && iterations < maxCatchupIterations) {
                                iterations++
                                if (template.type == "EXPENSE") {
                                    activeDb.expenseDao().insert(
                                        Expense(
                                            amount = template.amount,
                                            purpose = template.purposeOrCategory,
                                            notes = if (template.note.isNotBlank()) "${template.note} (Auto-logged ${template.frequency.lowercase()})" else "(Auto-logged ${template.frequency.lowercase()})",
                                            timestamp = dueTime
                                        )
                                    )
                                    val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
                                    if (uid != null) {
                                        firebaseRepo.addExpense(
                                            uid,
                                            FirestoreExpense(
                                                amount = template.amount,
                                                category = template.purposeOrCategory,
                                                note = template.note,
                                                paymentMethod = template.paymentMethod,
                                                timestamp = Timestamp(Date(dueTime))
                                            )
                                        )
                                    }
                                } else if (template.type == "FOOD") {
                                    activeDb.foodLogDao().insert(
                                        FoodLog(
                                            name = template.foodName,
                                            calories = template.calories,
                                            protein = template.protein,
                                            summary = if (template.summary.isNotBlank()) "${template.summary} (Auto-logged ${template.frequency.lowercase()})" else "(Auto-logged ${template.frequency.lowercase()})",
                                            timestamp = dueTime
                                        )
                                    )
                                    val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
                                    if (uid != null) {
                                        firebaseRepo.addMeal(
                                            uid,
                                            FirestoreMeal(
                                                foodName = template.foodName,
                                                mealType = template.mealType,
                                                calories = template.calories.toDouble(),
                                                proteinGrams = template.protein.toDouble(),
                                                servingSize = template.summary.ifBlank { "1 serving" },
                                                source = "auto_recurring_${template.frequency.lowercase()}",
                                                timestamp = Timestamp(Date(dueTime))
                                            ),
                                            null
                                        )
                                    }
                                }

                                // Advance to next interval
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

                            // If cap was reached on an ancient schedule, fast-forward nextDue past now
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

                            activeDb.recurringTemplateDao().update(
                                template.copy(
                                    lastLoggedTimestamp = now,
                                    nextDueTimestamp = updatedNextDue
                                )
                            )
                        }
                    }
                    archivePastMonths()
                } catch (e: Exception) {
                    Log.e("MainViewModel", "Error in processRecurringLogs: ${e.message}")
                }
            }
        }
    }

    fun deleteRecurringTemplate(id: Int) {
        viewModelScope.launch {
            getActiveDb().recurringTemplateDao().deleteById(id)
        }
    }

    fun toggleRecurringTemplate(template: RecurringTemplate) {
        viewModelScope.launch {
            getActiveDb().recurringTemplateDao().update(template.copy(isActive = !template.isActive))
        }
    }

    // --- Settings & Weight Target Operations ---
    fun updateSettings(
        maintenance: Int,
        proteinGoal: Int = 120,
        userWeight: Double = 65.0,
        key1: String,
        key2: String,
        key3: String
    ) {
        viewModelScope.launch {
            val currentSettings = getActiveDb().settingsDao().getSettingsOnce() ?: AppSettings()
            getActiveDb().settingsDao().saveSettings(
                currentSettings.copy(
                    calorieMaintenance = maintenance,
                    proteinTarget = proteinGoal,
                    userWeightKg = userWeight,
                    apiKeySlot1 = key1,
                    apiKeySlot2 = key2,
                    apiKeySlot3 = key3
                )
            )
        }
    }

    fun updateUserWeight(weightKg: Double) {
        viewModelScope.launch {
            val currentSettings = getActiveDb().settingsDao().getSettingsOnce() ?: AppSettings()
            val autoProteinTarget = (weightKg * 1.8).toInt().coerceAtLeast(20)
            getActiveDb().settingsDao().saveSettings(
                currentSettings.copy(
                    userWeightKg = weightKg,
                    proteinTarget = autoProteinTarget
                )
            )
        }
    }

    fun updateCalorieMaintenance(maintenance: Int) {
        viewModelScope.launch {
            val currentSettings = getActiveDb().settingsDao().getSettingsOnce() ?: AppSettings()
            getActiveDb().settingsDao().saveSettings(
                currentSettings.copy(calorieMaintenance = maintenance)
            )
        }
    }

    fun updateProteinTarget(proteinGoal: Int) {
        viewModelScope.launch {
            val currentSettings = getActiveDb().settingsDao().getSettingsOnce() ?: AppSettings()
            getActiveDb().settingsDao().saveSettings(
                currentSettings.copy(proteinTarget = proteinGoal)
            )
        }
    }

    // --- Gemini AI Assistant Query with Multi-Model Fallback ---
    fun sendAssistantQuery(promptText: String, onResponseReceived: ((String) -> Unit)? = null) {
        val trimmed = promptText.trim()
        if (trimmed.isBlank()) return

        val userMessage = ChatMessage(role = "user", content = trimmed)
        val priorHistory = _chatMessages.value
        _chatMessages.value = _chatMessages.value + userMessage
        _isAssistantThinking.value = true
        _assistantError.value = null

        viewModelScope.launch {
            val activeDb = getActiveDb()
            val localExpenses = try { activeDb.expenseDao().getAllExpensesList() } catch (_: Exception) { emptyList() }
            val localFoodLogs = try { activeDb.foodLogDao().getAllFoodLogsList() } catch (_: Exception) { emptyList() }
            val currentSettings = try { activeDb.settingsDao().getSettingsOnce() ?: AppSettings() } catch (_: Exception) { AppSettings() }

            // Fix #1: Combine Firestore Cloud and Local records so Dona always sees all data
            val cloudExpenses = firestoreExpenses.value.map { fe ->
                Expense(
                    id = fe.id.hashCode(),
                    amount = fe.amount,
                    purpose = fe.category,
                    notes = fe.note,
                    timestamp = fe.timestamp.toDate().time
                )
            }
            val currentExpenses = if (cloudExpenses.isNotEmpty()) {
                (cloudExpenses + localExpenses).distinctBy { "${it.timestamp}_${it.amount}_${it.purpose}" }
            } else {
                localExpenses
            }

            val cloudMeals = firestoreMeals.value.map { fm ->
                FoodLog(
                    id = fm.id.hashCode(),
                    name = fm.foodName,
                    calories = fm.calories.toInt(),
                    protein = fm.proteinGrams.toInt(),
                    summary = fm.servingSize,
                    imagePath = fm.imageUrl,
                    timestamp = fm.timestamp.toDate().time
                )
            }
            val currentFoodLogs = if (cloudMeals.isNotEmpty()) {
                (cloudMeals + localFoodLogs).distinctBy { "${it.timestamp}_${it.name}_${it.calories}" }
            } else {
                localFoodLogs
            }

            try {
                val result = geminiAssistantService.askAssistant(
                    userPrompt = trimmed,
                    conversationHistory = priorHistory,
                    expenses = currentExpenses,
                    foodLogs = currentFoodLogs,
                    calorieMaintenance = currentSettings.calorieMaintenance,
                    apiKeySlot1 = currentSettings.apiKeySlot1,
                    apiKeySlot2 = currentSettings.apiKeySlot2,
                    apiKeySlot3 = currentSettings.apiKeySlot3,
                    fallbackEnvKey = BuildConfig.GEMINI_API_KEY
                )

                _isAssistantThinking.value = false
                result.onSuccess { assistantRes ->
                    val badge = if (assistantRes.successfulModel.isNotBlank()) {
                        "${assistantRes.successfulSlot} • ${assistantRes.successfulModel}"
                    } else {
                        assistantRes.successfulSlot
                    }
                    val assistantMsg = ChatMessage(
                        role = "assistant",
                        content = assistantRes.reply,
                        slotUsed = badge
                    )
                    _chatMessages.value = _chatMessages.value + assistantMsg
                    _lastSlotUsed.value = badge
                    onResponseReceived?.invoke(assistantRes.reply)
                }.onFailure { err ->
                    val errorText = err.message ?: "Unknown error while processing query with Dona."
                    _assistantError.value = errorText
                    val errorMsg = ChatMessage(
                        role = "assistant",
                        content = "⚠️ $errorText",
                        slotUsed = "Failed"
                    )
                    _chatMessages.value = _chatMessages.value + errorMsg
                }
            } catch (e: Exception) {
                _isAssistantThinking.value = false
                val offlineReply = LocalMetricsAggregator.generateOfflineResponse(
                    userPrompt = trimmed,
                    expenses = currentExpenses,
                    foodLogs = currentFoodLogs,
                    calorieMaintenance = currentSettings.calorieMaintenance
                )
                val badge = "Local (Offline) • Pre-calculated Engine"
                val assistantMsg = ChatMessage(
                    role = "assistant",
                    content = offlineReply,
                    slotUsed = badge
                )
                _chatMessages.value = _chatMessages.value + assistantMsg
                _lastSlotUsed.value = badge
                onResponseReceived?.invoke(offlineReply)
            }
        }
    }

    fun clearChatHistory() {
        _chatMessages.value = emptyList()
        _assistantError.value = null
    }

    // --- Gemini AI Analysis ---
    fun analyzeFoodAndSave(foodText: String?, bitmap: Bitmap?, savedImagePath: String? = null) {
        _isAnalyzing.value = true
        _analysisError.value = null
        _lastAnalysisResult.value = null

        viewModelScope.launch {
            try {
                val activeDb = getActiveDb()
                val currentSettings = activeDb.settingsDao().getSettingsOnce() ?: AppSettings()
                val apiKeys = listOf(
                    currentSettings.apiKeySlot1,
                    currentSettings.apiKeySlot2,
                    currentSettings.apiKeySlot3,
                    BuildConfig.GEMINI_API_KEY
                ).filter { it.isNotBlank() }

                val result = GeminiClient.analyzeFood(foodText, bitmap, apiKeys)
                
                // Save immediately to local Room DB for instant UI responsiveness
                activeDb.foodLogDao().insert(
                    FoodLog(
                        name = result.foodName,
                        calories = result.calories.toInt(),
                        protein = result.proteinGrams.toInt(),
                        summary = result.summary,
                        imagePath = savedImagePath,
                        timestamp = System.currentTimeMillis()
                    )
                )

                _lastAnalysisResult.value = result
                archivePastMonths()

                // Optimization: Dismiss loading indicator immediately so user can proceed
                _isAnalyzing.value = false

                // Offload Cloud Firestore & Cloud Storage upload to background coroutine
                val uid = firebaseRepo.currentUid
                if (uid != null) {
                    val firestoreMeal = FirestoreMeal(
                        foodName = result.foodName,
                        mealType = result.mealType.lowercase(Locale.getDefault()).ifBlank { "snack" },
                        calories = result.calories,
                        proteinGrams = result.proteinGrams,
                        carbsGrams = result.carbsGrams,
                        fatGrams = result.fatGrams,
                        servingSize = result.servingSize.ifBlank { "200g" },
                        source = "ai_estimated",
                        timestamp = Timestamp(Date())
                    )
                    viewModelScope.launch(Dispatchers.IO) {
                        try {
                            firebaseRepo.addMeal(uid, firestoreMeal, bitmap)
                        } catch (e: Exception) {
                            Log.w("MainViewModel", "Background cloud sync of meal completed with notice: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                _analysisError.value = e.message ?: "An error occurred during food analysis."
            } finally {
                _isAnalyzing.value = false
            }
        }
    }

    suspend fun analyzeFoodEstimates(foodText: String?, bitmap: Bitmap?): Result<FoodAnalysisResult> {
        return try {
            val activeDb = getActiveDb()
            val currentSettings = activeDb.settingsDao().getSettingsOnce() ?: AppSettings()
            val apiKeys = listOf(
                currentSettings.apiKeySlot1,
                currentSettings.apiKeySlot2,
                currentSettings.apiKeySlot3,
                BuildConfig.GEMINI_API_KEY
            ).filter { it.isNotBlank() }

            val result = GeminiClient.analyzeFood(foodText, bitmap, apiKeys)
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- Firebase Authentication Methods ---

    fun signUpWithFirebase(
        email: String,
        pass: String,
        confirmPass: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
            onResult(false, "Please enter a valid email address.")
            return
        }
        if (pass.length < 6) {
            onResult(false, "Password must be at least 6 characters.")
            return
        }
        if (pass != confirmPass) {
            onResult(false, "Passwords do not match.")
            return
        }

        viewModelScope.launch {
            val sanitizedUsername = cleanEmail.substringBefore("@").filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user_${System.currentTimeMillis() % 10000}" }
            val salt = PasswordHasher.generateSalt()
            val hash = PasswordHasher.hashPassword(pass, salt)
            val dbName = "balance_user_${sanitizedUsername.lowercase()}.db"

            // Save user account metadata to Cloud Firestore so credentials and data survive reinstallations
            try {
                firebaseRepo.saveUserAccountMetadata(
                    username = sanitizedUsername.lowercase(),
                    displayName = cleanEmail.substringBefore("@"),
                    passwordHash = hash,
                    salt = salt
                )
            } catch (_: Exception) {}

            val result = firebaseRepo.signUp(cleanEmail, pass)
            result.onSuccess {
                try {
                    val existing = accountDao.getAccountByUsername(sanitizedUsername)
                    if (existing == null) {
                        val newAccount = UserAccount(
                            username = sanitizedUsername.lowercase(),
                            displayName = cleanEmail.substringBefore("@"),
                            passwordHash = hash,
                            salt = salt,
                            dbFileName = dbName,
                            createdAt = System.currentTimeMillis(),
                            lastLoginAt = System.currentTimeMillis()
                        )
                        val insertedId = accountDao.insertAccount(newAccount)
                        val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                        AppDatabase.copyDataFromDefaultDb(getApplication(), userDb)
                        authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                        _currentAccount.value = newAccount.copy(id = insertedId)
                    } else {
                        val updated = existing.copy(lastLoginAt = System.currentTimeMillis())
                        accountDao.updateAccount(updated)
                        authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, existing.id).apply()
                        _currentAccount.value = updated
                    }
                    syncCloudDataToLocalDb()
                } catch (e: Exception) {
                    Log.w("MainViewModel", "Local mirror account creation: ${e.message}")
                }
                onResult(true, null)
            }.onFailure { err ->
                try {
                    val existing = accountDao.getAccountByUsername(sanitizedUsername)
                    if (existing != null) {
                        val isValid = PasswordHasher.verifyPassword(pass, existing.salt, existing.passwordHash)
                        if (isValid) {
                            val updated = existing.copy(lastLoginAt = System.currentTimeMillis())
                            accountDao.updateAccount(updated)
                            authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, existing.id).apply()
                            _currentAccount.value = updated
                            syncCloudDataToLocalDb()
                            onResult(true, null)
                        } else {
                            onResult(false, "An account with this email already exists. Please log in with your password.")
                        }
                        return@launch
                    }

                    val newAccount = UserAccount(
                        username = sanitizedUsername.lowercase(),
                        displayName = cleanEmail.substringBefore("@"),
                        passwordHash = hash,
                        salt = salt,
                        dbFileName = dbName,
                        createdAt = System.currentTimeMillis(),
                        lastLoginAt = System.currentTimeMillis()
                    )
                    val insertedId = accountDao.insertAccount(newAccount)
                    val fullAccount = newAccount.copy(id = insertedId)
                    val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                    AppDatabase.copyDataFromDefaultDb(getApplication(), userDb)
                    authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                    _currentAccount.value = fullAccount
                    syncCloudDataToLocalDb()
                    onResult(true, null)
                } catch (localEx: Exception) {
                    onResult(false, localEx.message ?: "Could not complete account creation.")
                }
            }
        }
    }

    fun logInWithFirebase(
        email: String,
        pass: String,
        onResult: (Boolean, String?) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            onResult(false, "Please enter your email.")
            return
        }
        if (pass.isBlank()) {
            onResult(false, "Please enter your password.")
            return
        }

        viewModelScope.launch {
            val sanitizedUsername = cleanEmail.substringBefore("@").filter { it.isLetterOrDigit() || it == '_' }.ifBlank { "user" }
            val result = firebaseRepo.logIn(cleanEmail, pass)
            result.onSuccess {
                var account = accountDao.getAccountByUsername(sanitizedUsername)
                if (account != null) {
                    val updated = account.copy(lastLoginAt = System.currentTimeMillis())
                    accountDao.updateAccount(updated)
                    authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, account.id).apply()
                    _currentAccount.value = updated
                } else {
                    val salt = PasswordHasher.generateSalt()
                    val hash = PasswordHasher.hashPassword(pass, salt)
                    val dbName = "balance_user_${sanitizedUsername.lowercase()}.db"
                    val newAccount = UserAccount(
                        username = sanitizedUsername.lowercase(),
                        displayName = cleanEmail.substringBefore("@"),
                        passwordHash = hash,
                        salt = salt,
                        dbFileName = dbName,
                        createdAt = System.currentTimeMillis(),
                        lastLoginAt = System.currentTimeMillis()
                    )
                    val insertedId = accountDao.insertAccount(newAccount)
                    val fullAccount = newAccount.copy(id = insertedId)
                    val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                    AppDatabase.copyDataFromDefaultDb(getApplication(), userDb)
                    authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                    _currentAccount.value = fullAccount
                }
                syncCloudDataToLocalDb()
                onResult(true, null)
            }.onFailure { err ->
                try {
                    // 1. Check local database
                    val localAccount = accountDao.getAccountByUsername(sanitizedUsername)
                    if (localAccount != null) {
                        if (PasswordHasher.verifyPassword(pass, localAccount.salt, localAccount.passwordHash)) {
                            val updated = localAccount.copy(lastLoginAt = System.currentTimeMillis())
                            accountDao.updateAccount(updated)
                            authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, localAccount.id).apply()
                            _currentAccount.value = updated
                            syncCloudDataToLocalDb()
                            onResult(true, null)
                            return@launch
                        } else {
                            onResult(false, "Incorrect password. Please verify your password and try again.")
                            return@launch
                        }
                    }

                    // 2. Check remote Firestore backup (if app was reinstalled or new device)
                    val remote = firebaseRepo.getUserAccountMetadata(sanitizedUsername)
                        ?: firebaseRepo.getUserAccountMetadata(cleanEmail)
                    if (remote != null) {
                        val rHash = remote["passwordHash"] as? String ?: ""
                        val rSalt = remote["salt"] as? String ?: ""
                        val rDisplayName = remote["displayName"] as? String ?: cleanEmail.substringBefore("@")
                        val isValid = PasswordHasher.verifyPassword(pass, rSalt, rHash)
                        if (isValid) {
                            val dbName = "balance_user_${sanitizedUsername.lowercase()}.db"
                            val restoredAccount = UserAccount(
                                username = sanitizedUsername.lowercase(),
                                displayName = rDisplayName,
                                passwordHash = rHash,
                                salt = rSalt,
                                dbFileName = dbName,
                                createdAt = System.currentTimeMillis(),
                                lastLoginAt = System.currentTimeMillis()
                            )
                            val insertedId = accountDao.insertAccount(restoredAccount)
                            val fullAccount = restoredAccount.copy(id = insertedId)
                            authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                            _currentAccount.value = fullAccount
                            clearChatHistory()

                            val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                            if (userDb.settingsDao().getSettingsOnce() == null) {
                                userDb.settingsDao().saveSettings(AppSettings())
                            }

                            // Restore all past cloud expenses and meals into the local database
                            syncCloudDataToLocalDb()
                            archivePastMonths()

                            // If Firebase Auth direct sign-in failed because user was not yet created in Auth, register them
                            try {
                                firebaseRepo.signUp(cleanEmail, pass)
                            } catch (_: Exception) {}

                            onResult(true, null)
                            return@launch
                        } else {
                            onResult(false, "Incorrect password. Please verify your password and try again.")
                            return@launch
                        }
                    }

                    // 3. Neither local nor remote account found
                    // If the user entered valid registration credentials (>= 6 chars), attempt automatic sign-up
                    if (pass.length >= 6 && android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches()) {
                        val signUpResult = firebaseRepo.signUp(cleanEmail, pass)
                        signUpResult.onSuccess {
                            val salt = PasswordHasher.generateSalt()
                            val hash = PasswordHasher.hashPassword(pass, salt)
                            val dbName = "balance_user_${sanitizedUsername.lowercase()}.db"
                            val newAccount = UserAccount(
                                username = sanitizedUsername.lowercase(),
                                displayName = cleanEmail.substringBefore("@"),
                                passwordHash = hash,
                                salt = salt,
                                dbFileName = dbName,
                                createdAt = System.currentTimeMillis(),
                                lastLoginAt = System.currentTimeMillis()
                            )
                            val insertedId = accountDao.insertAccount(newAccount)
                            val fullAccount = newAccount.copy(id = insertedId)
                            val userDb = AppDatabase.getDatabaseForName(getApplication(), dbName)
                            AppDatabase.copyDataFromDefaultDb(getApplication(), userDb)
                            authPrefs.edit().putLong(KEY_LOGGED_IN_USER_ID, insertedId).apply()
                            _currentAccount.value = fullAccount
                            try {
                                firebaseRepo.saveUserAccountMetadata(
                                    username = sanitizedUsername.lowercase(),
                                    displayName = cleanEmail.substringBefore("@"),
                                    passwordHash = hash,
                                    salt = salt
                                )
                            } catch (_: Exception) {}
                            syncCloudDataToLocalDb()
                            onResult(true, null)
                            return@launch
                        }.onFailure { signUpErr ->
                            val msg = signUpErr.message.orEmpty()
                            if (msg.contains("already in use", ignoreCase = true) || msg.contains("collision", ignoreCase = true)) {
                                onResult(false, "Incorrect password for '$cleanEmail'. Please verify your password and try again.")
                                return@launch
                            }
                        }
                    }

                    onResult(
                        false,
                        "Account not found or password incorrect. Please tap 'Sign Up' above or below to create your account."
                    )
                } catch (e: Exception) {
                    onResult(false, "Login error: ${e.message}")
                }
            }
        }
    }

    fun logOutFromFirebase() {
        firebaseRepo.logOut()
    }

    // --- Firestore Operations Scoped to UID (with dual Room & Cloud synchronization) ---

    fun syncCloudDataToLocalDb() {
        val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" } ?: return
        viewModelScope.launch {
            cloudSyncMutex.withLock {
                try {
                    val cloudExpenses = firebaseRepo.getExpensesOnce(uid)
                    val cloudMeals = firebaseRepo.getMealsOnce(uid)
                    val db = getActiveDb()

                    // Sync Expenses into local Room DB
                    val localExpenses = db.expenseDao().getAllExpensesList().toMutableList()
                    for (ce in cloudExpenses) {
                        val timestamp = ce.timestamp.toDate().time
                        val exists = localExpenses.any {
                            Math.abs(it.timestamp - timestamp) < 2000 &&
                            it.amount == ce.amount &&
                            it.purpose.equals(ce.category, ignoreCase = true)
                        }
                        if (!exists) {
                            val newExpense = Expense(
                                amount = ce.amount,
                                purpose = ce.category,
                                notes = if (ce.note.isNotBlank() && ce.paymentMethod.isNotBlank()) "${ce.note} • ${ce.paymentMethod}" else ce.note.ifBlank { ce.paymentMethod },
                                timestamp = timestamp
                            )
                            db.expenseDao().insert(newExpense)
                            localExpenses.add(newExpense)
                        }
                    }

                    // Sync Meals into local Room DB
                    val localMeals = db.foodLogDao().getAllFoodLogsList().toMutableList()
                    for (cm in cloudMeals) {
                        val timestamp = cm.timestamp.toDate().time
                        val exists = localMeals.any {
                            Math.abs(it.timestamp - timestamp) < 2000 &&
                            it.name.equals(cm.foodName, ignoreCase = true) &&
                            it.calories == cm.calories.toInt()
                        }
                        if (!exists) {
                            val summary = buildString {
                                if (cm.servingSize.isNotBlank()) append("${cm.servingSize} • ")
                                append("${cm.calories.toInt()} kcal, ${cm.proteinGrams.toInt()}g P")
                                if (cm.carbsGrams != null) append(", ${cm.carbsGrams.toInt()}g C")
                                if (cm.fatGrams != null) append(", ${cm.fatGrams.toInt()}g F")
                            }
                            val newMeal = FoodLog(
                                name = cm.foodName,
                                calories = cm.calories.toInt(),
                                protein = cm.proteinGrams.toInt(),
                                summary = summary,
                                imagePath = cm.imageUrl,
                                timestamp = timestamp
                            )
                            db.foodLogDao().insert(newMeal)
                            localMeals.add(newMeal)
                        }
                    }
                    archivePastMonths()
                } catch (e: Exception) {
                    Log.e("MainViewModel", "syncCloudDataToLocalDb error: ${e.message}", e)
                }
            }
        }
    }

    fun addFirestoreExpense(
        amount: Double,
        category: String,
        note: String,
        paymentMethod: String,
        date: Date = Date(),
        recurringFrequency: String = "NONE",
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val freqUpper = recurringFrequency.trim().uppercase(Locale.getDefault())
            val noteWithRecurring = if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                if (note.isNotBlank()) "$note (${freqUpper.lowercase()} recurring)" else "(${freqUpper.lowercase()} recurring)"
            } else {
                note
            }

            // Always insert locally in Room
            try {
                val activeDb = getActiveDb()
                activeDb.expenseDao().insert(
                    Expense(
                        amount = amount,
                        purpose = category,
                        notes = if (noteWithRecurring.isNotBlank() && paymentMethod.isNotBlank()) "$noteWithRecurring • $paymentMethod" else noteWithRecurring.ifBlank { paymentMethod },
                        timestamp = date.time
                    )
                )

                if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                    val cal = Calendar.getInstance().apply { time = date }
                    val nextDue = calculateNextDue(freqUpper, date.time)
                    activeDb.recurringTemplateDao().insert(
                        RecurringTemplate(
                            type = "EXPENSE",
                            frequency = freqUpper,
                            amount = amount,
                            purposeOrCategory = category,
                            note = note,
                            paymentMethod = paymentMethod,
                            hour = cal.get(Calendar.HOUR_OF_DAY),
                            minute = cal.get(Calendar.MINUTE),
                            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
                            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                            lastLoggedTimestamp = date.time,
                            nextDueTimestamp = nextDue,
                            isActive = true
                        )
                    )
                }

                archivePastMonths()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Local expense insert error: ${e.message}")
            }

            val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
            if (uid != null) {
                val expense = FirestoreExpense(
                    amount = amount,
                    category = category,
                    note = noteWithRecurring,
                    paymentMethod = paymentMethod,
                    timestamp = Timestamp(date)
                )
                val result = firebaseRepo.addExpense(uid, expense)
                result.onSuccess {
                    onComplete?.invoke(true, null)
                }.onFailure { err ->
                    onComplete?.invoke(false, err.message)
                }
            } else {
                onComplete?.invoke(true, null)
            }
        }
    }

    fun deleteFirestoreExpense(expenseId: String) {
        val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
        viewModelScope.launch {
            val localId = expenseId.toIntOrNull()
            val activeDb = getActiveDb()
            if (localId != null) {
                try {
                    activeDb.expenseDao().deleteById(localId)
                } catch (_: Exception) {}
            } else {
                // Find matching local item by Firestore document ID info if available
                val targetExpense = firestoreExpenses.value.find { it.id == expenseId }
                if (targetExpense != null) {
                    try {
                        val localList = activeDb.expenseDao().getAllExpensesList()
                        val targetTime = targetExpense.timestamp.toDate().time
                        val targetAmt = targetExpense.amount
                        val match = localList.find {
                            kotlin.math.abs(it.timestamp - targetTime) < 3000L &&
                            it.amount == targetAmt
                        }
                        if (match != null) {
                            activeDb.expenseDao().delete(match)
                        }
                    } catch (_: Exception) {}
                }
            }

            if (uid != null) {
                firebaseRepo.deleteExpense(uid, expenseId)
            }
            archivePastMonths()
        }
    }

    fun addFirestoreMeal(
        foodName: String,
        mealType: String,
        calories: Double,
        proteinGrams: Double,
        carbsGrams: Double?,
        fatGrams: Double?,
        servingSize: String,
        source: String = "manual",
        date: Date = Date(),
        imageBitmap: Bitmap? = null,
        recurringFrequency: String = "NONE",
        onComplete: ((Boolean, String?) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val freqUpper = recurringFrequency.trim().uppercase(Locale.getDefault())

            // Always insert locally into Room
            try {
                val activeDb = getActiveDb()
                val summary = buildString {
                    if (servingSize.isNotBlank()) append("$servingSize • ")
                    append("${calories.toInt()} kcal, ${proteinGrams.toInt()}g P")
                    if (carbsGrams != null) append(", ${carbsGrams.toInt()}g C")
                    if (fatGrams != null) append(", ${fatGrams.toInt()}g F")
                    if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                        append(" (${freqUpper.lowercase()} recurring)")
                    }
                }
                var localImagePath: String? = null
                if (imageBitmap != null) {
                    try {
                        val baos = ByteArrayOutputStream()
                        val scaled = if (imageBitmap.width > 500 || imageBitmap.height > 500) {
                            val maxDim = maxOf(imageBitmap.width, imageBitmap.height)
                            val scale = 500f / maxDim
                            Bitmap.createScaledBitmap(imageBitmap, (imageBitmap.width * scale).toInt(), (imageBitmap.height * scale).toInt(), true)
                        } else {
                            imageBitmap
                        }
                        scaled.compress(Bitmap.CompressFormat.JPEG, 75, baos)
                        val base64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                        localImagePath = "data:image/jpeg;base64,$base64"
                    } catch (_: Exception) {}
                }
                activeDb.foodLogDao().insert(
                    FoodLog(
                        name = foodName,
                        calories = calories.toInt(),
                        protein = proteinGrams.toInt(),
                        summary = summary,
                        imagePath = localImagePath,
                        timestamp = date.time
                    )
                )

                if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) {
                    val cal = Calendar.getInstance().apply { time = date }
                    val nextDue = calculateNextDue(freqUpper, date.time)
                    activeDb.recurringTemplateDao().insert(
                        RecurringTemplate(
                            type = "FOOD",
                            frequency = freqUpper,
                            foodName = foodName,
                            calories = calories.toInt(),
                            protein = proteinGrams.toInt(),
                            summary = summary,
                            mealType = mealType,
                            hour = cal.get(Calendar.HOUR_OF_DAY),
                            minute = cal.get(Calendar.MINUTE),
                            dayOfWeek = cal.get(Calendar.DAY_OF_WEEK),
                            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                            lastLoggedTimestamp = date.time,
                            nextDueTimestamp = nextDue,
                            isActive = true
                        )
                    )
                }

                archivePastMonths()
            } catch (e: Exception) {
                Log.e("MainViewModel", "Local meal insert error: ${e.message}")
            }

            val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
            if (uid != null) {
                val meal = FirestoreMeal(
                    foodName = foodName,
                    mealType = mealType,
                    calories = calories,
                    proteinGrams = proteinGrams,
                    carbsGrams = carbsGrams,
                    fatGrams = fatGrams,
                    servingSize = servingSize,
                    source = if (freqUpper in listOf("DAILY", "WEEKLY", "MONTHLY")) "recurring_${freqUpper.lowercase()}" else source,
                    timestamp = Timestamp(date)
                )
                val result = firebaseRepo.addMeal(uid, meal, imageBitmap)
                result.onSuccess {
                    onComplete?.invoke(true, null)
                }.onFailure { err ->
                    onComplete?.invoke(false, err.message)
                }
            } else {
                onComplete?.invoke(true, null)
            }
        }
    }

    fun deleteFirestoreMeal(mealId: String) {
        val uid = firebaseRepo.currentUid ?: _currentAccount.value?.let { "user_${it.username.lowercase()}" }
        viewModelScope.launch {
            val localId = mealId.toIntOrNull()
            val activeDb = getActiveDb()
            if (localId != null) {
                try {
                    activeDb.foodLogDao().deleteById(localId)
                } catch (_: Exception) {}
            } else {
                val targetMeal = firestoreMeals.value.find { it.id == mealId }
                if (targetMeal != null) {
                    try {
                        val localList = activeDb.foodLogDao().getAllFoodLogsList()
                        val targetTime = targetMeal.timestamp.toDate().time
                        val targetName = targetMeal.foodName
                        val match = localList.find {
                            kotlin.math.abs(it.timestamp - targetTime) < 3000L &&
                            it.name.equals(targetName, ignoreCase = true)
                        }
                        if (match != null) {
                            activeDb.foodLogDao().delete(match)
                        }
                    } catch (_: Exception) {}
                }
            }

            if (uid != null) {
                firebaseRepo.deleteMeal(uid, mealId)
            }
            archivePastMonths()
        }
    }

    fun clearLastAnalysisResult() {
        _lastAnalysisResult.value = null
        _analysisError.value = null
    }

    // --- Archive Automatic Check ---
    private suspend fun archivePastMonths() = archiveMutex.withLock {
        val activeDb = getActiveDb()
        val allExp = activeDb.expenseDao().getAllExpenses().first()
        val allFood = activeDb.foodLogDao().getAllFoodLogs().first()
        val currentSettings = activeDb.settingsDao().getSettingsOnce() ?: AppSettings()
        val maintenance = currentSettings.calorieMaintenance

        val currentYearMonth = getYearMonthString(System.currentTimeMillis())

        // Find all unique year-months present in the data
        val expenseMonths = allExp.map { getYearMonthString(it.timestamp) }
        val foodMonths = allFood.map { getYearMonthString(it.timestamp) }
        val allDataMonths = (expenseMonths + foodMonths).distinct()

        // Filter out the current month (only archive completed past months)
        val pastMonths = allDataMonths.filter { it < currentYearMonth }

        val archivedRecords = activeDb.archiveLogDao().getAllArchiveLogs().first()
        val archivedYearMonths = archivedRecords.map { it.yearMonth }

        for (ym in pastMonths) {
            // If already archived, skip
            if (archivedYearMonths.contains(ym)) continue

            // Otherwise, calculate totals for this month
            val monthExpSum = allExp.filter { getYearMonthString(it.timestamp) == ym }.sumOf { it.amount }
            val monthFood = allFood.filter { getYearMonthString(it.timestamp) == ym }
            val totalCalIntake = monthFood.sumOf { it.calories }

            // Calculate average daily intake
            val daysInMonth = getDaysInMonthForYearMonth(ym)
            val avgIntake = if (daysInMonth > 0) totalCalIntake.toDouble() / daysInMonth else 0.0

            val label = getMonthLabel(ym)
            val archive = ArchiveLog(
                monthLabel = label,
                yearMonth = ym,
                totalExpense = monthExpSum,
                calorieMaintenance = maintenance,
                totalCalorieIntake = totalCalIntake,
                avgDailyCalorieIntake = avgIntake,
                timestamp = getTimestampForYearMonth(ym)
            )

            activeDb.archiveLogDao().insert(archive)
        }
    }

    // --- Utility Functions for Date Manipulation ---

    fun getYearMonthString(timestamp: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
        return sdf.format(Date(timestamp))
    }

    fun isSameDay(t1: Long, t2: Long): Boolean {
        val sdf = SimpleDateFormat("yyyyMMdd", Locale.getDefault())
        return sdf.format(Date(t1)) == sdf.format(Date(t2))
    }

    fun isYesterday(timestamp: Long): Boolean {
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterdaySdf = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(cal.time)
        val testSdf = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(timestamp))
        return yesterdaySdf == testSdf
    }

    fun isCurrentWeek(timestamp: Long): Boolean {
        val calNow = Calendar.getInstance()
        val calTest = Calendar.getInstance()
        calTest.timeInMillis = timestamp
        return calNow.get(Calendar.YEAR) == calTest.get(Calendar.YEAR) &&
                calNow.get(Calendar.WEEK_OF_YEAR) == calTest.get(Calendar.WEEK_OF_YEAR)
    }

    fun isCurrentMonth(timestamp: Long): Boolean {
        return getYearMonthString(timestamp) == getYearMonthString(System.currentTimeMillis())
    }

    private fun getDaysInMonthForYearMonth(yearMonth: String): Int {
        try {
            val parts = yearMonth.split("-")
            if (parts.size == 2) {
                val year = parts[0].toInt()
                val month = parts[1].toInt() - 1 // Calendar months are 0-based
                val cal = Calendar.getInstance()
                cal.set(Calendar.YEAR, year)
                cal.set(Calendar.MONTH, month)
                return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
            }
        } catch (e: Exception) {
            // Fallback
        }
        return 30
    }

    private fun getTimestampForYearMonth(yearMonth: String): Long {
        try {
            val sdf = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val date = sdf.parse(yearMonth)
            if (date != null) return date.time
        } catch (e: Exception) {
            // Fallback
        }
        return System.currentTimeMillis()
    }

    fun getMonthLabel(yearMonth: String): String {
        try {
            val sdfIn = SimpleDateFormat("yyyy-MM", Locale.getDefault())
            val sdfOut = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
            val date = sdfIn.parse(yearMonth)
            if (date != null) {
                return sdfOut.format(date)
            }
        } catch (e: Exception) {
            // Fallback
        }
        return yearMonth
    }
}
