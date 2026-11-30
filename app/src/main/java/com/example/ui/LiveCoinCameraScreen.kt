package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.ViewGroup
import android.widget.Toast
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * In-App Live Camera with Real-Time 5-Peso Coin Guide, Wide Frame Mode & Gyroscope Alignment
 */
@Composable
fun LiveCoinCameraScreen(
    onPhotoCaptured: (Bitmap) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val insets = rememberWindowInsetsMetrics()

    var isCapturing by remember { mutableStateOf(false) }
    var isTorchOn by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var isWideFrameMode by remember { mutableStateOf(false) }

    var cameraControl by remember { mutableStateOf<CameraControl?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProviderInstance by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    // Reusable single thread executor for camera captures
    val cameraExecutor: ExecutorService = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
        }
    }

    // Dynamic Frame Scaling Animations (Wide Frame expands box, shrinks coin scale)
    val frameWidthFraction by animateFloatAsState(
        targetValue = if (isWideFrameMode) 0.94f else 0.82f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "frameWidth"
    )
    val frameHeightFraction by animateFloatAsState(
        targetValue = if (isWideFrameMode) 1.25f else 0.82f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "frameHeight"
    )
    val coinRadiusDp by animateFloatAsState(
        targetValue = if (isWideFrameMode) 19f else 32f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "coinRadius"
    )
    val coinOffsetDp by animateFloatAsState(
        targetValue = if (isWideFrameMode) 28f else 48f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
        label = "coinOffset"
    )

    // Track view size and active framing box in screen pixels for pixel-perfect cropping
    var viewWidthPx by remember { mutableFloatStateOf(0f) }
    var viewHeightPx by remember { mutableFloatStateOf(0f) }
    var currentBoxLeftPx by remember { mutableFloatStateOf(0f) }
    var currentBoxTopPx by remember { mutableFloatStateOf(0f) }
    var currentBoxWidthPx by remember { mutableFloatStateOf(0f) }
    var currentBoxHeightPx by remember { mutableFloatStateOf(0f) }

    // Real-Time Tilt / Gyroscope Sensor State
    var tiltDegrees by remember { mutableFloatStateOf(0f) }
    var rollDegrees by remember { mutableFloatStateOf(0f) }
    var pitchDegrees by remember { mutableFloatStateOf(0f) }

    // Pulsing animation for coin guide
    val infiniteTransition = rememberInfiniteTransition(label = "coinGuidePulse")
    val coinPulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )

    // Setup Gyroscope / Gravity sensor listener
    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null) return
                val ax = event.values[0]
                val ay = event.values[1]
                val az = event.values[2]
                val g = sqrt((ax * ax + ay * ay + az * az).toDouble()).toFloat()
                if (g > 0.01f) {
                    // Deviation angle from looking straight down at the plate (0° is perfectly flat looking down)
                    val cosAngle = (abs(az) / g).coerceIn(-1f, 1f)
                    val devAngle = Math.toDegrees(acos(cosAngle.toDouble())).toFloat()
                    tiltDegrees = devAngle
                    pitchDegrees = ay * 5f
                    rollDegrees = ax * 5f
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        if (sensor != null) {
            sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    val isOptimalAngle = tiltDegrees <= 18f
    val isModerateAngle = tiltDegrees in 18.01f..35f

    val angleBadgeColor by animateColorAsState(
        targetValue = when {
            isOptimalAngle -> Color(0xFF10B981) // Crisp Green
            isModerateAngle -> Color(0xFFF59E0B) // Amber
            else -> Color(0xFFEF4444) // Red
        },
        label = "badgeColor"
    )

    // Function to bind/rebind CameraX cleanly whenever lensFacing or preview changes
    fun rebindCamera(provider: ProcessCameraProvider, previewView: PreviewView) {
        try {
            provider.unbindAll()

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
            }

            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            imageCapture = capture

            val cameraSelector = try {
                val targetSelector = CameraSelector.Builder()
                    .requireLensFacing(lensFacing)
                    .build()
                if (provider.hasCamera(targetSelector)) {
                    targetSelector
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
            } catch (_: Exception) {
                CameraSelector.DEFAULT_BACK_CAMERA
            }

            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                cameraSelector,
                preview,
                capture
            )
            cameraControl = camera.cameraControl
            hasFlashUnit = camera.cameraInfo.hasFlashUnit()
            if (!hasFlashUnit) {
                isTorchOn = false
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Camera initialization notice: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    // Trigger rebinding whenever lensFacing changes
    LaunchedEffect(lensFacing, previewViewRef, cameraProviderInstance) {
        val provider = cameraProviderInstance
        val preview = previewViewRef
        if (provider != null && preview != null) {
            rebindCamera(provider, preview)
        }
    }

    DisposableEffect(lifecycleOwner) {
        onDispose {
            try {
                cameraProviderInstance?.unbindAll()
            } catch (_: Exception) {}
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // --- CameraX Preview ---
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    // COMPATIBLE mode uses TextureView which prevents SurfaceView BufferQueue abandoned errors in Compose/Dialogs
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                }
                previewViewRef = previewView

                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    try {
                        val cameraProvider = cameraProviderFuture.get()
                        cameraProviderInstance = cameraProvider
                        rebindCamera(cameraProvider, previewView)
                    } catch (e: Exception) {
                        Toast.makeText(ctx, "Camera error: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            }
        )

        // --- Custom Overlay: Plate Alignment Box & ₱5 Coin Guide & Level Indicator ---
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height

            // Update tracked screen coordinates for cropping
            if (viewWidthPx != canvasW || viewHeightPx != canvasH) {
                viewWidthPx = canvasW
                viewHeightPx = canvasH
            }

            // 1. Plate / Platter Framing Box (Centered with dynamic wide frame scaling)
            val boxW = canvasW * frameWidthFraction
            val boxH = canvasW * frameHeightFraction
            val boxLeft = (canvasW - boxW) / 2f
            val boxTop = (canvasH - boxH) / 2.35f

            currentBoxLeftPx = boxLeft
            currentBoxTopPx = boxTop
            currentBoxWidthPx = boxW
            currentBoxHeightPx = boxH

            // 0. Darkened Scrim outside the framing box (Semi-transparent mask with clear frame cutout)
            val fullScreenPath = Path().apply {
                addRect(Rect(0f, 0f, canvasW, canvasH))
            }
            val frameHolePath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(boxLeft, boxTop, boxLeft + boxW, boxTop + boxH),
                        cornerRadius = CornerRadius(28f, 28f)
                    )
                )
            }
            val scrimPath = Path().apply {
                op(fullScreenPath, frameHolePath, PathOperation.Difference)
            }
            drawPath(path = scrimPath, color = Color(0x99000000)) // 60% darkened mask outside frame

            val strokeColor = if (isOptimalAngle) Color(0xAA10B981) else Color(0x99FFFFFF)
            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 16f), 0f)

            drawRoundRect(
                color = strokeColor,
                topLeft = Offset(boxLeft, boxTop),
                size = Size(boxW, boxH),
                cornerRadius = CornerRadius(28f, 28f),
                style = Stroke(width = 3.dp.toPx(), pathEffect = dashEffect)
            )

            // Corner Accents for Plate Box
            val cornerLen = if (isWideFrameMode) 44f else 36f
            val accentStroke = 5.dp.toPx()
            val accentColor = if (isOptimalAngle) Color(0xFF10B981) else Color(0xFFFFD54F)

            // Top-Left
            drawLine(accentColor, Offset(boxLeft, boxTop), Offset(boxLeft + cornerLen, boxTop), accentStroke)
            drawLine(accentColor, Offset(boxLeft, boxTop), Offset(boxLeft, boxTop + cornerLen), accentStroke)

            // Top-Right
            drawLine(accentColor, Offset(boxLeft + boxW, boxTop), Offset(boxLeft + boxW - cornerLen, boxTop), accentStroke)
            drawLine(accentColor, Offset(boxLeft + boxW, boxTop), Offset(boxLeft + boxW, boxTop + cornerLen), accentStroke)

            // Bottom-Left
            drawLine(accentColor, Offset(boxLeft, boxTop + boxH), Offset(boxLeft + cornerLen, boxTop + boxH), accentStroke)
            drawLine(accentColor, Offset(boxLeft, boxTop + boxH), Offset(boxLeft, boxTop + boxH - cornerLen), accentStroke)

            // Bottom-Right
            drawLine(accentColor, Offset(boxLeft + boxW, boxTop + boxH), Offset(boxLeft + boxW - cornerLen, boxTop + boxH), accentStroke)
            drawLine(accentColor, Offset(boxLeft + boxW, boxTop + boxH), Offset(boxLeft + boxW, boxTop + boxH - cornerLen), accentStroke)

            // 2. Real-Time Spirit Level (Center crosshair / bubble)
            val centerScreen = Offset(boxLeft + boxW / 2f, boxTop + boxH / 2f)
            // Outer fixed target circle
            drawCircle(
                color = Color(0x55FFFFFF),
                radius = 28.dp.toPx(),
                center = centerScreen,
                style = Stroke(width = 1.5.dp.toPx())
            )
            // Level bubble offset by pitch & roll
            val bubbleOffset = Offset(
                x = (centerScreen.x + (rollDegrees * 2.2f)).coerceIn(centerScreen.x - 24.dp.toPx(), centerScreen.x + 24.dp.toPx()),
                y = (centerScreen.y + (pitchDegrees * 2.2f)).coerceIn(centerScreen.y - 24.dp.toPx(), centerScreen.y + 24.dp.toPx())
            )
            drawCircle(
                color = if (isOptimalAngle) Color(0xDD10B981) else Color(0xCCF59E0B),
                radius = 7.dp.toPx(),
                center = bubbleOffset
            )
            // Center cross lines
            drawLine(Color(0x66FFFFFF), Offset(centerScreen.x - 12.dp.toPx(), centerScreen.y), Offset(centerScreen.x + 12.dp.toPx(), centerScreen.y), 1.dp.toPx())
            drawLine(Color(0x66FFFFFF), Offset(centerScreen.x, centerScreen.y - 12.dp.toPx()), Offset(centerScreen.x, centerScreen.y + 12.dp.toPx()), 1.dp.toPx())

            // 3. ₱5 Coin Guide Circle (Scales smaller when Wide Frame mode is on)
            val currentCoinRadius = coinRadiusDp.dp.toPx() * coinPulseScale
            val currentCoinOffset = coinOffsetDp.dp.toPx()
            val coinCenter = Offset(boxLeft + boxW - currentCoinOffset, boxTop + boxH - currentCoinOffset)

            // Semi-transparent coin disc background
            drawCircle(
                color = Color(0x44F59E0B), // Golden yellow tint
                radius = currentCoinRadius,
                center = coinCenter
            )
            // Bright Yellow/Gold border
            drawCircle(
                color = Color(0xFFFFD54F),
                radius = currentCoinRadius,
                center = coinCenter,
                style = Stroke(width = if (isWideFrameMode) 2.dp.toPx() else 2.5.dp.toPx())
            )
            // Inner concentric calibration ring
            drawCircle(
                color = Color(0xAAFFF176),
                radius = currentCoinRadius * 0.72f,
                center = coinCenter,
                style = Stroke(width = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f))
            )
        }

        // --- Top Controls & Dynamic Alignment Status Bar ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = insets.statusBarTop + 14.dp,
                    start = 16.dp,
                    end = 16.dp,
                    bottom = 12.dp
                ),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(44.dp)
                    .background(Color(0x66000000), CircleShape)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Camera", tint = Color.White)
            }

            // Dynamic Angle / Level Badge
            Surface(
                color = Color(0xDD1E293B),
                shape = RoundedCornerShape(20.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, angleBadgeColor),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(angleBadgeColor, CircleShape)
                    )
                    Text(
                        text = when {
                            isOptimalAngle -> "Level: ${tiltDegrees.toInt()}° (Optimal Scale)"
                            isModerateAngle -> "Tilt: ${tiltDegrees.toInt()}° (Good)"
                            else -> "Tilt: ${tiltDegrees.toInt()}° (Hold flatter)"
                        },
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }

            // Torch Toggle
            IconButton(
                onClick = {
                    if (hasFlashUnit) {
                        val targetState = !isTorchOn
                        try {
                            cameraControl?.enableTorch(targetState)?.addListener({
                                isTorchOn = targetState
                            }, ContextCompat.getMainExecutor(context))
                        } catch (_: Exception) {}
                    } else {
                        Toast.makeText(context, "Flash not supported on this camera lens", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .background(if (isTorchOn) Color(0xFFFFD54F) else Color(0x66000000), CircleShape)
            ) {
                Icon(
                    imageVector = if (isTorchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Toggle Flash",
                    tint = if (isTorchOn) Color.Black else Color.White
                )
            }
        }

        // --- Bottom Area: Frame Mode Switcher & Shutter Controls ---
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = insets.navBarBottom + 20.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Frame Size Segmented Switcher (Standard vs Wide Platter)
            Surface(
                color = Color(0xDD111827),
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x44FFFFFF))
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // Standard Frame Mode
                    Surface(
                        color = if (!isWideFrameMode) Color(0xFFFFD54F) else Color.Transparent,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { isWideFrameMode = false }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.CropFree,
                                contentDescription = null,
                                tint = if (!isWideFrameMode) Color.Black else Color(0xBBFFFFFF),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Standard (1x)",
                                color = if (!isWideFrameMode) Color.Black else Color(0xBBFFFFFF),
                                fontWeight = if (!isWideFrameMode) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }

                    // Wide Frame Mode (Bigger frame + Smaller coin guide)
                    Surface(
                        color = if (isWideFrameMode) Color(0xFFFFD54F) else Color.Transparent,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { isWideFrameMode = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.ZoomOutMap,
                                contentDescription = null,
                                tint = if (isWideFrameMode) Color.Black else Color(0xBBFFFFFF),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Wide Platter (1.5x)",
                                color = if (isWideFrameMode) Color.Black else Color(0xBBFFFFFF),
                                fontWeight = if (isWideFrameMode) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }

            // Shutter & Utility Buttons
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                // Info Button (Left)
                IconButton(
                    onClick = {
                        Toast.makeText(
                            context,
                            if (isWideFrameMode) {
                                "Wide Frame Mode: Framing area is expanded and ₱5 coin guide is miniaturized for large meals and platters."
                            } else {
                                "Standard Mode: Place yellow ₱5 coin (27mm) in the guide ring for calibrated food portion measurement."
                            },
                            Toast.LENGTH_LONG
                        ).show()
                    },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 24.dp)
                        .size(48.dp)
                        .background(Color(0x66000000), CircleShape)
                ) {
                    Icon(Icons.Default.Info, contentDescription = "Calibration Info", tint = Color(0xFFFFD54F))
                }

                // Shutter Button (Center)
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) Color.Gray else Color(0xFFFFD54F))
                        .clickable(enabled = !isCapturing && imageCapture != null) {
                            val cap = imageCapture ?: return@clickable
                            isCapturing = true

                            cap.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(imageProxy: ImageProxy) {
                                    try {
                                        val bmp = imageProxy.toBitmap()
                                        val rotationDegrees = imageProxy.imageInfo.rotationDegrees
                                        val matrix = Matrix().apply {
                                            postRotate(rotationDegrees.toFloat())
                                        }
                                        val rotatedBmp = Bitmap.createBitmap(
                                            bmp, 0, 0, bmp.width, bmp.height, matrix, true
                                        )
                                        imageProxy.close()

                                        // Accurately crop to the plate framing box + coin margin
                                        val finalCroppedBmp = cropBitmapToFrame(
                                            sourceBitmap = rotatedBmp,
                                            viewW = viewWidthPx,
                                            viewH = viewHeightPx,
                                            boxLeft = currentBoxLeftPx,
                                            boxTop = currentBoxTopPx,
                                            boxW = currentBoxWidthPx,
                                            boxH = currentBoxHeightPx
                                        )

                                        if (finalCroppedBmp != rotatedBmp) {
                                            rotatedBmp.recycle()
                                        }

                                        ContextCompat.getMainExecutor(context).execute {
                                            isCapturing = false
                                            onPhotoCaptured(finalCroppedBmp)
                                        }
                                    } catch (e: Exception) {
                                        imageProxy.close()
                                        ContextCompat.getMainExecutor(context).execute {
                                            isCapturing = false
                                            Toast.makeText(context, "Error saving photo: ${e.message}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    ContextCompat.getMainExecutor(context).execute {
                                        isCapturing = false
                                        Toast.makeText(context, "Capture failed: ${exception.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = "Capture Food Photo",
                            tint = Color.Black,
                            modifier = Modifier.size(36.dp)
                        )
                    }
                }
            }
        }
    }
}

