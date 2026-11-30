package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.data.Expense
import com.example.data.FoodLog
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBackupScreen(
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val displayFormat = remember { SimpleDateFormat("MMMM yyyy", Locale.getDefault()) }

    var isExporting by remember { mutableStateOf(false) }

    val totalSpend = remember(expenses) { expenses.sumOf { it.amount } }
    val totalCalories = remember(foodLogs) { foodLogs.sumOf { it.calories } }
    val totalProtein = remember(foodLogs) { foodLogs.sumOf { it.protein } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Export & Cloud Backup", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("PDF, CSV & Google Sheets", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            contentPadding = PaddingValues(vertical = 16.dp)
        ) {
            // Overview Stats Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Exportable Data Summary", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("All-time data currently available on your device & linked account:", style = MaterialTheme.typography.bodySmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Expenses Logged: ${expenses.size} (₱%,.0f)".format(totalSpend), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text("Meals Logged: ${foodLogs.size}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            // Option 1: PDF Report (Printable for Nutritionist / Financial Review)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.PictureAsPdf, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Printable PDF Report", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Formatted review for financial coach or nutritionist", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Text(
                            text = "Generates a clean, beautifully styled PDF document with spending breakdowns by category, daily nutrition charts, and food ROI metrics.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Button(
                            onClick = {
                                generateAndPrintPdf(context, expenses, foodLogs, totalSpend, totalCalories, totalProtein, dateFormat)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                        ) {
                            Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Generate & Save as PDF")
                        }
                    }
                }
            }

            // Option 2: Full CSV Export (Google Sheets & Excel)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.TableChart, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("CSV Spreadsheets Export", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Compatible with Google Sheets, Excel & Numbers", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    exportCsvFile(context, "expenses_export.csv", generateExpensesCsv(expenses, dateFormat))
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Expenses CSV", fontSize = 11.sp)
                            }

                            OutlinedButton(
                                onClick = {
                                    exportCsvFile(context, "nutrition_meals_export.csv", generateMealsCsv(foodLogs, dateFormat))
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Meals CSV", fontSize = 11.sp)
                            }
                        }

                        Button(
                            onClick = {
                                val combinedCsv = generateCombinedRoiCsv(expenses, foodLogs, dateFormat)
                                exportCsvFile(context, "health_wealth_cross_analytics.csv", combinedCsv)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Export Combined Cross-Analytics CSV")
                        }
                    }
                }
            }

            // Option 3: Quick Google Sheets Clipboard Sync
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text("Google Sheets Quick Sync", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text("Instant copy-paste format for spreadsheet import", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Text(
                            text = "Copies tab-delimited values (TSV) directly to your clipboard. You can paste directly into any Google Sheet on mobile or desktop.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = {
                                val tsv = generateExpensesTsv(expenses, dateFormat)
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("Health & Wealth Data", tsv)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Copied expenses to clipboard for Google Sheets!", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.CopyAll, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Copy Formatted Google Sheets Table")
                        }
                    }
                }
            }
        }
    }
}

