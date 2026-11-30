package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.example.ui.ThinkingAiBotIcon
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.LiveCoinCameraScreen
import coil.compose.AsyncImage
import com.example.data.*
import com.example.ui.AccountManagementDialog
import com.example.ui.AccountTopBarChip
import com.example.ui.AddExpenseDialog
import com.example.ui.AddMealDialog
import com.example.ui.AssistantScreen
import com.example.ui.AuthDialog
import com.example.ui.AuthScreen
import com.example.ui.CategoryColorHelper
import com.example.ui.GuestNoticeBanner
import com.example.ui.HistoryScreen as FirestoreHistoryScreen
import com.example.ui.HomeDashboardScreen
import com.example.ui.MainViewModel
import com.example.ui.TrashTalkWarningDialog
import com.example.ui.TRASH_TALK_PRESET_MESSAGES
import com.example.ui.theme.MyApplicationTheme
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

enum class Tab {
    Home, History, Assistant, Settings, Wealth, Health, Calculator
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                MainScreen()
            }
        }
    }
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
    ExperimentalFoundationApi::class
)
@Composable
fun MainScreen(viewModel: MainViewModel = viewModel()) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    // Firebase state
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()
    val firestoreExpenses by viewModel.firestoreExpenses.collectAsStateWithLifecycle()
    val firestoreMeals by viewModel.firestoreMeals.collectAsStateWithLifecycle()

    // Account and Database Linking States
    val currentAccount by viewModel.currentAccount.collectAsStateWithLifecycle()
    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()

    var showAddFirestoreExpenseDialog by remember { mutableStateOf(false) }
    var showAddFirestoreMealDialog by remember { mutableStateOf(false) }
    var addMealInitialTab by remember { mutableIntStateOf(0) } // 0 = Manual, 1 = Photo

    // Track selected tab (Defaults to Wealth Dashboard)
    var currentTab by remember { mutableStateOf(Tab.Wealth) }
    var isGuestMode by remember { mutableStateOf(false) }

    // Gated Auth: If not logged into Firebase, not logged into local account, and not in Guest mode, present AuthScreen
    if (firebaseUser == null && currentAccount == null && !isGuestMode) {
        AuthScreen(
            onSignInSuccess = {
                currentTab = Tab.Wealth
            },
            onContinueAsGuest = {
                isGuestMode = true
                currentTab = Tab.Wealth
            },
            viewModel = viewModel
        )
        return
    }

    // Collect Room database tables as dynamic states
    val expenses by viewModel.expenses.collectAsStateWithLifecycle()
    val purposes by viewModel.purposes.collectAsStateWithLifecycle()
    val foodLogs by viewModel.foodLogs.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val archiveLogs by viewModel.archiveLogs.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.processRecurringLogs()
        com.example.receiver.BackgroundScheduler.scheduleRecurringChecks(context)
    }

    // Hardware back press handling for drawer and custom tabs
    BackHandler(enabled = drawerState.isOpen) {
        coroutineScope.launch { drawerState.close() }
    }
    BackHandler(enabled = !drawerState.isOpen && currentTab == Tab.Calculator) {
        currentTab = Tab.Health
    }
    BackHandler(enabled = !drawerState.isOpen && currentTab != Tab.Home && currentTab != Tab.Calculator) {
        currentTab = Tab.Home
    }

    // Active displayed expenses & meals (Firestore for authenticated user, local Room for guest/offline)
    val displayedExpenses = remember(firebaseUser, firestoreExpenses, expenses) {
        if (firebaseUser != null) {
            firestoreExpenses
        } else {
            expenses.map { exp ->
                FirestoreExpense(
                    id = exp.id.toString(),
                    amount = exp.amount,
                    category = exp.purpose,
                    note = exp.notes,
                    paymentMethod = "cash",
                    timestamp = Timestamp(Date(exp.timestamp))
                )
            }
        }
    }

    val displayedMeals = remember(firebaseUser, firestoreMeals, foodLogs) {
        if (firebaseUser != null) {
            firestoreMeals
        } else {
            foodLogs.map { log ->
                FirestoreMeal(
                    id = log.id.toString(),
                    foodName = log.name,
                    mealType = "meal",
                    calories = log.calories.toDouble(),
                    proteinGrams = log.protein.toDouble(),
                    carbsGrams = null,
                    fatGrams = null,
                    servingSize = log.summary,
                    imageUrl = log.imagePath,
                    source = "manual",
                    timestamp = Timestamp(Date(log.timestamp))
                )
            }
        }
    }

    // Modals visibility states
    var showAddExpenseDialog by remember { mutableStateOf(false) }
    var showAddPurposeDialog by remember { mutableStateOf(false) }

    // Active edit states
    var expenseToEdit by remember { mutableStateOf<Expense?>(null) }
    var foodToEdit by remember { mutableStateOf<FoodLog?>(null) }

    // Account and Database Linking States
    var showAuthDialog by remember { mutableStateOf(false) }
    var authInitialTab by remember { mutableIntStateOf(0) } // 0: Create Account, 1: Sign In
    var showAccountManagementDialog by remember { mutableStateOf(false) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.width(300.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .padding(vertical = 28.dp, horizontal = 24.dp)
                ) {
                    Column {
                        Image(
                            painter = painterResource(id = R.drawable.img_app_logo_1789979849363),
                            contentDescription = "App Logo",
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Health & Wealth",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Smart Financial & Wellness Tracker",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                // Account profile card inside Drawer
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clickable {
                            coroutineScope.launch { drawerState.close() }
                            if (currentAccount != null) {
                                showAccountManagementDialog = true
                            } else {
                                authInitialTab = 0
                                showAuthDialog = true
                            }
                        },
                    shape = RoundedCornerShape(16.dp),
                    color = if (currentAccount != null)
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    else
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f),
                    border = BorderStroke(
                        1.dp,
                        if (currentAccount != null) MaterialTheme.colorScheme.outlineVariant else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (currentAccount != null)
                                        MaterialTheme.colorScheme.primary
                                    else
                                        MaterialTheme.colorScheme.outline
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = currentAccount?.displayName?.take(1)?.uppercase() ?: "G",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.surface
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (currentAccount != null) "@${currentAccount?.displayName}" else "Guest Mode",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (currentAccount != null) "🟢 DB Linked" else "⚠️ Tap to Link DB",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (currentAccount != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                        Icon(
                            imageVector = Icons.Default.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                NavigationDrawerItem(
                    label = { Text("Account & Database") },
                    selected = false,
                    onClick = {
                        coroutineScope.launch { drawerState.close() }
                        if (currentAccount != null) {
                            showAccountManagementDialog = true
                        } else {
                            authInitialTab = 0
                            showAuthDialog = true
                        }
                    },
                    icon = { Icon(Icons.Default.ManageAccounts, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Wealth Dashboard") },
                    selected = currentTab == Tab.Wealth,
                    onClick = {
                        currentTab = Tab.Wealth
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.Payments, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Health Ecosystem") },
                    selected = currentTab == Tab.Health,
                    onClick = {
                        currentTab = Tab.Health
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.MonitorHeart, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("History (Firestore)") },
                    selected = currentTab == Tab.History,
                    onClick = {
                        currentTab = Tab.History
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Dona (AI Assistant)") },
                    selected = currentTab == Tab.Assistant,
                    onClick = {
                        currentTab = Tab.Assistant
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("Calorie Calculator") },
                    selected = currentTab == Tab.Calculator,
                    onClick = {
                        currentTab = Tab.Calculator
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.Calculate, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )
                NavigationDrawerItem(
                    label = { Text("App Settings") },
                    selected = currentTab == Tab.Settings,
                    onClick = {
                        currentTab = Tab.Settings
                        coroutineScope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 12.dp)
                )

                if (firebaseUser != null) {
                    Spacer(modifier = Modifier.weight(1f))
                    NavigationDrawerItem(
                        label = { Text("Log Out (${firebaseUser?.email})", color = MaterialTheme.colorScheme.error) },
                        selected = false,
                        onClick = {
                            coroutineScope.launch { drawerState.close() }
                            isGuestMode = false
                            viewModel.logOutFromFirebase()
                            Toast.makeText(context, "Logged out of Firebase.", Toast.LENGTH_SHORT).show()
                        },
                        icon = { Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                } else if (isGuestMode) {
                    Spacer(modifier = Modifier.weight(1f))
                    NavigationDrawerItem(
                        label = { Text("Sign In with Firebase", color = MaterialTheme.colorScheme.primary) },
                        selected = false,
                        onClick = {
                            coroutineScope.launch { drawerState.close() }
                            isGuestMode = false
                        },
                        icon = { Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .height(46.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { coroutineScope.launch { drawerState.open() } },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Default.Menu,
                                contentDescription = "Menu Drawer",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_app_logo_1789979849363),
                                contentDescription = "Health & Wealth Logo",
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Health & Wealth",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                        IconButton(
                            onClick = { currentTab = Tab.Calculator },
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("top_calculator_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Calculate,
                                contentDescription = "Calorie Calculator",
                                tint = if (currentTab == Tab.Calculator) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { currentTab = Tab.Settings },
                            modifier = Modifier
                                .size(38.dp)
                                .testTag("top_settings_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "App Settings",
                                tint = if (currentTab == Tab.Settings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            },
            bottomBar = {
                if (!WindowInsets.isImeVisible) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        tonalElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(52.dp),
                            horizontalArrangement = Arrangement.SpaceAround,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Lower Left Corner: Wealth Dashboard
                            CompactNavItem(
                                selected = currentTab == Tab.Wealth,
                                onClick = { currentTab = Tab.Wealth },
                                icon = Icons.Default.Payments,
                                label = "Wealth",
                                contentDescription = "Wealth Dashboard Tab",
                                testTag = "nav_wealth_tab",
                                modifier = Modifier.weight(1f)
                            )
                            // History Tab
                            CompactNavItem(
                                selected = currentTab == Tab.History,
                                onClick = { currentTab = Tab.History },
                                icon = Icons.Default.History,
                                label = "History",
                                contentDescription = "History Tab",
                                testTag = "nav_history_tab",
                                modifier = Modifier.weight(1f)
                            )
                            // Dona AI Tab
                            CompactNavItem(
                                selected = currentTab == Tab.Assistant,
                                onClick = { currentTab = Tab.Assistant },
                                icon = Icons.Default.AutoAwesome,
                                label = "Dona",
                                contentDescription = "Dona AI Tab",
                                testTag = "nav_assistant_tab",
                                modifier = Modifier.weight(1f)
                            )
                            // Lower Right Corner: Health Ecosystem
                            CompactNavItem(
                                selected = currentTab == Tab.Health,
                                onClick = { currentTab = Tab.Health },
                                icon = Icons.Default.MonitorHeart,
                                label = "Health",
                                contentDescription = "Health Ecosystem Tab",
                                testTag = "nav_health_tab",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (currentTab) {
                    Tab.Home -> HomeDashboardScreen(
                        expenses = displayedExpenses,
                        meals = displayedMeals,
                        userEmail = firebaseUser?.email,
                        calorieTarget = settings.calorieMaintenance,
                        proteinTarget = settings.proteinTarget,
                        onAddExpenseClick = { showAddFirestoreExpenseDialog = true },
                        onAddMealManualClick = {
                            addMealInitialTab = 0
                            showAddFirestoreMealDialog = true
                        },
                        onAddMealPhotoClick = {
                            addMealInitialTab = 1
                            showAddFirestoreMealDialog = true
                        },
                        onNavigateToHistory = { currentTab = Tab.History }
                    )
                    Tab.History -> FirestoreHistoryScreen(
                        expenses = displayedExpenses,
                        meals = displayedMeals,
                        categories = (purposes.map { it.name } + displayedExpenses.map { it.category }).filter { it.isNotBlank() }.distinct().ifEmpty { FIXED_EXPENSE_CATEGORIES },
                        onDeleteExpense = { id -> viewModel.deleteFirestoreExpense(id) },
                        onDeleteMeal = { id -> viewModel.deleteFirestoreMeal(id) },
                        onAddExpenseClick = { showAddFirestoreExpenseDialog = true },
                        onAddMealClick = {
                            addMealInitialTab = 0
                            showAddFirestoreMealDialog = true
                        }
                    )
                    Tab.Assistant -> {
                        val assistantExpenses = remember(displayedExpenses) {
                            displayedExpenses.map { de ->
                                Expense(
                                    id = de.id.hashCode(),
                                    amount = de.amount,
                                    purpose = de.category,
                                    notes = de.note,
                                    timestamp = de.timestamp.toDate().time
                                )
                            }
                        }
                        val assistantMeals = remember(displayedMeals) {
                            displayedMeals.map { dm ->
                                FoodLog(
                                    id = dm.id.hashCode(),
                                    name = dm.foodName,
                                    calories = dm.calories.toInt(),
                                    protein = dm.proteinGrams.toInt(),
                                    summary = dm.servingSize,
                                    imagePath = dm.imageUrl,
                                    timestamp = dm.timestamp.toDate().time
                                )
                            }
                        }
                        AssistantScreen(
                            expenses = assistantExpenses,
                            foodLogs = assistantMeals,
                            settings = settings,
                            viewModel = viewModel,
                            onNavigateToSettings = { currentTab = Tab.Settings }
                        )
                    }
                    Tab.Wealth -> WealthScreen(
                        expenses = expenses,
                        purposes = purposes,
                        viewModel = viewModel,
                        onAddExpenseClick = { showAddFirestoreExpenseDialog = true },
                        onAddPurposeClick = { showAddPurposeDialog = true },
                        onExpenseClick = { expenseToEdit = it },
                        onHistoryLinkClick = { currentTab = Tab.History },
                        currentAccount = currentAccount,
                        onOpenAuthClick = {
                            authInitialTab = 0
                            showAuthDialog = true
                        },
                        onNavigateToHealth = { currentTab = Tab.Health }
                    )
                    Tab.Health -> HealthScreen(
                        foodLogs = foodLogs,
                        settings = settings,
                        viewModel = viewModel,
                        onFoodClick = { foodToEdit = it },
                        onHistoryLinkClick = { currentTab = Tab.History },
                        currentAccount = currentAccount,
                        onOpenAuthClick = {
                            authInitialTab = 0
                            showAuthDialog = true
                        },
                        onNavigateToWealth = { currentTab = Tab.Wealth }
                    )
                    Tab.Settings -> SettingsScreen(
                        settings = settings,
                        viewModel = viewModel,
                        firebaseUser = firebaseUser,
                        onFirebaseLogout = {
                            isGuestMode = false
                            viewModel.logOutFromFirebase()
                            Toast.makeText(context, "Logged out of Firebase account.", Toast.LENGTH_SHORT).show()
                        },
                        currentAccount = currentAccount,
                        allAccounts = allAccounts,
                        onOpenAuthClick = { tab ->
                            authInitialTab = tab
                            showAuthDialog = true
                        },
                        onManageAccountClick = {
                            showAccountManagementDialog = true
                        }
                    )
                    Tab.Calculator -> CalorieCalculatorScreen(
                        viewModel = viewModel,
                        onBack = { currentTab = Tab.Health }
                    )
                }
            }
        }
    }

    // Add Firestore Expense Dialog
    if (showAddFirestoreExpenseDialog) {
        val currentCategoryChoices = purposes.map { it.name }.ifEmpty { FIXED_EXPENSE_CATEGORIES }
        AddExpenseDialog(
            categories = currentCategoryChoices,
            onAddCategory = { newCategory ->
                viewModel.addPurpose(newCategory)
            },
            onDeleteCategory = { categoryToDelete ->
                viewModel.deleteCategoryByName(categoryToDelete)
            },
            onDismiss = { showAddFirestoreExpenseDialog = false },
            onSave = { amount, category, note, paymentMethod, date, recurringFrequency ->
                viewModel.addFirestoreExpense(
                    amount = amount,
                    category = category,
                    note = note,
                    paymentMethod = paymentMethod,
                    date = date,
                    recurringFrequency = recurringFrequency
                ) { success, err ->
                    if (success) {
                        Toast.makeText(context, "Expense saved to Firestore!", Toast.LENGTH_SHORT).show()
                        showAddFirestoreExpenseDialog = false
                    } else {
                        Toast.makeText(context, err ?: "Failed to save expense.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    // Add Firestore Meal Dialog (Manual entry or AI Photo analysis)
    if (showAddFirestoreMealDialog) {
        AddMealDialog(
            initialTab = addMealInitialTab,
            onDismiss = { showAddFirestoreMealDialog = false },
            viewModel = viewModel,
            onSave = { foodName, mealType, calories, protein, carbs, fat, servingSize, source, date, bitmap, recurringFrequency ->
                viewModel.addFirestoreMeal(
                    foodName = foodName,
                    mealType = mealType,
                    calories = calories,
                    proteinGrams = protein,
                    carbsGrams = carbs,
                    fatGrams = fat,
                    servingSize = servingSize,
                    source = source,
                    date = date,
                    imageBitmap = bitmap,
                    recurringFrequency = recurringFrequency
                ) { success, err ->
                    if (success) {
                        Toast.makeText(context, "Meal saved to Firestore!", Toast.LENGTH_SHORT).show()
                        showAddFirestoreMealDialog = false
                    } else {
                        Toast.makeText(context, err ?: "Failed to save meal.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    // Add Expense Dialog
    if (showAddExpenseDialog) {
        ExpenseDialog(
            purposes = purposes,
            onDismiss = { showAddExpenseDialog = false },
            onConfirm = { amount, purpose, notes ->
                viewModel.addExpense(amount, purpose, notes)
                showAddExpenseDialog = false
                Toast.makeText(context, "Expense of ₱$amount logged!", Toast.LENGTH_SHORT).show()
            },
            onAddPurpose = { showAddPurposeDialog = true }
        )
    }

    // Add Purpose Dialog
    if (showAddPurposeDialog) {
        AddPurposeDialog(
            onDismiss = { showAddPurposeDialog = false },
            onConfirm = { name, color ->
                viewModel.addPurpose(name, color)
                showAddPurposeDialog = false
                Toast.makeText(context, "Custom purpose '$name' added!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Edit/Delete Expense Dialog
    expenseToEdit?.let { expense ->
        ExpenseDialog(
            purposes = purposes,
            expense = expense,
            onDismiss = { expenseToEdit = null },
            onConfirm = { amount, purpose, notes ->
                viewModel.updateExpense(expense.copy(amount = amount, purpose = purpose, notes = notes))
                expenseToEdit = null
                Toast.makeText(context, "Expense updated!", Toast.LENGTH_SHORT).show()
            },
            onDelete = {
                viewModel.deleteExpense(expense)
                expenseToEdit = null
                Toast.makeText(context, "Expense removed!", Toast.LENGTH_SHORT).show()
            },
            onAddPurpose = { showAddPurposeDialog = true }
        )
    }

    // Edit/Delete Food Log Dialog
    foodToEdit?.let { food ->
        FoodEditDialog(
            foodLog = food,
            onDismiss = { foodToEdit = null },
            onConfirm = { name, calories, protein, summary ->
                viewModel.updateFoodLog(food.copy(name = name, calories = calories, protein = protein, summary = summary))
                foodToEdit = null
                Toast.makeText(context, "Food item updated!", Toast.LENGTH_SHORT).show()
            },
            onDelete = {
                viewModel.deleteFoodLog(food)
                foodToEdit = null
                Toast.makeText(context, "Food item removed!", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Account Authentication Dialog (Create Account / Sign In)
    if (showAuthDialog) {
        AuthDialog(
            initialTab = authInitialTab,
            allAccounts = allAccounts,
            onDismiss = { showAuthDialog = false },
            onCreateAccount = { username, password, copyData, onResult ->
                viewModel.createAccount(username, password, copyData) { success, msg ->
                    onResult(success, msg)
                    if (success) {
                        Toast.makeText(context, "Account @$username created & database linked!", Toast.LENGTH_LONG).show()
                    }
                }
            },
            onLogin = { username, password, onResult ->
                viewModel.login(username, password) { success, msg ->
                    onResult(success, msg)
                    if (success) {
                        Toast.makeText(context, "Welcome back, @$username! Database loaded.", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            allowGuestDismiss = true
        )
    }

    // Account Management Dialog (Profile, Switch User, Logout)
    if (showAccountManagementDialog) {
        AccountManagementDialog(
            currentAccount = currentAccount,
            allAccounts = allAccounts,
            onDismiss = { showAccountManagementDialog = false },
            onOpenAuthDialog = { tab ->
                authInitialTab = tab
                showAccountManagementDialog = false
                showAuthDialog = true
            },
            onSwitchAccountWithPassword = { targetAcc, password, onResult ->
                viewModel.switchAccount(targetAcc, password) { success, msg ->
                    onResult(success, msg)
                    if (success) {
                        Toast.makeText(context, "Switched to @${targetAcc.displayName}", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onLogout = {
                viewModel.logout()
                Toast.makeText(context, "Logged out. Switched to guest mode.", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

// ==========================================
// WEALTH SCREEN
// ==========================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WealthScreen(
    expenses: List<Expense>,
    purposes: List<Purpose>,
    viewModel: MainViewModel,
    onAddExpenseClick: () -> Unit,
    onAddPurposeClick: () -> Unit,
    onExpenseClick: (Expense) -> Unit,
    onHistoryLinkClick: () -> Unit,
    currentAccount: UserAccount? = null,
    onOpenAuthClick: () -> Unit = {},
    onNavigateToHealth: () -> Unit = {}
) {
    // Filter to current month's expenses
    val currentMonthExpenses = expenses.filter { viewModel.isCurrentMonth(it.timestamp) }
    
    // Toggle between percentage view and number view
    var isPercentageView by rememberSaveable { mutableStateOf(false) }

    // Calculate days remaining in the month
    val calendar = Calendar.getInstance()
    val totalDays = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
    val currentDay = calendar.get(Calendar.DAY_OF_MONTH)
    val daysRemaining = totalDays - currentDay

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        // Toggle/Segment control (Visual matching)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    Button(
                        onClick = { },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("wealth_toggle_btn"),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Text("Wealth", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onNavigateToHealth() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Health",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Circular Donut Graph container
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Monthly Spending",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        FilledTonalButton(
                            onClick = { isPercentageView = !isPercentageView },
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("wealth_view_mode_btn")
                        ) {
                            Icon(
                                imageVector = if (isPercentageView) Icons.Default.Percent else Icons.Default.AttachMoney,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (isPercentageView) "Percentage View" else "Number View",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    DonutChart(
                        expenses = currentMonthExpenses,
                        purposes = purposes,
                        modifier = Modifier
                            .size(200.dp)
                            .padding(8.dp)
                    )

                    Spacer(modifier = Modifier.height(24.dp))

                    // Legends listing
                    val grouped = currentMonthExpenses.groupBy { it.purpose }
                    val total = currentMonthExpenses.sumOf { it.amount }
                    val allCategoryNames = (purposes.map { it.name } + grouped.keys).distinct()

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        maxItemsInEachRow = 3
                    ) {
                        allCategoryNames.forEach { categoryName ->
                            val purposeTotal = grouped[categoryName]?.sumOf { it.amount } ?: 0.0
                            val pct = if (total > 0) (purposeTotal / total) * 100 else 0.0
                            val color = CategoryColorHelper.getColor(categoryName, allCategoryNames)

                            val legendValue = if (isPercentageView) {
                                "${String.format(Locale.getDefault(), "%.0f", pct)}%"
                            } else {
                                String.format(Locale.getDefault(), "₱%,.0f", purposeTotal)
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "$categoryName ($legendValue)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Action Card (Totals reset)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(
                            text = "Totals reset in $daysRemaining days",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable { onHistoryLinkClick() }
                                .padding(vertical = 4.dp)
                        ) {
                            Text(
                                "Last Month's Log",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    FloatingActionButton(
                        onClick = onAddExpenseClick,
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        shape = CircleShape,
                        modifier = Modifier.testTag("add_expense_btn")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add Expense")
                    }
                }
            }
        }

        // Recent logged expenses of this month header
        if (currentMonthExpenses.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "This Month's Details",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    FilledTonalButton(
                        onClick = { isPercentageView = !isPercentageView },
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("wealth_details_view_mode_btn")
                    ) {
                        Icon(
                            imageVector = if (isPercentageView) Icons.Default.Percent else Icons.Default.AttachMoney,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (isPercentageView) "Percentage View" else "Number View",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            val totalMonthAmount = currentMonthExpenses.sumOf { it.amount }

            items(currentMonthExpenses) { expense ->
                val color = CategoryColorHelper.getColor(expense.purpose, purposes.map { it.name })
                val pct = if (totalMonthAmount > 0) (expense.amount / totalMonthAmount) * 100.0 else 0.0
                val rightSideText = if (isPercentageView) {
                    if (pct % 1.0 == 0.0) {
                        String.format(Locale.getDefault(), "%.0f%%", pct)
                    } else {
                        String.format(Locale.getDefault(), "%.1f%%", pct)
                    }
                } else {
                    String.format(Locale.getDefault(), "₱%,.2f", expense.amount)
                }

                Card(
                    onClick = { onExpenseClick(expense) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(color)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = expense.purpose,
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                if (expense.notes.isNotEmpty()) {
                                    Text(
                                        text = expense.notes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Text(
                            text = rightSideText,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DonutChart(
    expenses: List<Expense>,
    purposes: List<Purpose>,
    modifier: Modifier = Modifier
) {
    val groupedExpenses = expenses.groupBy { it.purpose }
    val total = expenses.sumOf { it.amount }
    val allCategoryNames = (purposes.map { it.name } + groupedExpenses.keys).distinct()

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 14.dp.toPx()
            val diameter = size.minDimension - strokeWidth
            val rect = Rect(
                offset = Offset((size.width - diameter) / 2, (size.height - diameter) / 2),
                size = Size(diameter, diameter)
            )

            if (total == 0.0) {
                // Placeholder empty ring
                drawArc(
                    color = Color(0xFFE2E8F0),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    style = Stroke(width = strokeWidth)
                )
            } else {
                var startAngle = -90f
                groupedExpenses.forEach { (purpose, items) ->
                    val purposeTotal = items.sumOf { it.amount }
                    val sweepAngle = ((purposeTotal / total) * 360f).toFloat()
                    val color = CategoryColorHelper.getColor(purpose, allCategoryNames)

                    drawArc(
                        color = color,
                        startAngle = startAngle,
                        sweepAngle = sweepAngle,
                        useCenter = false,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                    startAngle += sweepAngle
                }
            }
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Total Spent",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 2.sp
            )
            Text(
                text = String.format("₱%,.0f", total),
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(top = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CalendarMonth,
                    contentDescription = "Month",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "This Month",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

// ==========================================
// HEALTH SCREEN
// ==========================================

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun HealthScreen(
    foodLogs: List<FoodLog>,
    settings: AppSettings,
    viewModel: MainViewModel,
    onFoodClick: (FoodLog) -> Unit,
    onHistoryLinkClick: () -> Unit,
    currentAccount: UserAccount? = null,
    onOpenAuthClick: () -> Unit = {},
    onNavigateToWealth: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isAnalyzing by viewModel.isAnalyzing.collectAsStateWithLifecycle()
    val analysisError by viewModel.analysisError.collectAsStateWithLifecycle()
    val lastResult by viewModel.lastAnalysisResult.collectAsStateWithLifecycle()

    val lazyListState = rememberLazyListState()
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val isImeVisible = WindowInsets.isImeVisible
    var isFoodInputFocused by remember { mutableStateOf(false) }

    LaunchedEffect(isImeVisible, isFoodInputFocused) {
        if (isImeVisible && isFoodInputFocused) {
            kotlinx.coroutines.delay(120)
            bringIntoViewRequester.bringIntoView()
            lazyListState.animateScrollToItem(2)
        }
    }

    var foodInput by remember { mutableStateOf("") }
    val maintenance = settings.calorieMaintenance

    val today = System.currentTimeMillis()
    val calendar = Calendar.getInstance()

    // Yesterday intake
    calendar.timeInMillis = today
    calendar.add(Calendar.DAY_OF_YEAR, -1)
    val yesterdayTime = calendar.timeInMillis
    val yesterdayLogs = foodLogs.filter { viewModel.isSameDay(it.timestamp, yesterdayTime) }
    val yesterdayIntake = yesterdayLogs.sumOf { it.calories }
    val yesterdayRemaining = maintenance - yesterdayIntake

    // Today intake
    val todayLogs = foodLogs.filter { viewModel.isSameDay(it.timestamp, today) }
    val todayIntake = todayLogs.sumOf { it.calories }
    val todayRemaining = maintenance - todayIntake

    // This week logs
    val thisWeekLogs = foodLogs.filter { viewModel.isCurrentWeek(it.timestamp) }
    val thisWeekDays = thisWeekLogs.groupBy { SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date(it.timestamp)) }
    val avgDailyIntake = if (thisWeekDays.isNotEmpty()) thisWeekLogs.sumOf { it.calories }.toDouble() / thisWeekDays.size else 0.0
    val avgDailyRemaining = maintenance - avgDailyIntake

    // Last month logs
    calendar.timeInMillis = today
    calendar.add(Calendar.MONTH, -1)
    val lastMonthYm = viewModel.getYearMonthString(calendar.timeInMillis)
    val lastMonthLogs = foodLogs.filter { viewModel.getYearMonthString(it.timestamp) == lastMonthYm }
    val lastMonthIntake = lastMonthLogs.sumOf { it.calories }

    // Camera launcher & state
    var showLiveCoinCamera by remember { mutableStateOf(false) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview(),
        onResult = { bitmap ->
            if (bitmap != null) {
                // Save locally to display
                val path = saveBitmapToInternalStorage(context, bitmap)
                viewModel.analyzeFoodAndSave(foodInput.ifEmpty { "Food captured with ₱5 coin guide" }, bitmap, path)
                foodInput = ""
            }
        }
    )

    // Camera permission launcher
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            showLiveCoinCamera = true
        } else {
            Toast.makeText(context, "Camera permission is required to capture food photos.", Toast.LENGTH_SHORT).show()
        }
    }

    if (showLiveCoinCamera) {
        Dialog(
            onDismissRequest = { showLiveCoinCamera = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            LiveCoinCameraScreen(
                onPhotoCaptured = { bitmap ->
                    showLiveCoinCamera = false
                    val path = saveBitmapToInternalStorage(context, bitmap)
                    viewModel.analyzeFoodAndSave(foodInput.ifBlank { null }, bitmap, path)
                    foodInput = ""
                },
                onClose = { showLiveCoinCamera = false }
            )
        }
    }

    // Gallery picker launcher
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            if (uri != null) {
                val bitmap = uriToBitmap(context, uri)
                if (bitmap != null) {
                    val path = saveBitmapToInternalStorage(context, bitmap)
                    viewModel.analyzeFoodAndSave(foodInput.ifBlank { null }, bitmap, path)
                    foodInput = ""
                }
            }
        }
    )

    var showTrashTalkDialog by rememberSaveable(yesterdayRemaining) { mutableStateOf(yesterdayRemaining < 0) }
    
    val surplusKcal = if (yesterdayRemaining < 0) -yesterdayRemaining else 850
    val randomMessage = remember(surplusKcal, showTrashTalkDialog) {
        TRASH_TALK_PRESET_MESSAGES.random()
    }

    if (showTrashTalkDialog) {
        TrashTalkWarningDialog(
            message = randomMessage,
            surplusKcal = surplusKcal,
            onDismiss = { showTrashTalkDialog = false }
        )
    }

    LazyColumn(
        state = lazyListState,
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp)
    ) {
        // Remaining Calories Circular Chart Section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    val primaryColor = MaterialTheme.colorScheme.primary
                    Box(
                        modifier = Modifier.size(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 10.dp.toPx()
                            val diameter = size.minDimension - strokeWidth

                            // Background Circle
                            drawCircle(
                                color = Color(0xFFE2E8F0),
                                radius = diameter / 2,
                                style = Stroke(width = strokeWidth)
                            )

                            // Progress Circle
                            val sweepAngle = if (maintenance > 0) {
                                (todayIntake.toFloat() / maintenance.toFloat()) * 360f
                            } else 0f
                            drawArc(
                                color = primaryColor,
                                startAngle = -90f,
                                sweepAngle = sweepAngle.coerceAtMost(360f),
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = todayRemaining.toString(),
                                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Remaining",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                letterSpacing = 2.sp
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text("Maintenance", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(maintenance.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                            Text("Intake", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(todayIntake.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }

        // Multi-timeframe Summary Section (Yesterday & Today)
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                // Yesterday
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("yesterday_calorie_card")
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("YESTERDAY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Icon(
                                imageVector = if (yesterdayRemaining < 0) Icons.Default.Warning else Icons.Default.NotificationsActive,
                                contentDescription = "Calorie status indicator",
                                tint = if (yesterdayRemaining < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                yesterdayRemaining.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (yesterdayRemaining >= 0) "Left" else "Surplus",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (yesterdayRemaining >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                    }
                }

                // Today
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("TODAY", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                todayRemaining.toString(),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                if (todayRemaining >= 0) "Left" else "Surplus",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (todayRemaining >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                    }
                }
            }
        }

        // Log Food Input Section (Placed above Daily Protein Intake)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .bringIntoViewRequester(bringIntoViewRequester)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.2f), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(20.dp))
                        }
                        Text("Log Food", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    // Text Input
                    OutlinedTextField(
                        value = foodInput,
                        onValueChange = { foodInput = it },
                        placeholder = { Text("e.g. '100g of rice' or 'Greek salad'") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                isFoodInputFocused = focusState.isFocused
                                if (focusState.isFocused) {
                                    coroutineScope.launch {
                                        kotlinx.coroutines.delay(150)
                                        bringIntoViewRequester.bringIntoView()
                                        lazyListState.animateScrollToItem(2)
                                    }
                                }
                            }
                            .testTag("food_name_input"),
                        shape = RoundedCornerShape(12.dp),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (foodInput.trim().isNotEmpty() && !isAnalyzing) {
                                        viewModel.analyzeFoodAndSave(foodInput, null)
                                        foodInput = ""
                                    }
                                },
                                enabled = foodInput.trim().isNotEmpty() && !isAnalyzing
                            ) {
                                if (isAnalyzing) {
                                    ThinkingAiBotIcon(modifier = Modifier.size(24.dp))
                                } else {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = MaterialTheme.colorScheme.primaryContainer)
                                }
                            }
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primaryContainer,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                        )
                    )

                    // Photo and Gallery action buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = {
                                val permissionCheck = ContextCompat.checkSelfPermission(
                                    context,
                                    android.Manifest.permission.CAMERA
                                )
                                if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
                                    showLiveCoinCamera = true
                                } else {
                                    cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("camera_btn"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Icon(Icons.Default.PhotoCamera, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Camera", color = MaterialTheme.colorScheme.onSurface)
                        }

                        Button(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Gallery", color = MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    // AI Analysis Status Box - Animated Moving and Blinking AI Robot
                    if (isAnalyzing) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ai_analyzing_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = CircleShape,
                                    modifier = Modifier.size(52.dp),
                                    shadowElevation = 3.dp
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        ThinkingAiBotIcon(
                                            modifier = Modifier.size(38.dp),
                                            isMoving = true,
                                            isBlinking = true
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "AI is analyzing your food...",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        "Calculating portion weights, calories & macronutrients with Gemini",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                    )
                                }
                            }
                        }
                    }

                    analysisError?.let { err ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("AI Analysis Error", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                            }
                        }
                    }

                    lastResult?.let { result ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        ThinkingAiBotIcon(
                                            modifier = Modifier.size(24.dp),
                                            isMoving = true,
                                            isBlinking = true
                                        )
                                        Text("FOOD ANALYSIS BREAKDOWN", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            "MEAL SUBMITTED",
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }

                                Text(
                                    text = result.foodName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )

                                // Individual Food Items Banners (Each item on its own banner / rectangle)
                                val itemsToDisplay = if (result.items.isNotEmpty()) {
                                    result.items
                                } else {
                                    listOf(
                                        com.example.data.FoodItemDetail(
                                            name = result.foodName,
                                            weightGrams = 0.0,
                                            weightDescription = result.servingSize,
                                            calories = result.calories,
                                            proteinGrams = result.proteinGrams,
                                            carbsGrams = result.carbsGrams,
                                            fatGrams = result.fatGrams
                                        )
                                    )
                                }

                                Text(
                                    text = "Individual Food Components (${itemsToDisplay.size}):",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    itemsToDisplay.forEachIndexed { idx, item ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                            shape = RoundedCornerShape(12.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                // Food Item Name (Full width so names never wrap or squish)
                                                Text(
                                                    text = "${idx + 1}. ${item.name.trim()}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.fillMaxWidth()
                                                )

                                                // Serving Size Badge (Comfortable pill directly under the name)
                                                val weightDesc = if (item.weightDescription.isNotBlank()) {
                                                    item.weightDescription.trim()
                                                } else if (item.weightGrams > 0) {
                                                    "${item.weightGrams.toInt()}g"
                                                } else {
                                                    ""
                                                }
                                                if (weightDesc.isNotBlank()) {
                                                    Surface(
                                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                        ) {
                                                            Icon(
                                                                Icons.Default.Scale,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(13.dp),
                                                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                                                            )
                                                            Text(
                                                                text = weightDesc,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = MaterialTheme.colorScheme.onSecondaryContainer
                                                            )
                                                        }
                                                    }
                                                }

                                                // 4 Metric Badges: Calories, Protein, Carbs, Fat
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    // Calories
                                                    Surface(
                                                        color = Color(0xFFFFF3E0),
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text("CALORIES", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color(0xFFE65100), softWrap = false)
                                                            Text(
                                                                text = "${item.calories.toInt()} cal",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFFE65100),
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }

                                                    // Protein
                                                    Surface(
                                                        color = Color(0xFFE8F5E9),
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text("PROTEIN", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32), softWrap = false)
                                                            Text(
                                                                text = "${item.proteinGrams.toInt()}g",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFF2E7D32),
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }

                                                    // Carbs
                                                    Surface(
                                                        color = Color(0xFFE3F2FD),
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text("CARBS", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0), softWrap = false)
                                                            Text(
                                                                text = "${item.carbsGrams.toInt()}g",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFF1565C0),
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }

                                                    // Fat
                                                    Surface(
                                                        color = Color(0xFFF3E5F5),
                                                        shape = RoundedCornerShape(6.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Text("FAT", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = Color(0xFF7B1FA2), softWrap = false)
                                                            Text(
                                                                text = "${item.fatGrams.toInt()}g",
                                                                fontSize = 11.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = Color(0xFF7B1FA2),
                                                                maxLines = 1,
                                                                softWrap = false
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                // Total of everything below
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                Icon(Icons.Default.Functions, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                                                Text("TOTAL (ALL ITEMS)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                            }
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = "${itemsToDisplay.size} ITEMS",
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            }
                                        }

                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .horizontalScroll(rememberScrollState()),
                                            horizontalArrangement = Arrangement.spacedBy(20.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val totalWeightGrams = itemsToDisplay.sumOf { it.weightGrams }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    "Weight",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                    softWrap = false
                                                )
                                                Text(
                                                    if (totalWeightGrams > 0) "${totalWeightGrams.toInt()}g" else result.servingSize,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    softWrap = false
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    "Calories",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                    softWrap = false
                                                )
                                                Text(
                                                    "${result.calories.toInt()} cal",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    softWrap = false
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    "Protein",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                    softWrap = false
                                                )
                                                Text(
                                                    "${result.proteinGrams.toInt()}g",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    softWrap = false
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    "Carbs",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                    softWrap = false
                                                )
                                                Text(
                                                    "${result.carbsGrams.toInt()}g",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    softWrap = false
                                                )
                                            }
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    "Fat",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                                    softWrap = false
                                                )
                                                Text(
                                                    "${result.fatGrams.toInt()}g",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }

                                Button(
                                    onClick = { viewModel.clearLastAnalysisResult() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                                    modifier = Modifier.align(Alignment.End)
                                ) {
                                    Text("Dismiss", color = MaterialTheme.colorScheme.onSurface)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Daily Protein Target Intake Progress Bar (Calculated as Weight * 1.8)
        item {
            val userWeight = if (settings.userWeightKg > 0.0) settings.userWeightKg else 65.0
            val targetProteinGrams = userWeight * 1.8
            val todayProteinGrams = todayLogs.sumOf { it.protein }.toDouble()
            val proteinFraction = if (targetProteinGrams > 0) (todayProteinGrams / targetProteinGrams).toFloat().coerceIn(0f, 1f) else 0f
            val proteinDiff = targetProteinGrams - todayProteinGrams

            var showWeightDialog by remember { mutableStateOf(false) }
            var weightEditInput by remember(userWeight) { mutableStateOf(userWeight.toString()) }

            if (showWeightDialog) {
                AlertDialog(
                    onDismissRequest = { showWeightDialog = false },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Set Body Weight")
                        }
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Your daily target protein intake is calculated automatically using your body weight × 1.8.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = weightEditInput,
                                onValueChange = { weightEditInput = it },
                                label = { Text("Body Weight (kg)") },
                                placeholder = { Text("e.g. 65") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            )
                            val parsedW = weightEditInput.toDoubleOrNull() ?: userWeight
                            Text(
                                text = "Daily Target: ${String.format(Locale.getDefault(), "%.1f", parsedW)} kg × 1.8 = ${String.format(Locale.getDefault(), "%.1f", parsedW * 1.8)}g protein",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val w = weightEditInput.toDoubleOrNull()
                                if (w != null && w > 0.0) {
                                    viewModel.updateUserWeight(w)
                                    showWeightDialog = false
                                }
                            }
                        ) {
                            Text("Save Target")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showWeightDialog = false }) {
                            Text("Cancel")
                        }
                    }
                )
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.size(32.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.FitnessCenter, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                }
                            }
                            Text(
                                "DAILY PROTEIN INTAKE",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier.clickable { showWeightDialog = true }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Weight", modifier = Modifier.size(12.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("${userWeight.toInt()} kg", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                String.format(Locale.getDefault(), "%.0f", todayProteinGrams),
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                "/ ${String.format(Locale.getDefault(), "%.0f", targetProteinGrams)} g",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }

                        Surface(
                            color = if (proteinDiff <= 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (proteinDiff <= 0) "Goal Reached! 🎉" else "${String.format(Locale.getDefault(), "%.0f", proteinDiff)}g left",
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (proteinDiff <= 0) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    LinearProgressIndicator(
                        progress = { proteinFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )

                    Text(
                        text = "${(proteinFraction * 100).toInt()}% of daily goal",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Weekly Average Line Graph & Summary Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // This Week Average (Line graph / Sparkline)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("THIS WEEK AVG.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    String.format("%.0f", avgDailyIntake),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("kcal", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(
                                if (avgDailyRemaining >= 0) "${String.format("%.0f", avgDailyRemaining)} left/day" else "${String.format("%.0f", -avgDailyRemaining)} surplus/day",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (avgDailyRemaining >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }

                        // Sparkline visual accent
                        Sparkline(
                            data = listOf(1600f, 1800f, 1500f, 2100f, 1700f, todayIntake.toFloat()),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(width = 90.dp, height = 40.dp)
                                .opacity(0.8f)
                        )
                    }
                }

                // Last Month Summary
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("LAST MONTH", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                if (lastMonthIntake > 0) "Logged $lastMonthIntake kcal" else "No logs last month",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { onHistoryLinkClick() }
                        ) {
                            Text("Summary", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }

        // Today's details list header
        if (todayLogs.isNotEmpty()) {
            item {
                Text(
                    "Eaten Today",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            items(todayLogs) { food ->
                Card(
                    onClick = { onFoodClick(food) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (food.imagePath != null) {
                            AsyncImage(
                                model = File(food.imagePath),
                                contentDescription = "Food image",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Spacer(modifier = Modifier.width(16.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(food.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyLarge)
                            Text("${food.protein}g Protein", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("${food.calories} kcal", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// HISTORY SCREEN
// ==========================================

@Composable
fun LegacyRoomHistoryScreen(
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    archiveLogs: List<ArchiveLog>,
    viewModel: MainViewModel,
    onExpenseClick: (Expense) -> Unit,
    onFoodClick: (FoodLog) -> Unit
) {
    var selectedIndex by remember { mutableStateOf(0) } // 0 = Wealth History, 1 = Health History, 2 = Monthly Archives

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            // Tab Header switches
            TabRow(selectedTabIndex = selectedIndex, containerColor = Color.Transparent) {
                Tab(selected = selectedIndex == 0, onClick = { selectedIndex = 0 }) {
                    Text("Wealth", modifier = Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Bold)
                }
                Tab(selected = selectedIndex == 1, onClick = { selectedIndex = 1 }) {
                    Text("Health", modifier = Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Bold)
                }
                Tab(selected = selectedIndex == 2, onClick = { selectedIndex = 2 }) {
                    Text("Archives", modifier = Modifier.padding(vertical = 12.dp), fontWeight = FontWeight.Bold)
                }
            }
        }

        if (selectedIndex == 0) {
            // WEALTH HISTORY LOGS GROUPED BY MONTH
            if (expenses.isEmpty()) {
                item {
                    EmptyHistoryState("No expenses logged yet.")
                }
            } else {
                val groupedExpenses = expenses.groupBy { viewModel.getYearMonthString(it.timestamp) }
                groupedExpenses.forEach { (monthYm, monthItems) ->
                    item {
                        Text(
                            text = viewModel.getMonthLabel(monthYm),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    items(monthItems) { expense ->
                        Card(
                            onClick = { onExpenseClick(expense) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(expense.purpose, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        SimpleDateFormat("MMM dd, yyyy • ", Locale.US).format(Date(expense.timestamp)) + expense.formattedTime,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (expense.notes.isNotEmpty()) {
                                        Text(expense.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                Text(
                                    String.format("₱%,.2f", expense.amount),
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        } else if (selectedIndex == 1) {
            // HEALTH LOGS GROUPED BY DAY
            if (foodLogs.isEmpty()) {
                item {
                    EmptyHistoryState("No food items logged yet.")
                }
            } else {
                val groupedFood = foodLogs.groupBy { SimpleDateFormat("MMMM dd, yyyy", Locale.getDefault()).format(Date(it.timestamp)) }
                groupedFood.forEach { (dateStr, dateItems) ->
                    item {
                        Text(
                            text = dateStr,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }

                    items(dateItems) { food ->
                        Card(
                            onClick = { onFoodClick(food) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (food.imagePath != null) {
                                    AsyncImage(
                                        model = File(food.imagePath),
                                        contentDescription = "Food image",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(45.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(45.dp)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, RoundedCornerShape(6.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Restaurant, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(food.name, fontWeight = FontWeight.SemiBold)
                                    val detailsStr = if (food.summary.isNotBlank()) "${food.protein}g Protein • ${food.formattedTime} • ${food.summary}" else "${food.protein}g Protein • ${food.formattedTime}"
                                    Text(detailsStr, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                Text("${food.calories} kcal", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        } else {
            // ARCHIVED COMPLETED MONTHS SNAPSHOTS
            if (archiveLogs.isEmpty()) {
                item {
                    EmptyHistoryState("No archived months yet. Past months totals will automatically snapshot here when the month transitions.")
                }
            } else {
                items(archiveLogs) { log ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    log.monthLabel,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Box(
                                    modifier = Modifier
                                        .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Text("Archived", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))

                            Row(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Total Spent", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(String.format("₱%,.2f", log.totalExpense), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Total Calories", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${log.totalCalorieIntake} kcal", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                                }
                            }

                            Row(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Daily Calorie Target", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${log.calorieMaintenance} kcal", style = MaterialTheme.typography.bodyMedium)
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Avg. Daily Intake", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("${String.format("%.0f", log.avgDailyCalorieIntake)} kcal", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyHistoryState(message: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = message,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
        )
    }
}

// ==========================================
// SETTINGS SCREEN
// ==========================================

@Composable
fun SettingsScreen(
    settings: AppSettings,
    viewModel: MainViewModel,
    firebaseUser: FirebaseUser? = null,
    onFirebaseLogout: () -> Unit = {},
    currentAccount: UserAccount? = null,
    allAccounts: List<UserAccount> = emptyList(),
    onOpenAuthClick: (Int) -> Unit = {},
    onManageAccountClick: () -> Unit = {}
) {
    val context = LocalContext.current
    var showApiKeys by rememberSaveable { mutableStateOf(false) }
    var showTestTrashTalkDialog by remember { mutableStateOf(false) }
    var testTrashTalkMessage by remember { mutableStateOf("") }
    var maintenanceInput by remember { mutableStateOf(settings.calorieMaintenance.toString()) }
    var userWeightInput by remember { mutableStateOf(if (settings.userWeightKg > 0.0) settings.userWeightKg.toString() else "65") }
    var proteinInput by remember { mutableStateOf(settings.proteinTarget.toString()) }
    var key1Input by remember { mutableStateOf(settings.apiKeySlot1) }
    var key2Input by remember { mutableStateOf(settings.apiKeySlot2) }
    var key3Input by remember { mutableStateOf(settings.apiKeySlot3) }

    // Sync input when database values load
    LaunchedEffect(settings) {
        maintenanceInput = settings.calorieMaintenance.toString()
        userWeightInput = if (settings.userWeightKg > 0.0) settings.userWeightKg.toString() else "65"
        proteinInput = settings.proteinTarget.toString()
        key1Input = settings.apiKeySlot1
        key2Input = settings.apiKeySlot2
        key3Input = settings.apiKeySlot3
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            Text(
                "App Settings",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Background Running & Battery Optimization Settings Card
        item {
            val lifecycleOwner = LocalLifecycleOwner.current
            val isIgnored = remember { mutableStateOf(com.example.receiver.BackgroundScheduler.isBatteryOptimizationIgnored(context)) }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        isIgnored.value = com.example.receiver.BackgroundScheduler.isBatteryOptimizationIgnored(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isIgnored.value) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isIgnored.value) Icons.Default.Sync else Icons.Default.BatteryChargingFull,
                                        contentDescription = null,
                                        tint = if (isIgnored.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Background Execution",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isIgnored.value) "Active (Unrestricted background runs)" else "Battery optimized (System may throttle)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isIgnored.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isIgnored.value) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHighest
                        ) {
                            Text(
                                text = if (isIgnored.value) "Optimal" else "Standard",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isIgnored.value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = "Allows Dona to auto-log scheduled recurring expenses/meals and update home screen pacing widgets even when the app is closed or in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                com.example.receiver.BackgroundScheduler.scheduleRecurringChecks(context)
                                Toast.makeText(context, "Background recurring schedule active", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sync Alarms", style = MaterialTheme.typography.labelMedium)
                        }

                        Button(
                            onClick = {
                                com.example.receiver.BackgroundScheduler.openBatteryOptimizationSettings(context)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isIgnored.value) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.primary,
                                contentColor = if (isIgnored.value) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Default.BatteryAlert, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isIgnored.value) "Battery Settings" else "Allow Background", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Firebase Cloud Account Card with Log Out
        if (firebaseUser != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.CloudDone,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Firebase Cloud Account",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    "ONLINE",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }

                        Text(
                            text = "Signed In: ${firebaseUser.email}\nCloud UID: ${firebaseUser.uid}\nAll expenses and meals are stored in Firestore under users/${firebaseUser.uid} and synced across app reinstalls.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        var showLogoutConfirm by remember { mutableStateOf(false) }

                        Button(
                            onClick = { showLogoutConfirm = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().testTag("firebase_logout_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Log Out", fontWeight = FontWeight.Bold)
                        }

                        if (showLogoutConfirm) {
                            AlertDialog(
                                onDismissRequest = { showLogoutConfirm = false },
                                title = { Text("Log Out?") },
                                text = { Text("Are you sure you want to log out of your Firebase account? You will need to sign in again to access your cloud records.") },
                                confirmButton = {
                                    TextButton(onClick = {
                                        showLogoutConfirm = false
                                        onFirebaseLogout()
                                    }) {
                                        Text("Log Out", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showLogoutConfirm = false }) {
                                        Text("Cancel")
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }

        // User Account & Database Link Card
        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (currentAccount != null)
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                    else
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    if (currentAccount != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.3f) else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.3f)
                )
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(
                                imageVector = if (currentAccount != null) Icons.Default.Shield else Icons.Default.AccountCircle,
                                contentDescription = null,
                                tint = if (currentAccount != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = "Account & Database Link",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (currentAccount != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    "LINKED",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }

                    if (currentAccount != null) {
                        Text(
                            text = "Active User: @${currentAccount.displayName}\nLinked Database: ${currentAccount.dbFileName}\nAll your expenses, food records, custom purposes, and settings are permanently preserved under this account.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onManageAccountClick,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Manage Account")
                            }
                            OutlinedButton(
                                onClick = { onOpenAuthClick(0) },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Add Account")
                            }
                        }
                    } else {
                        Text(
                            text = "You are currently running in Guest Mode with an unlinked database. Create an account with a username and password to link and protect your database permanently.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { onOpenAuthClick(0) }, // Create Account
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Create Account")
                            }
                            OutlinedButton(
                                onClick = { onOpenAuthClick(1) }, // Sign In
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sign In")
                            }
                        }
                    }
                }
            }
        }

        // Calorie Maintenance Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Health Configuration",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Input your daily calorie maintenance and protein target goals. Dashboard progress rings and health metrics will compute using these thresholds.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = maintenanceInput,
                        onValueChange = { maintenanceInput = it },
                        label = { Text("Daily Calorie Maintenance (kcal)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = userWeightInput,
                        onValueChange = {
                            userWeightInput = it
                            val parsedWeight = it.toDoubleOrNull()
                            if (parsedWeight != null && parsedWeight > 0) {
                                proteinInput = (parsedWeight * 1.8).toInt().toString()
                            }
                        },
                        label = { Text("User Body Weight (kg)") },
                        placeholder = { Text("65") },
                        supportingText = {
                            val pw = userWeightInput.toDoubleOrNull() ?: 65.0
                            Text("Auto target: ${String.format(Locale.getDefault(), "%.1f", pw)} kg × 1.8 = ${String.format(Locale.getDefault(), "%.0f", pw * 1.8)}g protein/day")
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    OutlinedTextField(
                        value = proteinInput,
                        onValueChange = { proteinInput = it },
                        label = { Text("Daily Protein Target (g)") },
                        placeholder = { Text("120") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }
        }

        // API Key Slots Section Toggle Card (Hidden by Default)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Column {
                                Text(
                                    "API Key Configuration",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    if (showApiKeys) "API key slots are visible" else "API key slots are hidden",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = { showApiKeys = !showApiKeys },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = if (showApiKeys) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (showApiKeys) "Hide Keys" else "Show Keys")
                        }
                    }
                }
            }
        }

        if (showApiKeys) {
            // Gemini API Keys Slots (Food Photo Recognition & Dona AI Assistant)
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.VpnKey, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(
                                "Gemini API Config (AI Assistant & Food Scan)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            "Add up to 3 Gemini API keys. Food scanning tries Slot 1 → Slot 2 → Slot 3, while Dona AI Assistant starts at Slot 3 → Slot 2 → Slot 1 for fast conversational replies.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = key1Input,
                            onValueChange = { key1Input = it },
                            label = { Text("Gemini Key Slot 1 (Primary)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            trailingIcon = {
                                if (key1Input.isNotEmpty()) {
                                    IconButton(onClick = { key1Input = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear")
                                    }
                                }
                            }
                        )

                        OutlinedTextField(
                            value = key2Input,
                            onValueChange = { key2Input = it },
                            label = { Text("Gemini Key Slot 2 (Backup)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            trailingIcon = {
                                if (key2Input.isNotEmpty()) {
                                    IconButton(onClick = { key2Input = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear")
                                    }
                                }
                            }
                        )

                        OutlinedTextField(
                            value = key3Input,
                            onValueChange = { key3Input = it },
                            label = { Text("Gemini Key Slot 3 (Backup)") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            trailingIcon = {
                                if (key3Input.isNotEmpty()) {
                                    IconButton(onClick = { key3Input = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear")
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }

        // Save Button
        item {
            Button(
                onClick = {
                    val mValue = maintenanceInput.toIntOrNull() ?: 2500
                    val pValue = proteinInput.toIntOrNull() ?: 120
                    val wValue = userWeightInput.toDoubleOrNull() ?: 65.0
                    viewModel.updateSettings(
                        maintenance = mValue,
                        proteinGoal = pValue,
                        userWeight = wValue,
                        key1 = key1Input,
                        key2 = key2Input,
                        key3 = key3Input
                    )
                    Toast.makeText(context, "Settings saved successfully!", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_settings_btn"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
            ) {
                Text("Save Settings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }

        // Test Trashtalk Pop-up Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Column {
                            Text(
                                "Diet Trashtalk Pop-up",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                "Preview the warning pop-up, flashing emergency beacons, and vibration with a random trashtalk quote",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Button(
                        onClick = {
                            testTrashTalkMessage = TRASH_TALK_PRESET_MESSAGES.random()
                            showTestTrashTalkDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_trashtalk_btn"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            "Test Trashtalk Pop-up",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    if (showTestTrashTalkDialog) {
        TrashTalkWarningDialog(
            message = testTrashTalkMessage,
            surplusKcal = 650,
            onDismiss = { showTestTrashTalkDialog = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalorieCalculatorScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    var ageStr by rememberSaveable { mutableStateOf("") }
    var heightStr by rememberSaveable { mutableStateOf("") }
    var weightStr by rememberSaveable { mutableStateOf("") }
    var selectedGender by rememberSaveable { mutableStateOf("Male") } // "Male" or "Female"
    
    // Activity level options
    val activityLevels = listOf(
        "Sedentary" to 1.2,
        "Lightly Active" to 1.375,
        "Moderately Active" to 1.55,
        "Very Active" to 1.725,
        "Extra Active" to 1.9
    )
    
    var selectedActivityIndex by rememberSaveable { mutableIntStateOf(0) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    // Derive calculation
    val age = ageStr.toIntOrNull()
    val height = heightStr.toDoubleOrNull()
    val weight = weightStr.toDoubleOrNull()
    val multiplier = activityLevels[selectedActivityIndex].second

    val calculatedBmr = if (age != null && height != null && weight != null) {
        if (selectedGender == "Male") {
            10.0 * weight + 6.25 * height - 5.0 * age + 5.0
        } else {
            10.0 * weight + 6.25 * height - 5.0 * age - 161.0
        }
    } else {
        null
    }

    val calculatedTdee = if (calculatedBmr != null) {
        (calculatedBmr * multiplier).toInt()
    } else {
        null
    }

    // Automatically save when calculation updates and is valid
    LaunchedEffect(calculatedTdee) {
        if (calculatedTdee != null && calculatedTdee > 0) {
            viewModel.updateCalorieMaintenance(calculatedTdee)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("back_button")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Go back", tint = MaterialTheme.colorScheme.primary)
                }
                Text(
                    "Calorie Calculator",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        "Determine Your Calorie Maintenance",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Input your details to compute your Basal Metabolic Rate (BMR) and Total Daily Energy Expenditure (TDEE). The calculated maintenance will automatically save.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Gender Selection Row
                    Column {
                        Text(
                            "Gender",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf("Male", "Female").forEach { gender ->
                                val selected = selectedGender == gender
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedGender = gender },
                                    label = { Text(gender) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("gender_chip_${gender.lowercase()}"),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                )
                            }
                        }
                    }

                    // Age Field
                    OutlinedTextField(
                        value = ageStr,
                        onValueChange = { ageStr = it.filter { char -> char.isDigit() } },
                        label = { Text("Age (years)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("age_input"),
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) }
                    )

                    // Height Field
                    OutlinedTextField(
                        value = heightStr,
                        onValueChange = { heightStr = it.filter { char -> char.isDigit() || char == '.' } },
                        label = { Text("Height (cm)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("height_input"),
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = { Icon(Icons.Default.Straighten, contentDescription = null) }
                    )

                    // Weight Field
                    OutlinedTextField(
                        value = weightStr,
                        onValueChange = { weightStr = it.filter { char -> char.isDigit() || char == '.' } },
                        label = { Text("Weight (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("weight_input"),
                        shape = RoundedCornerShape(12.dp),
                        leadingIcon = { Icon(Icons.Default.FitnessCenter, contentDescription = null) }
                    )

                    // Activity Level Dropdown
                    Column {
                        Text(
                            "Daily Activity Level",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box {
                            OutlinedButton(
                                onClick = { dropdownExpanded = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .testTag("activity_dropdown_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = activityLevels[selectedActivityIndex].first,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Dropdown Arrow",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = dropdownExpanded,
                                onDismissRequest = { dropdownExpanded = false },
                                modifier = Modifier.fillMaxWidth(0.9f)
                            ) {
                                activityLevels.forEachIndexed { idx, pair ->
                                    DropdownMenuItem(
                                        text = { Text(pair.first) },
                                        onClick = {
                                            selectedActivityIndex = idx
                                            dropdownExpanded = false
                                        },
                                        modifier = Modifier.testTag("activity_item_$idx")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (calculatedTdee != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (calculatedTdee != null && calculatedBmr != null) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Success",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            "Calculation Successful",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Basal Metabolic Rate (BMR):",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            "${calculatedBmr.toInt()} kcal / day",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            "Daily Calorie Maintenance (TDEE):",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                        Text(
                            "$calculatedTdee kcal / day",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        ) {
                            Text(
                                "✓ Saved Automatically to Settings",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Info",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            "Awaiting Input",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            "Fill in your age, height, weight, gender, and activity level to compute maintenance calories.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

// ==========================================
// REUSABLE DRAWABLE COMPOSABLES & HELPER UTILS
// ==========================================

@Composable
fun Sparkline(
    data: List<Float>,
    color: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (data.size < 2) return@Canvas
        val path = Path()
        val width = size.width
        val height = size.height

        val maxVal = data.maxOrNull() ?: 1f
        val minVal = data.minOrNull() ?: 0f
        val range = if (maxVal == minVal) 1f else maxVal - minVal

        val stepX = width / (data.size - 1)
        
        data.forEachIndexed { index, value ->
            val x = index * stepX
            val y = height - ((value - minVal) / range) * height
            if (index == 0) {
                path.moveTo(x, y)
            } else {
                path.lineTo(x, y)
            }
        }

        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

fun saveBitmapToInternalStorage(context: Context, bitmap: Bitmap): String? {
    return try {
        val file = File(context.filesDir, "food_${System.currentTimeMillis()}.jpg")
        val out = FileOutputStream(file)
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        out.flush()
        out.close()
        file.absolutePath
    } catch (e: Exception) {
        null
    }
}

fun uriToBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        }
    } catch (e: Exception) {
        null
    }
}

fun Modifier.opacity(alpha: Float): Modifier = this.then(
    Modifier.graphicsLayer(alpha = alpha)
)

// ==========================================
// REUSABLE DIALOGS
// ==========================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpenseDialog(
    purposes: List<Purpose>,
    expense: Expense? = null,
    onDismiss: () -> Unit,
    onConfirm: (Double, String, String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onAddPurpose: () -> Unit
) {
    var amountText by remember { mutableStateOf(expense?.amount?.toString() ?: "") }
    var selectedPurpose by remember { mutableStateOf(expense?.purpose ?: purposes.firstOrNull()?.name ?: "Food") }
    var notesText by remember { mutableStateOf(expense?.notes ?: "") }
    var dropdownExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (expense == null) "Add Expense" else "Edit Expense") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount (₱)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                // Purpose Dropdown Menu
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = selectedPurpose,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Purpose") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
                        shape = RoundedCornerShape(12.dp)
                    )
                    ExposedDropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false }
                    ) {
                        purposes.forEach { purpose ->
                            DropdownMenuItem(
                                text = { Text(purpose.name) },
                                onClick = {
                                    selectedPurpose = purpose.name
                                    dropdownExpanded = false
                                }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("+ Add Custom Purpose", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) },
                            onClick = {
                                dropdownExpanded = false
                                onAddPurpose()
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = notesText,
                    onValueChange = { notesText = it },
                    label = { Text("Notes (Optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amt = amountText.toDoubleOrNull() ?: 0.0
                    if (amt > 0) {
                        onConfirm(amt, selectedPurpose, notesText)
                    }
                },
                enabled = amountText.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Delete", fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun AddPurposeDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var purposeName by remember { mutableStateOf("") }
    val colorOptions = listOf(
        "#FFB692", // Primary Salmon
        "#4FDBC8", // Custom Teal
        "#45D8F2", // Custom Cyan
        "#FF8B4D", // Orange-ish
        "#B388FF", // Custom Purple
        "#FFD180"  // Custom Gold
    )
    var selectedColor by remember { mutableStateOf(colorOptions.first()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Custom Purpose") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = purposeName,
                    onValueChange = { purposeName = it },
                    label = { Text("Purpose Name") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Text("Pick Color Theme", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    colorOptions.forEach { colorHex ->
                        val color = Color(android.graphics.Color.parseColor(colorHex))
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = if (selectedColor == colorHex) 3.dp else 0.dp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    shape = CircleShape
                                )
                                .clickable { selectedColor = colorHex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (purposeName.trim().isNotEmpty()) {
                        onConfirm(purposeName.trim(), selectedColor)
                    }
                },
                enabled = purposeName.trim().isNotEmpty()
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun FoodEditDialog(
    foodLog: FoodLog,
    onDismiss: () -> Unit,
    onConfirm: (String, Int, Int, String) -> Unit,
    onDelete: () -> Unit
) {
    var nameText by remember { mutableStateOf(foodLog.name) }
    var caloriesText by remember { mutableStateOf(foodLog.calories.toString()) }
    var proteinText by remember { mutableStateOf(foodLog.protein.toString()) }
    var summaryText by remember { mutableStateOf(foodLog.summary) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Logged Food") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    label = { Text("Food Name") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = caloriesText,
                    onValueChange = { caloriesText = it },
                    label = { Text("Calories (kcal)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = proteinText,
                    onValueChange = { proteinText = it },
                    label = { Text("Protein (g)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                OutlinedTextField(
                    value = summaryText,
                    onValueChange = { summaryText = it },
                    label = { Text("AI Summary / Description") },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cals = caloriesText.toIntOrNull() ?: 0
                    val prot = proteinText.toIntOrNull() ?: 0
                    onConfirm(nameText, cals, prot, summaryText)
                },
                enabled = nameText.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
private fun CompactNavItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    contentDescription: String,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .testTag(testTag)
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (selected) MaterialTheme.colorScheme.secondaryContainer
                    else Color.Transparent
                )
                .padding(horizontal = 14.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(20.dp),
                tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}


