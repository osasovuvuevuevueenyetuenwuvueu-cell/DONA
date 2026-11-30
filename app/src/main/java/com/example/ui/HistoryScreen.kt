package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.data.FIXED_EXPENSE_CATEGORIES
import com.example.data.FIXED_MEAL_TYPES
import com.example.data.FirestoreExpense
import com.example.data.FirestoreMeal
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    expenses: List<FirestoreExpense>,
    meals: List<FirestoreMeal>,
    categories: List<String> = emptyList(),
    onDeleteExpense: (String) -> Unit,
    onDeleteMeal: (String) -> Unit,
    onAddExpenseClick: () -> Unit,
    onAddMealClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableStateOf(0) } // 0 = Expenses, 1 = Meals

    // Expense filters
    var expenseCategoryFilter by remember { mutableStateOf("All Categories") }
    var expenseDateFilter by remember { mutableStateOf("All Time") }
    var isCategoryDropdownOpen by remember { mutableStateOf(false) }

    // Selected image to view in full dialog
    var fullImagePreviewUrl by remember { mutableStateOf<String?>(null) }

    val allCategories = remember(categories, expenses) {
        val baseCategories = categories.ifEmpty { FIXED_EXPENSE_CATEGORIES }
        (baseCategories + expenses.map { it.category })
            .filter { it.isNotBlank() }
            .distinct()
    }

    // Meal filters
    var mealTypeFilter by remember { mutableStateOf("All Types") }
    var mealDateFilter by remember { mutableStateOf("All Time") }

    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy  hh:mm a", Locale.getDefault()) }

    // Helper for date filtering
    fun isDateInRange(date: Date, filter: String): Boolean {
        if (filter == "All Time") return true
        val cal = Calendar.getInstance()
        val now = cal.timeInMillis

        return when (filter) {
            "Today" -> {
                val itemCal = Calendar.getInstance().apply { time = date }
                itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                        itemCal.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
            }
            "Last 7 Days" -> {
                val diffMillis = now - date.time
                diffMillis in 0..(7L * 24 * 60 * 60 * 1000)
            }
            "This Month" -> {
                val itemCal = Calendar.getInstance().apply { time = date }
                itemCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                        itemCal.get(Calendar.MONTH) == cal.get(Calendar.MONTH)
            }
            else -> true
        }
    }

    // Filtered lists
    val filteredExpenses = remember(expenses, expenseCategoryFilter, expenseDateFilter) {
        expenses.filter { exp ->
            val matchCategory = expenseCategoryFilter == "All Categories" || exp.category == expenseCategoryFilter
            val matchDate = isDateInRange(exp.timestamp.toDate(), expenseDateFilter)
            matchCategory && matchDate
        }
    }

    val filteredMeals = remember(meals, mealTypeFilter, mealDateFilter) {
        meals.filter { meal ->
            val matchType = mealTypeFilter == "All Types" || meal.mealType.equals(mealTypeFilter, ignoreCase = true)
            val matchDate = isDateInRange(meal.timestamp.toDate(), mealDateFilter)
            matchType && matchDate
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Tab Selector: Expenses | Meals
        PrimaryTabRow(
            selectedTabIndex = selectedTab,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Expenses (${expenses.size})", fontWeight = FontWeight.Bold)
                    }
                }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Restaurant, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Meals (${meals.size})", fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        // EXPENSES TAB
        if (selectedTab == 0) {
            // Filter Bar
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Category Filter Dropdown
                        Box(modifier = Modifier.weight(1.2f)) {
                            OutlinedButton(
                                onClick = { isCategoryDropdownOpen = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = expenseCategoryFilter,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                            }

                            DropdownMenu(
                                expanded = isCategoryDropdownOpen,
                                onDismissRequest = { isCategoryDropdownOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("All Categories", fontWeight = FontWeight.Bold) },
                                    onClick = {
                                        expenseCategoryFilter = "All Categories"
                                        isCategoryDropdownOpen = false
                                    }
                                )
                                allCategories.forEach { category ->
                                    DropdownMenuItem(
                                        text = { Text(category) },
                                        onClick = {
                                            expenseCategoryFilter = category
                                            isCategoryDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        // Date Range Filter
                        val dateOptions = listOf("All Time", "Today", "Last 7 Days", "This Month")
                        var isDateDropdownOpen by remember { mutableStateOf(false) }

                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { isDateDropdownOpen = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = expenseDateFilter,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                            }

                            DropdownMenu(
                                expanded = isDateDropdownOpen,
                                onDismissRequest = { isDateDropdownOpen = false }
                            ) {
                                dateOptions.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt) },
                                        onClick = {
                                            expenseDateFilter = opt
                                            isDateDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Summary Stats
                    val totalFilteredAmount = filteredExpenses.sumOf { it.amount }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${filteredExpenses.size} expenses match",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = "Total: ₱${String.format(Locale.US, "%,.2f", totalFilteredAmount)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.primary,
                            softWrap = false
                        )
                    }
                }
            }

            // Expenses List
            if (filteredExpenses.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Receipt, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                        Text("No expenses found", fontWeight = FontWeight.Bold)
                        Text("Try selecting another filter or log a new expense.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = onAddExpenseClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            Text("Add Expense")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filteredExpenses, key = { it.id }) { expense ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Default.Payments,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = expense.category,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            Surface(
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                val methodLabel = when (expense.paymentMethod.lowercase(Locale.getDefault())) {
                                                    "gcash" -> "GCash"
                                                    "gotyme" -> "GoTyme"
                                                    "bdo" -> "BDO"
                                                    "maya" -> "Maya"
                                                    else -> expense.paymentMethod.replaceFirstChar { it.uppercase() }
                                                }
                                                Text(
                                                    text = methodLabel,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontSize = 10.sp,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                )
                                            }
                                        }

                                        if (expense.note.isNotBlank()) {
                                            Text(
                                                text = expense.note,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Text(
                                            text = dateFormat.format(expense.timestamp.toDate()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "₱${String.format(Locale.US, "%,.2f", expense.amount)}",
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.titleMedium
                                    )

                                    var showDeleteConfirm by remember { mutableStateOf(false) }
                                    IconButton(onClick = { showDeleteConfirm = true }) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete expense",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }

                                    if (showDeleteConfirm) {
                                        AlertDialog(
                                            onDismissRequest = { showDeleteConfirm = false },
                                            title = { Text("Delete Expense?") },
                                            text = { Text("Are you sure you want to delete this ₱${String.format(Locale.US, "%,.2f", expense.amount)} expense?") },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    onDeleteExpense(expense.id)
                                                    showDeleteConfirm = false
                                                }) {
                                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                                }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { showDeleteConfirm = false }) {
                                                    Text("Cancel")
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // MEALS TAB
        if (selectedTab == 1) {
            // Meal Filter Bar
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Type filter
                        val typeOptions = listOf("All Types", "breakfast", "lunch", "dinner", "snack")
                        var isTypeDropdownOpen by remember { mutableStateOf(false) }

                        Box(modifier = Modifier.weight(1.2f)) {
                            OutlinedButton(
                                onClick = { isTypeDropdownOpen = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = mealTypeFilter.replaceFirstChar { it.uppercase() },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                            }

                            DropdownMenu(
                                expanded = isTypeDropdownOpen,
                                onDismissRequest = { isTypeDropdownOpen = false }
                            ) {
                                typeOptions.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type.replaceFirstChar { it.uppercase() }) },
                                        onClick = {
                                            mealTypeFilter = type
                                            isTypeDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }

                        // Date filter
                        val dateOptions = listOf("All Time", "Today", "Last 7 Days", "This Month")
                        var isDateDropdownOpen by remember { mutableStateOf(false) }

                        Box(modifier = Modifier.weight(1f)) {
                            OutlinedButton(
                                onClick = { isDateDropdownOpen = true },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = mealDateFilter,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                                }
                            }

                            DropdownMenu(
                                expanded = isDateDropdownOpen,
                                onDismissRequest = { isDateDropdownOpen = false }
                            ) {
                                dateOptions.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt) },
                                        onClick = {
                                            mealDateFilter = opt
                                            isDateDropdownOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Summary Stats
                    val totalCalories = filteredMeals.sumOf { it.calories }
                    val totalProtein = filteredMeals.sumOf { it.proteinGrams }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${filteredMeals.size} meals match",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "${totalCalories.toInt()} kcal",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                                softWrap = false
                            )
                            Text(
                                text = "${totalProtein.toInt()}g protein",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.secondary,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Meals List
            if (filteredMeals.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Fastfood, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                        Text("No meals found", fontWeight = FontWeight.Bold)
                        Text("Log your meal manually or use Gemini photo scan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(
                            onClick = onAddMealClick,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.padding(top = 8.dp)
                        ) {
                            Text("Log Meal")
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(filteredMeals, key = { it.id }) { meal ->
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (!meal.imageUrl.isNullOrBlank()) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                                .clickable { fullImagePreviewUrl = meal.imageUrl }
                                        ) {
                                            AsyncImage(
                                                model = meal.imageUrl,
                                                contentDescription = "Meal photo for ${meal.foodName}",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    } else {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.size(56.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    Icons.Default.Restaurant,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.secondary,
                                                    modifier = Modifier.size(24.dp)
                                                )
                                            }
                                        }
                                    }

                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = meal.foodName,
                                                fontWeight = FontWeight.Bold,
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            if (meal.source == "ai_estimated") {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                    shape = RoundedCornerShape(4.dp)
                                                ) {
                                                    Text(
                                                        text = "AI Estimated",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        fontSize = 9.sp,
                                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = "${meal.mealType.replaceFirstChar { it.uppercase() }} • ${meal.servingSize}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )

                                        val macros = mutableListOf<String>()
                                        if (meal.carbsGrams != null) macros.add("${meal.carbsGrams.toInt()}g C")
                                        if (meal.fatGrams != null) macros.add("${meal.fatGrams.toInt()}g F")
                                        if (macros.isNotEmpty()) {
                                            Text(
                                                text = macros.joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                                            )
                                        }

                                        Text(
                                            text = dateFormat.format(meal.timestamp.toDate()),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "${meal.calories.toInt()} kcal",
                                            fontWeight = FontWeight.Black,
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            text = "${meal.proteinGrams.toInt()}g protein",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.secondary
                                        )
                                    }

                                    var showDeleteConfirm by remember { mutableStateOf(false) }
                                    IconButton(onClick = { showDeleteConfirm = true }) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = "Delete meal",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                        )
                                    }

                                    if (showDeleteConfirm) {
                                        AlertDialog(
                                            onDismissRequest = { showDeleteConfirm = false },
                                            title = { Text("Delete Meal?") },
                                            text = { Text("Are you sure you want to delete '${meal.foodName}'?") },
                                            confirmButton = {
                                                TextButton(onClick = {
                                                    onDeleteMeal(meal.id)
                                                    showDeleteConfirm = false
                                                }) {
                                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                                }
                                            },
                                            dismissButton = {
                                                TextButton(onClick = { showDeleteConfirm = false }) {
                                                    Text("Cancel")
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Fullscreen meal image preview dialog
    if (fullImagePreviewUrl != null) {
        val insets = rememberWindowInsetsMetrics()
        Dialog(onDismissRequest = { fullImagePreviewUrl = null }) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = insets.statusBarTop + 8.dp,
                        bottom = insets.navBarBottom + 16.dp,
                        start = 16.dp,
                        end = 16.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp)
                            .clip(RoundedCornerShape(12.dp))
                    ) {
                        AsyncImage(
                            model = fullImagePreviewUrl,
                            contentDescription = "Full meal photo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { fullImagePreviewUrl = null },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Close")
                    }
                }
            }
            }
        }
    }
}
