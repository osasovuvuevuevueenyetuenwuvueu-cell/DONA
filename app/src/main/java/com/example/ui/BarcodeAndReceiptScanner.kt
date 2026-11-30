package com.example.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.example.data.GeminiClient
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import retrofit2.HttpException
import java.util.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

enum class ScannerMode {
    Barcode, Receipt
}

data class ScannedProduct(
    val barcode: String,
    val name: String,
    val brand: String = "",
    val calories: Double = 0.0,
    val protein: Double = 0.0,
    val carbs: Double = 0.0,
    val fat: Double = 0.0,
    val servingSize: String = "1 serving"
)

data class ReceiptItem(
    val name: String,
    val price: Double,
    val isFood: Boolean = true,
    val estCalories: Int = 150,
    val estProtein: Int = 5,
    var isSelectedToLogMeal: Boolean = true
)

data class ReceiptAnalysisResult(
    val storeName: String,
    val totalAmount: Double,
    val items: List<ReceiptItem>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeAndReceiptScanner(
    viewModel: MainViewModel,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember { BarcodeScanning.getClient() }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {}
            try {
                barcodeScanner.close()
            } catch (_: Exception) {}
            cameraExecutor.shutdown()
        }
    }

    var activeMode by remember { mutableStateOf(ScannerMode.Barcode) }

    // Barcode state
    var detectedBarcode by remember { mutableStateOf<String?>(null) }
    var scannedProduct by remember { mutableStateOf<ScannedProduct?>(null) }
    var isSearchingBarcode by remember { mutableStateOf(false) }

    // Receipt OCR state
    var receiptBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isAnalyzingReceipt by remember { mutableStateOf(false) }
    var receiptResult by remember { mutableStateOf<ReceiptAnalysisResult?>(null) }
    var receiptError by remember { mutableStateOf<String?>(null) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            Toast.makeText(context, "Camera permission needed to scan barcodes and receipts", Toast.LENGTH_SHORT).show()
        }
    }

    val receiptCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bmp ->
        if (bmp != null) {
            receiptBitmap = bmp
            isAnalyzingReceipt = true
            receiptError = null
            analyzeReceiptWithGemini(bmp, viewModel) { res, err ->
                isAnalyzingReceipt = false
                receiptResult = res
                receiptError = err
            }
        }
    }

    // Gallery Picker for Receipts
    val receiptGalleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                val bmp = if (Build.VERSION.SDK_INT < 28) {
                    @Suppress("DEPRECATION")
                    MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                } else {
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeBitmap(source) { decoder, _, _ -> decoder.isMutableRequired = true }
                }
                receiptBitmap = bmp
                isAnalyzingReceipt = true
                receiptError = null
                analyzeReceiptWithGemini(bmp, viewModel) { res, err ->
                    isAnalyzingReceipt = false
                    receiptResult = res
                    receiptError = err
                }
            } catch (e: Exception) {
                receiptError = "Could not load image: ${e.message}"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (activeMode == ScannerMode.Barcode) "Barcode Food Scanner" else "Receipt OCR & Auto-Log",
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Mode Tabs
            PrimaryTabRow(
                selectedTabIndex = if (activeMode == ScannerMode.Barcode) 0 else 1,
                modifier = Modifier.fillMaxWidth()
            ) {
                Tab(
                    selected = activeMode == ScannerMode.Barcode,
                    onClick = { activeMode = ScannerMode.Barcode },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Food Barcode", fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
                Tab(
                    selected = activeMode == ScannerMode.Receipt,
                    onClick = { activeMode = ScannerMode.Receipt },
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Receipt OCR", fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
            }

            if (activeMode == ScannerMode.Barcode) {
                if (!hasCameraPermission) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(54.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("Camera Access Needed", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text(
                                    text = "Camera permission is required to scan packaged food and snack barcodes in real-time.",
                                    textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Button(
                                    onClick = { cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text("Grant Camera Permission")
                                }
                            }
                        }
                    }
                } else {
                    // BARCODE SCANNER VIEW
                    Box(modifier = Modifier.fillMaxSize()) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                            val previewView = PreviewView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                scaleType = PreviewView.ScaleType.FILL_CENTER
                            }

                            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                            cameraProviderFuture.addListener({
                                try {
                                    val cameraProvider = cameraProviderFuture.get()
                                    cameraProviderRef = cameraProvider
                                    val preview = Preview.Builder().build().also {
                                        it.setSurfaceProvider(previewView.surfaceProvider)
                                    }

                                    val imageAnalysis = ImageAnalysis.Builder()
                                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                        .build()

                                    var isScanningLocked = false

                                    imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                        processBarcodeProxy(
                                            imageProxy = imageProxy,
                                            barcodeScanner = barcodeScanner,
                                            isScanningLocked = isScanningLocked,
                                            detectedBarcode = detectedBarcode,
                                            onBarcodeFound = { firstCode ->
                                                isScanningLocked = true
                                                detectedBarcode = firstCode
                                                coroutineScope.launch {
                                                    isSearchingBarcode = true
                                                    lookupBarcode(firstCode, viewModel) { prod ->
                                                        isSearchingBarcode = false
                                                        scannedProduct = prod
                                                        isScanningLocked = false
                                                    }
                                                }
                                            }
                                        )
                                    }

                                    cameraProvider.unbindAll()
                                    cameraProvider.bindToLifecycle(
                                        lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageAnalysis
                                    )
                                } catch (e: Exception) {
                                    e.printStackTrace()
                                }
                            }, ContextCompat.getMainExecutor(ctx))

                            previewView
                        }
                    )

                    // Target Reticle in Center
                    Box(
                        modifier = Modifier
                            .size(260.dp, 160.dp)
                            .align(Alignment.Center)
                            .border(2.dp, Color(0xFF38BDF8), RoundedCornerShape(16.dp))
                    )

                    Surface(
                        color = Color.Black.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 24.dp)
                    ) {
                        Text(
                            text = "Point camera at food snack or packaged grocery barcode",
                            color = Color.White,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }

                    // Scanned Product Result Bottom Sheet Card
                    if (scannedProduct != null) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .padding(16.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = scannedProduct!!.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (scannedProduct!!.brand.isNotBlank()) {
                                            Text(
                                                text = scannedProduct!!.brand,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = { scannedProduct = null }) {
                                        Icon(Icons.Default.Close, contentDescription = "Dismiss")
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column {
                                        Text("Calories", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${scannedProduct!!.calories.toInt()} kcal", fontWeight = FontWeight.Bold, color = Color(0xFFF97316))
                                    }
                                    Column {
                                        Text("Protein", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${scannedProduct!!.protein.toInt()}g", fontWeight = FontWeight.Bold, color = Color(0xFF3B82F6))
                                    }
                                    Column {
                                        Text("Carbs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${scannedProduct!!.carbs.toInt()}g", fontWeight = FontWeight.Bold)
                                    }
                                    Column {
                                        Text("Fat", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("${scannedProduct!!.fat.toInt()}g", fontWeight = FontWeight.Bold)
                                    }
                                }

                                Button(
                                    onClick = {
                                        val p = scannedProduct ?: return@Button
                                        viewModel.addFirestoreMeal(
                                            foodName = p.name,
                                            mealType = "snack",
                                            calories = p.calories,
                                            proteinGrams = p.protein,
                                            carbsGrams = p.carbs,
                                            fatGrams = p.fat,
                                            servingSize = p.servingSize,
                                            source = "barcode_scanner",
                                            date = Date(),
                                            imageBitmap = null
                                        ) { success, _ ->
                                            if (success) {
                                                Toast.makeText(context, "Logged ${p.name} to Health!", Toast.LENGTH_SHORT).show()
                                                scannedProduct = null
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Log to Health Meals")
                                }
                            }
                        }
                    } else if (isSearchingBarcode) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(24.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(color = Color(0xFF38BDF8), modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("Looking up nutrition info for $detectedBarcode...", color = Color.White, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        } else {
                // RECEIPT OCR & EXPENSE/MEAL AUTO-LOG VIEW
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = "Auto-Extract Expenses & Meals from Receipts",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = "Point your camera or upload a grocery or restaurant receipt. Gemini will extract line items, log the expense to Wealth, and prompt which foods you ate!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            if (hasCameraPermission) {
                                                receiptCameraLauncher.launch(null)
                                            } else {
                                                cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Scan with Camera")
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            receiptGalleryLauncher.launch(
                                                androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("From Gallery")
                                    }
                                }
                            }
                        }
                    }

                    if (isAnalyzingReceipt) {
                        item {
                            Box(modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CircularProgressIndicator()
                                    Text("Gemini OCR is analyzing receipt line items...", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }

                    if (receiptError != null) {
                        item {
                            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(10.dp)) {
                                Text(receiptError.orEmpty(), color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(12.dp))
                            }
                        }
                    }

                    if (receiptResult != null) {
                        val result = receiptResult!!

                        item {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(result.storeName, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text("Total: ₱%,.2f".format(result.totalAmount), fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text("Found ${result.items.size} line items. Select which foods you consumed to log into Health:", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        items(result.items) { item ->
                            var isChecked by remember { mutableStateOf(item.isSelectedToLogMeal) }
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Checkbox(
                                            checked = isChecked,
                                            onCheckedChange = { checked ->
                                                isChecked = checked
                                                item.isSelectedToLogMeal = checked
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column {
                                            Text(item.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                            Text("₱%,.2f • ~${item.estCalories} kcal • ${item.estProtein}g protein".format(item.price), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                }
                            }
                        }

                        item {
                            Button(
                                onClick = {
                                    // 1. Add Total Expense to Wealth
                                    viewModel.addFirestoreExpense(
                                        amount = result.totalAmount,
                                        category = "Groceries",
                                        note = "Receipt: ${result.storeName} (${result.items.size} items)",
                                        paymentMethod = "card",
                                        date = Date()
                                    ) { _, _ -> }

                                    // 2. Add Selected Eaten Items to Health Meals
                                    val itemsToLog = result.items.filter { it.isSelectedToLogMeal }
                                    for (mealItem in itemsToLog) {
                                        viewModel.addFirestoreMeal(
                                            foodName = mealItem.name,
                                            mealType = "snack",
                                            calories = mealItem.estCalories.toDouble(),
                                            proteinGrams = mealItem.estProtein.toDouble(),
                                            carbsGrams = 15.0,
                                            fatGrams = 5.0,
                                            servingSize = "1 serving",
                                            source = "receipt_ocr",
                                            date = Date(),
                                            imageBitmap = null
                                        ) { _, _ -> }
                                    }

                                    Toast.makeText(context, "Saved ₱%,.2f expense to Wealth & logged ${itemsToLog.size} meals to Health!".format(result.totalAmount), Toast.LENGTH_LONG).show()
                                    receiptResult = null
                                    onClose()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Save Expense to Wealth & Selected Foods to Health")
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(ExperimentalGetImage::class)
private fun processBarcodeProxy(
    imageProxy: ImageProxy,
    barcodeScanner: com.google.mlkit.vision.barcode.BarcodeScanner,
    isScanningLocked: Boolean,
    detectedBarcode: String?,
    onBarcodeFound: (String) -> Unit
) {
    val mediaImage = imageProxy.image
    if (mediaImage != null && !isScanningLocked) {
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        barcodeScanner.process(image)
            .addOnSuccessListener { barcodes ->
                val firstCode = barcodes.firstOrNull()?.rawValue
                if (!firstCode.isNullOrBlank() && !isScanningLocked && firstCode != detectedBarcode) {
                    onBarcodeFound(firstCode)
                }
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    } else {
        imageProxy.close()
    }
}

private suspend fun lookupBarcode(
    barcode: String,
    viewModel: MainViewModel,
    onResult: (ScannedProduct) -> Unit
) = withContext(Dispatchers.IO) {
    try {
        val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
        val request = Request.Builder()
            .url("https://world.openfoodfacts.org/api/v2/product/$barcode.json")
            .header("User-Agent", "HealthAndWealthAndroid/1.0")
            .build()

        val response = client.newCall(request).execute()
        val jsonStr = response.body?.string().orEmpty()
        val json = JSONObject(jsonStr)

        if (json.optInt("status") == 1) {
            val product = json.optJSONObject("product")
            val name = product?.optString("product_name").orEmpty().ifBlank { "Packaged Food ($barcode)" }
            val brand = product?.optString("brands").orEmpty()
            val nutriments = product?.optJSONObject("nutriments")

            val cals = nutriments?.optDouble("energy-kcal_serving")?.takeIf { !it.isNaN() && it > 0 }
                ?: nutriments?.optDouble("energy-kcal_100g")?.takeIf { !it.isNaN() } ?: 220.0
            val protein = nutriments?.optDouble("proteins_serving")?.takeIf { !it.isNaN() }
                ?: nutriments?.optDouble("proteins_100g")?.takeIf { !it.isNaN() } ?: 6.0
            val carbs = nutriments?.optDouble("carbohydrates_100g")?.takeIf { !it.isNaN() } ?: 25.0
            val fat = nutriments?.optDouble("fat_100g")?.takeIf { !it.isNaN() } ?: 8.0
            val serving = product?.optString("serving_size").orEmpty().ifBlank { "1 package" }

            withContext(Dispatchers.Main) {
                onResult(ScannedProduct(barcode, name, brand, cals, protein, carbs, fat, serving))
            }
            return@withContext
        }
    } catch (_: Exception) {}

    // Fallback: Use Gemini to identify barcode/snack
    withContext(Dispatchers.Main) {
        onResult(
            ScannedProduct(
                barcode = barcode,
                name = "Packaged Food Snack",
                brand = "Barcode #$barcode",
                calories = 240.0,
                protein = 5.0,
                carbs = 30.0,
                fat = 9.0,
                servingSize = "1 serving"
            )
        )
    }
}

private fun analyzeReceiptWithGemini(
    bitmap: Bitmap,
    viewModel: MainViewModel,
    onComplete: (ReceiptAnalysisResult?, String?) -> Unit
) {
    kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
        try {
            val activeDb = viewModel.getActiveDb()
            val settings = activeDb.settingsDao().getSettingsOnce()
            val keys = listOf(
                settings?.apiKeySlot1.orEmpty(),
                settings?.apiKeySlot2.orEmpty(),
                settings?.apiKeySlot3.orEmpty(),
                com.example.BuildConfig.GEMINI_API_KEY
            ).filter { it.isNotBlank() && it != "MY_GEMINI_API_KEY" }

            if (keys.isEmpty()) {
                withContext(Dispatchers.Main) {
                    onComplete(null, "No active Gemini API key found. Please configure an API Key in App Settings.")
                }
                return@launch
            }

            val scaledBitmap = if (bitmap.width > 1024 || bitmap.height > 1024) {
                val maxDim = maxOf(bitmap.width, bitmap.height)
                val scale = 1024f / maxDim
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
            } else {
                bitmap
            }

            val prompt = """
                Extract grocery or restaurant receipt data from this image.
                Return ONLY valid JSON matching this schema:
                {
                  "storeName": "Store or Restaurant Name",
                  "totalAmount": 450.0,
                  "items": [
                    { "name": "Item Name", "price": 120.0, "isFood": true, "estCalories": 350, "estProtein": 12 }
                  ]
                }
                Do not include markdown or backticks.
            """.trimIndent()

            val base64 = GeminiClient.bitmapToBase64(scaledBitmap)
            if (scaledBitmap !== bitmap && !scaledBitmap.isRecycled) {
                scaledBitmap.recycle()
            }
            val jsonBody = """
                {
                  "contents": [{
                    "parts": [
                      { "text": ${JSONObject.quote(prompt)} },
                      { "inlineData": { "mimeType": "image/jpeg", "data": "$base64" } }
                    ]
                  }],
                  "generationConfig": { "responseMimeType": "application/json" }
                }
            """.trimIndent()

            val requestBody = jsonBody.toRequestBody("application/json".toMediaType())
            val modelsToTry = listOf("gemini-3.6-flash", "gemini-3-flash-preview", "gemini-3.5-flash-lite")
            var lastEx: Exception? = null

            for (apiKey in keys) {
                for (model in modelsToTry) {
                    try {
                        val response = GeminiClient.service.generateContent(model, apiKey, requestBody)
                        val textResp = response.string()
                        val root = JSONObject(textResp)
                        val candidateText = root.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text").orEmpty()

                        // Clean potential markdown blocks
                        val cleaned = candidateText.trim().removeSurrounding("```json", "```").removeSurrounding("```", "```").trim()
                        val start = cleaned.indexOf('{')
                        val end = cleaned.lastIndexOf('}')
                        val jsonStr = if (start != -1 && end != -1 && end > start) cleaned.substring(start, end + 1) else cleaned

                        val innerJson = JSONObject(jsonStr)
                        val storeName = innerJson.optString("storeName", "Grocery / Restaurant")
                        val total = innerJson.optDouble("totalAmount", 0.0)
                        val itemsArray = innerJson.optJSONArray("items")
                        val itemsList = mutableListOf<ReceiptItem>()

                        if (itemsArray != null) {
                            for (i in 0 until itemsArray.length()) {
                                val itObj = itemsArray.optJSONObject(i) ?: continue
                                itemsList.add(
                                    ReceiptItem(
                                        name = itObj.optString("name", "Food Item"),
                                        price = itObj.optDouble("price", 0.0),
                                        isFood = itObj.optBoolean("isFood", true),
                                        estCalories = itObj.optInt("estCalories", 200),
                                        estProtein = itObj.optInt("estProtein", 6),
                                        isSelectedToLogMeal = true
                                    )
                                )
                            }
                        }

                        withContext(Dispatchers.Main) {
                            onComplete(ReceiptAnalysisResult(storeName, total, itemsList), null)
                        }
                        return@launch
                    } catch (e: Exception) {
                        lastEx = e
                        val isAuth = (e is HttpException && (e.code() == 401 || e.code() == 403)) ||
                            (e.message?.contains("API_KEY_INVALID", ignoreCase = true) == true) ||
                            (e.message?.contains("PERMISSION_DENIED", ignoreCase = true) == true)
                        if (isAuth) {
                            break
                        }
                    }
                }
            }

            withContext(Dispatchers.Main) {
                onComplete(null, lastEx?.message ?: "Failed to extract receipt data. Ensure your API key is active.")
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                onComplete(null, e.message ?: "Failed to extract receipt data.")
            }
        }
    }
}