data class CropRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

/**
 * Calculates the exact crop rectangle inside a bitmap given PreviewView FILL_CENTER dimensions
 * and the on-screen framing box with safe margin.
 */
fun calculateCropRectInBitmap(
    bmpW: Int,
    bmpH: Int,
    viewW: Float,
    viewH: Float,
    boxLeft: Float,
    boxTop: Float,
    boxW: Float,
    boxH: Float,
    coinSafeMarginPercent: Float = 0.07f
): CropRect {
    if (bmpW <= 0 || bmpH <= 0 || viewW <= 0f || viewH <= 0f || boxW <= 0f || boxH <= 0f) {
        return CropRect(0, 0, maxOf(1, bmpW), maxOf(1, bmpH))
    }

    val bW = bmpW.toFloat()
    val bH = bmpH.toFloat()

    // PreviewView.ScaleType.FILL_CENTER uniform scaling:
    val scale = maxOf(viewW / bW, viewH / bH)
    val scaledBmpW = bW * scale
    val scaledBmpH = bH * scale

    // Offset of the scaled bitmap relative to the PreviewView top-left
    val offsetX = (scaledBmpW - viewW) / 2f
    val offsetY = (scaledBmpH - viewH) / 2f

    // Expand framing box slightly (~7%) so the coin edge and plate rims are comfortably included
    val marginX = boxW * coinSafeMarginPercent
    val marginY = boxH * coinSafeMarginPercent
    val expandedLeft = boxLeft - marginX
    val expandedTop = boxTop - marginY
    val expandedW = boxW + (marginX * 2f)
    val expandedH = boxH + (marginY * 2f)

    // Map screen coordinates into bitmap pixel space
    val cropLeftInBmp = ((expandedLeft + offsetX) / scale).coerceIn(0f, bW - 1f)
    val cropTopInBmp = ((expandedTop + offsetY) / scale).coerceIn(0f, bH - 1f)
    val cropRightInBmp = ((expandedLeft + expandedW + offsetX) / scale).coerceIn(cropLeftInBmp + 1f, bW)
    val cropBottomInBmp = ((expandedTop + expandedH + offsetY) / scale).coerceIn(cropTopInBmp + 1f, bH)

    val cropX = cropLeftInBmp.toInt().coerceAtLeast(0)
    val cropY = cropTopInBmp.toInt().coerceAtLeast(0)
    val cropWidth = (cropRightInBmp - cropLeftInBmp).toInt().coerceIn(1, bmpW - cropX)
    val cropHeight = (cropBottomInBmp - cropTopInBmp).toInt().coerceIn(1, bmpH - cropY)

    return CropRect(cropX, cropY, cropWidth, cropHeight)
}

/**
 * Maps screen coordinates from PreviewView (FILL_CENTER) to bitmap pixel coordinates
 * and extracts the framing box with safe padding for the ₱5 coin reference.
 */
fun cropBitmapToFrame(
    sourceBitmap: Bitmap,
    viewW: Float,
    viewH: Float,
    boxLeft: Float,
    boxTop: Float,
    boxW: Float,
    boxH: Float,
    coinSafeMarginPercent: Float = 0.07f
): Bitmap {
    val rect = calculateCropRectInBitmap(
        bmpW = sourceBitmap.width,
        bmpH = sourceBitmap.height,
        viewW = viewW,
        viewH = viewH,
        boxLeft = boxLeft,
        boxTop = boxTop,
        boxW = boxW,
        boxH = boxH,
        coinSafeMarginPercent = coinSafeMarginPercent
    )

    return try {
        Bitmap.createBitmap(sourceBitmap, rect.x, rect.y, rect.width, rect.height)
    } catch (_: Exception) {
        sourceBitmap
    }
}
