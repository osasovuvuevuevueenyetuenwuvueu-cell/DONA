package com.example.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.FIXED_EXPENSE_CATEGORIES
import com.example.data.FIXED_PAYMENT_METHODS
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddExpenseDialog(
    categories: List<String> = FIXED_EXPENSE_CATEGORIES,
    onAddCategory: ((String) -> Unit)? = null,
    onDeleteCategory: ((String) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (amount: Double, category: String, note: String, paymentMethod: String, date: Date, recurring: String) -> Unit
) {
    val context = LocalContext.current
    var localCategories by remember(categories) {
        mutableStateOf(
            if (categories.isNotEmpty()) categories.distinct() else FIXED_EXPENSE_CATEGORIES
        )
    }

    var amountText by remember { mutableStateOf("") }
    var selectedCategory by remember(localCategories) {
        mutableStateOf(localCategories.firstOrNull() ?: "Other")
    }
    var isCategoryDropdownExpanded by remember { mutableStateOf(false) }
    var showAddCategoryDialog by remember { mutableStateOf(false) }
    var newCategoryInput by remember { mutableStateOf("") }
    var categoryToDelete by remember { mutableStateOf<String?>(null) }

    var note by remember { mutableStateOf("") }
    var selectedPaymentMethod by remember { mutableStateOf(FIXED_PAYMENT_METHODS.firstOrNull() ?: "Cash") }
    var selectedCalendar by remember { mutableStateOf(Calendar.getInstance()) }
    var selectedRecurringFrequency by remember { mutableStateOf("NONE") } // "NONE", "DAILY", "WEEKLY", "MONTHLY"
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy  hh:mm a", Locale.getDefault()) }

    // Dialog for adding a new custom category
    if (showAddCategoryDialog) {
        val previewColor = remember(newCategoryInput, localCategories) {
            val name = newCategoryInput.trim().ifEmpty { "New Category" }
            CategoryColorHelper.getColor(name, localCategories + name)
        }

        AlertDialog(
            onDismissRequest = {
                showAddCategoryDialog = false
                newCategoryInput = ""
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Category,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text("Add Custom Category")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Enter a name for the new expense category:",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newCategoryInput,
                        onValueChange = { newCategoryInput = it },
                        label = { Text("Category Name *") },
                        placeholder = { Text("e.g. Coffee, Gadgets, Gym") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    )

                    // Color indicator preview banner
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(previewColor.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(previewColor)
                        )
                        Text(
                            text = "Assigned graph color for circular charts",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newCategoryInput.trim()
                        if (trimmed.isNotEmpty()) {
                            if (localCategories.none { it.equals(trimmed, ignoreCase = true) }) {
                                localCategories = localCategories + trimmed
                            }
                            selectedCategory = trimmed
                            onAddCategory?.invoke(trimmed)
                            showAddCategoryDialog = false
                            newCategoryInput = ""
                        }
                    },
                    enabled = newCategoryInput.trim().isNotEmpty()
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showAddCategoryDialog = false
                    newCategoryInput = ""
                }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Dialog for confirming removal of a category
    if (categoryToDelete != null) {
        val cat = categoryToDelete!!
        AlertDialog(
            onDismissRequest = { categoryToDelete = null },
            title = { Text("Remove Category?") },
            text = {
                Text("Are you sure you want to remove \"$cat\" from your category list?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCategory?.invoke(cat)
                        localCategories = localCategories.filter { !it.equals(cat, ignoreCase = true) }
                        if (selectedCategory.equals(cat, ignoreCase = true)) {
                            selectedCategory = localCategories.firstOrNull() ?: "Other"
                        }
                        categoryToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { categoryToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    val insets = rememberWindowInsetsMetrics()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    top = insets.statusBarTop + 8.dp,
                    bottom = insets.navBarBottom + 16.dp,
                    start = 16.dp,
                    end = 16.dp
                )
                .imePadding(),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 500.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.size(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Payments,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Text(
                            text = "Add Expense",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                if (errorMessage != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage.orEmpty(),
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }

                // Amount Input
                OutlinedTextField(
                    value = amountText,
                    onValueChange = {
                        if (it.isEmpty() || it.matches(Regex("""^\d*\.?\d{0,2}$"""))) {
                            amountText = it
                            errorMessage = null
                        }
                    },
                    label = { Text("Amount (₱) *") },
                    placeholder = { Text("0.00") },
                    prefix = { Text("₱ ", fontWeight = FontWeight.Bold) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("expense_amount_input"),
                    shape = RoundedCornerShape(12.dp)
                )

                // Category Section Header with quick "+ Add Category" button
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Category *",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = {
                                newCategoryInput = ""
                                showAddCategoryDialog = true
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddCircleOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "+ Add Category",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    // Category Dropdown Box
                    ExposedDropdownMenuBox(
                        expanded = isCategoryDropdownExpanded,
                        onExpandedChange = { isCategoryDropdownExpanded = !isCategoryDropdownExpanded },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val currentCategoryColor = CategoryColorHelper.getColor(selectedCategory, localCategories)
                        OutlinedTextField(
                            value = selectedCategory,
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = isCategoryDropdownExpanded)
                            },
                            leadingIcon = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(start = 12.dp, end = 4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(CircleShape)
                                            .background(currentCategoryColor)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = when (selectedCategory.lowercase(Locale.getDefault())) {
                                            "food & dining", "food", "dining" -> Icons.Default.Restaurant
                                            "groceries", "grocery" -> Icons.Default.LocalGroceryStore
                                            "transportation", "transport", "commute" -> Icons.Default.DirectionsCar
                                            "housing & rent", "rent", "housing" -> Icons.Default.Home
                                            "bills & utilities", "utilities", "bills" -> Icons.Default.Bolt
                                            "subscriptions" -> Icons.Default.Subscriptions
                                            "shopping", "personal" -> Icons.Default.ShoppingBag
                                            "health & fitness", "health", "fitness" -> Icons.Default.Favorite
                                            "entertainment" -> Icons.Default.Movie
                                            "education" -> Icons.Default.School
                                            "travel" -> Icons.Default.Flight
                                            "personal care" -> Icons.Default.Spa
                                            else -> Icons.AutoMirrored.Filled.Label
                                        },
                                        contentDescription = null,
                                        tint = currentCategoryColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable, true)
                                .testTag("expense_category_selector"),
                            shape = RoundedCornerShape(12.dp)
                        )

                        ExposedDropdownMenu(
                            expanded = isCategoryDropdownExpanded,
                            onDismissRequest = { isCategoryDropdownExpanded = false }
                        ) {
                            localCategories.forEach { category ->
                                val categoryColor = CategoryColorHelper.getColor(category, localCategories)
                                DropdownMenuItem(
                                    text = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = category,
                                                fontWeight = if (category == selectedCategory) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (localCategories.size > 1) {
                                                IconButton(
                                                    onClick = {
                                                        categoryToDelete = category
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.DeleteOutline,
                                                        contentDescription = "Remove $category",
                                                        tint = MaterialTheme.colorScheme.error.copy(alpha = 0.7f),
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    onClick = {
                                        selectedCategory = category
                                        isCategoryDropdownExpanded = false
                                    },
                                    leadingIcon = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(12.dp)
                                                    .clip(CircleShape)
                                                    .background(categoryColor)
                                            )
                                            val icon = when (category.lowercase(Locale.getDefault())) {
                                                "food & dining", "food", "dining" -> Icons.Default.Restaurant
                                                "groceries", "grocery" -> Icons.Default.LocalGroceryStore
                                                "transportation", "transport", "commute" -> Icons.Default.DirectionsCar
                                                "housing & rent", "rent", "housing" -> Icons.Default.Home
                                                "bills & utilities", "utilities", "bills" -> Icons.Default.Bolt
                                                "subscriptions" -> Icons.Default.Subscriptions
                                                "shopping", "personal" -> Icons.Default.ShoppingBag
                                                "health & fitness", "health", "fitness" -> Icons.Default.Favorite
                                                "entertainment" -> Icons.Default.Movie
                                                "education" -> Icons.Default.School
                                                "travel" -> Icons.Default.Flight
                                                "personal care" -> Icons.Default.Spa
                                                else -> Icons.AutoMirrored.Filled.Label
                                            }
                                            Icon(icon, contentDescription = null, tint = categoryColor, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                )
                            }

                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "+ Add New Category...",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                },
                                onClick = {
                                    isCategoryDropdownExpanded = false
                                    newCategoryInput = ""
                                    showAddCategoryDialog = true
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.AddCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            )
                        }
                    }
                }

                // Payment Method Selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Payment Method",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FIXED_PAYMENT_METHODS.forEach { method ->
                            val isSelected = selectedPaymentMethod.equals(method, ignoreCase = true)
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedPaymentMethod = method },
                                label = {
                                    Text(
                                        method,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                },
                                leadingIcon = {
                                    val icon = when (method.lowercase(Locale.getDefault())) {
                                        "cash" -> Icons.Default.AttachMoney
                                        "card" -> Icons.Default.CreditCard
                                        "bdo" -> Icons.Default.AccountBalance
                                        "gotyme" -> Icons.Default.Savings
                                        "maya" -> Icons.Default.QrCodeScanner
                                        "gcash" -> Icons.Default.AccountBalanceWallet
                                        else -> Icons.Default.Payment
                                    }
                                    Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                }
                            )
                        }
                    }
                }

                // Optional Note
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("e.g. Lunch with team") },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                // Date and Time (Defaults to now, editable)
                OutlinedTextField(
                    value = dateFormat.format(selectedCalendar.time),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Date & Time") },
                    leadingIcon = {
                        Icon(Icons.Default.Event, contentDescription = null)
                    },
                    trailingIcon = {
                        IconButton(onClick = {
                            val c = selectedCalendar
                            DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            val newCal = Calendar.getInstance().apply {
                                                set(year, month, dayOfMonth, hourOfDay, minute)
                                            }
                                            selectedCalendar = newCal
                                        },
                                        c.get(Calendar.HOUR_OF_DAY),
                                        c.get(Calendar.MINUTE),
                                        false
                                    ).show()
                                },
                                c.get(Calendar.YEAR),
                                c.get(Calendar.MONTH),
                                c.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        }) {
                            Icon(Icons.Default.EditCalendar, contentDescription = "Edit Date & Time")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val c = selectedCalendar
                            DatePickerDialog(
                                context,
                                { _, year, month, dayOfMonth ->
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            val newCal = Calendar.getInstance().apply {
                                                set(year, month, dayOfMonth, hourOfDay, minute)
                                            }
                                            selectedCalendar = newCal
                                        },
                                        c.get(Calendar.HOUR_OF_DAY),
                                        c.get(Calendar.MINUTE),
                                        false
                                    ).show()
                                },
                                c.get(Calendar.YEAR),
                                c.get(Calendar.MONTH),
                                c.get(Calendar.DAY_OF_MONTH)
                            ).show()
                        },
                    shape = RoundedCornerShape(12.dp)
                )

                // Recurring Schedule Selector
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.Repeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            "Recurring Log (Auto-Repeats)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        listOf(
                            "NONE" to "One-time",
                            "DAILY" to "Daily",
                            "WEEKLY" to "Weekly",
                            "MONTHLY" to "Monthly"
                        ).forEach { (freqKey, freqLabel) ->
                            val isSelected = selectedRecurringFrequency == freqKey
                            FilterChip(
                                selected = isSelected,
                                onClick = { selectedRecurringFrequency = freqKey },
                                label = {
                                    Text(
                                        freqLabel,
                                        fontSize = 10.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(28.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    if (selectedRecurringFrequency != "NONE") {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(12.dp))
                                Text(
                                    text = when (selectedRecurringFrequency) {
                                        "DAILY" -> "Auto-logged every day at ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(selectedCalendar.time)}"
                                        "WEEKLY" -> "Auto-logged every ${SimpleDateFormat("EEEE 'at' hh:mm a", Locale.getDefault()).format(selectedCalendar.time)}"
                                        else -> "Auto-logged monthly on day ${selectedCalendar.get(Calendar.DAY_OF_MONTH)} at ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(selectedCalendar.time)}"
                                    },
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = {
                            val parsedAmount = amountText.toDoubleOrNull()
                            if (parsedAmount == null || parsedAmount <= 0.0) {
                                errorMessage = "Please enter a valid amount greater than 0."
                                return@Button
                            }
                            onSave(
                                parsedAmount,
                                selectedCategory,
                                note.trim(),
                                selectedPaymentMethod,
                                selectedCalendar.time,
                                selectedRecurringFrequency
                            )
                        },
                        modifier = Modifier
                            .weight(1.3f)
                            .testTag("save_expense_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save Expense", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
}