private fun exportCsvFile(context: Context, filename: String, content: String) {
    try {
        val exportDir = File(context.cacheDir, "exports")
        if (!exportDir.exists()) exportDir.mkdirs()

        val file = File(exportDir, filename)
        FileOutputStream(file).use { out ->
            out.write(content.toByteArray(Charsets.UTF_8))
        }

        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Health & Wealth Data Export - $filename")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        context.startActivity(Intent.createChooser(intent, "Share or Open in Google Sheets"))
    } catch (e: Exception) {
        Toast.makeText(context, "Export error: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun generateExpensesCsv(expenses: List<Expense>, dateFormat: SimpleDateFormat): String {
    val sb = StringBuilder()
    sb.append("ID,Date,Category,Amount (PHP),Notes\n")
    for (exp in expenses) {
        val dateStr = dateFormat.format(Date(exp.timestamp))
        val safeNote = exp.notes.replace("\"", "\"\"")
        sb.append("${exp.id},\"$dateStr\",\"${exp.purpose}\",${exp.amount},\"$safeNote\"\n")
    }
    return sb.toString()
}

private fun generateExpensesTsv(expenses: List<Expense>, dateFormat: SimpleDateFormat): String {
    val sb = StringBuilder()
    sb.append("Date\tCategory\tAmount (PHP)\tNote\n")
    for (exp in expenses) {
        val dateStr = dateFormat.format(Date(exp.timestamp))
        sb.append("$dateStr\t${exp.purpose}\t${exp.amount}\t${exp.notes}\n")
    }
    return sb.toString()
}

private fun generateMealsCsv(foodLogs: List<FoodLog>, dateFormat: SimpleDateFormat): String {
    val sb = StringBuilder()
    sb.append("ID,Date,Food Name,Calories (kcal),Protein (g),Summary / Ingredients\n")
    for (meal in foodLogs) {
        val dateStr = dateFormat.format(Date(meal.timestamp))
        val safeSummary = meal.summary.replace("\"", "\"\"").replace("\n", " | ")
        sb.append("${meal.id},\"$dateStr\",\"${meal.name}\",${meal.calories},${meal.protein},\"$safeSummary\"\n")
    }
    return sb.toString()
}

private fun generateCombinedRoiCsv(
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    dateFormat: SimpleDateFormat
): String {
    val sb = StringBuilder()
    sb.append("Date,Total Spend (PHP),Food Spend (PHP),Total Calories (kcal),Total Protein (g),Cost per g Protein (PHP),Cost per 1000 kcal (PHP)\n")

    // Group by day
    val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    val expensesByDay = expenses.groupBy { dayFormat.format(Date(it.timestamp)) }
    val mealsByDay = foodLogs.groupBy { dayFormat.format(Date(it.timestamp)) }

    val allDays = (expensesByDay.keys + mealsByDay.keys).sortedDescending()

    for (day in allDays) {
        val dayExpenses = expensesByDay[day].orEmpty()
        val dayMeals = mealsByDay[day].orEmpty()

        val totalSpend = dayExpenses.sumOf { it.amount }
        val foodSpend = dayExpenses.filter { it.purpose.contains("Food", true) || it.purpose.contains("Groceries", true) }.sumOf { it.amount }
        val totalCals = dayMeals.sumOf { it.calories }
        val totalProtein = dayMeals.sumOf { it.protein }

        val costPerG = if (totalProtein > 0) foodSpend / totalProtein else 0.0
        val costPer1k = if (totalCals > 0) (foodSpend / totalCals) * 1000.0 else 0.0

        sb.append("%s,%.2f,%.2f,%d,%d,%.2f,%.2f\n".format(
            day,
            totalSpend,
            foodSpend,
            totalCals,
            totalProtein,
            costPerG,
            costPer1k
        ))
    }
    return sb.toString()
}

private fun generateAndPrintPdf(
    context: Context,
    expenses: List<Expense>,
    foodLogs: List<FoodLog>,
    totalSpend: Double,
    totalCalories: Int,
    totalProtein: Int,
    dateFormat: SimpleDateFormat
) {
    try {
        val categoryBreakdown = expenses.groupBy { it.purpose }
            .mapValues { it.value.sumOf { exp -> exp.amount } }

        val htmlContent = buildString {
            append("<!DOCTYPE html><html><head><meta charset='utf-8'>")
            append("<style>")
            append("body { font-family: sans-serif; margin: 24px; color: #1e293b; }")
            append("h1 { color: #0f172a; margin-bottom: 4px; }")
            append(".subtitle { color: #64748b; font-size: 14px; margin-bottom: 24px; }")
            append(".metrics { display: flex; gap: 16px; margin-bottom: 24px; }")
            append(".card { flex: 1; padding: 14px; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 8px; }")
            append(".card-title { font-size: 12px; color: #64748b; text-transform: uppercase; }")
            append(".card-value { font-size: 20px; font-weight: bold; margin-top: 4px; color: #0284c7; }")
            append("table { width: 100%; border-collapse: collapse; margin-top: 16px; font-size: 13px; }")
            append("th, td { padding: 8px 12px; text-align: left; border-bottom: 1px solid #e2e8f0; }")
            append("th { background: #f1f5f9; color: #475569; }")
            append(".badge { padding: 3px 8px; border-radius: 4px; font-size: 11px; font-weight: bold; }")
            append("</style></head><body>")

            append("<h1>Health & Wealth • Monthly Report</h1>")
            append("<div class='subtitle'>Generated on ${dateFormat.format(Date())}</div>")

            // Metrics Cards
            append("<div class='metrics'>")
            append("<div class='card'><div class='card-title'>Total Expenses</div><div class='card-value'>₱%,.2f</div></div>".format(totalSpend))
            append("<div class='card'><div class='card-title'>Total Calories</div><div class='card-value' style='color:#ea580c;'>%,d kcal</div></div>".format(totalCalories))
            append("<div class='card'><div class='card-title'>Total Protein</div><div class='card-value' style='color:#16a34a;'>%,d g</div></div>".format(totalProtein))
            append("</div>")

            // Category breakdown table
            append("<h3>Expense Categories Breakdown</h3>")
            append("<table><tr><th>Category</th><th>Total Spent</th><th>Percentage</th></tr>")
            for ((cat, amt) in categoryBreakdown) {
                val pct = if (totalSpend > 0) (amt / totalSpend) * 100 else 0.0
                append("<tr><td>$cat</td><td>₱%,.2f</td><td>%.1f%%</td></tr>".format(amt, pct))
            }
            append("</table>")

            // Recent Food Logs table
            append("<h3>Recent Nutrition Logs</h3>")
            append("<table><tr><th>Date</th><th>Food Name</th><th>Calories</th><th>Protein</th></tr>")
            for (meal in foodLogs.take(15)) {
                append("<tr><td>${dateFormat.format(Date(meal.timestamp))}</td><td>${meal.name}</td><td>${meal.calories} kcal</td><td>${meal.protein}g</td></tr>")
            }
            append("</table>")

            append("</body></html>")
        }

        val webView = WebView(context)
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                val printAdapter = webView.createPrintDocumentAdapter("Health_Wealth_Report")
                printManager?.print("Health & Wealth Report", printAdapter, PrintAttributes.Builder().build())
            }
        }
        webView.loadDataWithBaseURL(null, htmlContent, "text/html", "UTF-8", null)
    } catch (e: Exception) {
        Toast.makeText(context, "Print error: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
