package com.example.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Live Camera Overlay with Real-Time 5-Pesos Coin Guide & Level/Tilt Gyroscope Alignment Box.
 * Ensures optimal top-down angle, illumination, and coin reference positioning for Gemini AI portion scaling.
 */
@Composable
fun LiveCoinCameraView(
    modifier: Modifier = Modifier,
    onPhotoCaptured: (Bitmap) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraControl by remember { mutableStateOf<Camera?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var isFlashOn by remember { mutableStateOf(false) }
    var isCapturing by remember { mutableStateOf(false) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {}
            cameraExecutor.shutdown()
        }
    }

    // Real-Time Tilt / Level State from Device Gyroscope / Accelerometer
    var pitchAngle by remember { mutableFloatStateOf(0f) }
    var rollAngle by remember { mutableFloatStateOf(0f) }
    var isLevel by remember { mutableStateOf(false) }

    // Track viewport & framing box dimensions for pixel-perfect cropping
    var viewWidthPx by remember { mutableFloatStateOf(0f) }
    var viewHeightPx by remember { mutableFloatStateOf(0f) }
    var currentBoxLeftPx by remember { mutableFloatStateOf(0f) }
    var currentBoxTopPx by remember { mutableFloatStateOf(0f) }
    var currentBoxWidthPx by remember { mutableFloatStateOf(0f) }
    var currentBoxHeightPx by remember { mutableFloatStateOf(0f) }

    // Pulsing animation for coin guide
    val infiniteTransition = rememberInfiniteTransition(label = "coin_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    // Setup SensorManager for level/tilt tracking
    DisposableEffect(Unit) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

        val gravity = FloatArray(3)
        val geomagnetic = FloatArray(3)
        var hasGravity = false
        var hasGeo = false

        val sensorListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    System.arraycopy(event.values, 0, gravity, 0, 3)
                    hasGravity = true
                } else if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                    hasGeo = true
                }

                if (hasGravity) {
                    // Approximate pitch and roll from gravity vector for flat top-down plate photography
                    val gX = gravity[0]
                    val gY = gravity[1]
                    val gZ = gravity[2]

                    // Top-down camera pointing directly down has gZ near -9.8 or +9.8 (depending on orientation)
                    // Pitch (tilt forward/backward) and Roll (tilt left/right)
                    val roll = Math.toDegrees(atan2(gX.toDouble(), sqrt((gY * gY + gZ * gZ).toDouble()))).toFloat()
                    val pitch = Math.toDegrees(atan2(gY.toDouble(), sqrt((gX * gX + gZ * gZ).toDouble()))).toFloat()

                    pitchAngle = pitch
                    rollAngle = roll
                    // Level is when phone is parallel to horizontal surface (both near 0 degrees)
                    isLevel = abs(pitch) <= 12f && abs(roll) <= 12f
                }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        accelSensor?.let { sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI) }
        magSensor?.let { sensorManager.registerListener(sensorListener, it, SensorManager.SENSOR_DELAY_UI) }

        onDispose {
            sensorManager.unregisterListener(sensorListener)
        }
    }

    val statusColor by animateColorAsState(
        targetValue = if (isLevel) Color(0xFF22C55E) else Color(0xFFF59E0B),
        label = "statusColor"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Camera Preview Layer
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

                        val capture = ImageCapture.Builder()
                            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                            .build()
                        imageCapture = capture

                        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

                        cameraProvider.unbindAll()
                        cameraControl = cameraProvider.bindToLifecycle(
                            lifecycleOwner, cameraSelector, preview, capture
                        )
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(ctx))

                previewView
            }
        )

        // Custom Overlay: Plate Alignment Box & Real-time 5-Pesos Coin Guide
        Canvas(modifier = Modifier.fillMaxSize()) {
            val canvasW = size.width
            val canvasH = size.height

            if (viewWidthPx != canvasW || viewHeightPx != canvasH) {
                viewWidthPx = canvasW
                viewHeightPx = canvasH
            }

            // Plate alignment guide box in the center
            val boxWidth = canvasW * 0.78f
            val boxHeight = canvasH * 0.42f
            val boxLeft = (canvasW - boxWidth) / 2f
            val boxTop = canvasH * 0.26f

            currentBoxLeftPx = boxLeft
            currentBoxTopPx = boxTop
            currentBoxWidthPx = boxWidth
            currentBoxHeightPx = boxHeight

            // Darkened Scrim outside the plate box
            val fullScreenPath = Path().apply {
                addRect(Rect(0f, 0f, canvasW, canvasH))
            }
            val frameHolePath = Path().apply {
                addRoundRect(
                    RoundRect(
                        rect = Rect(boxLeft, boxTop, boxLeft + boxWidth, boxTop + boxHeight),
                        cornerRadius = CornerRadius(24f, 24f)
                    )
                )
            }
            val scrimPath = Path().apply {
                op(fullScreenPath, frameHolePath, PathOperation.Difference)
            }
            drawPath(path = scrimPath, color = Color(0x99000000))

            // Draw Plate Box with corner accents
            drawRoundRect(
                color = Color.White.copy(alpha = 0.5f),
                topLeft = Offset(boxLeft, boxTop),
                size = Size(boxWidth, boxHeight),
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(
                    width = 3f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 15f), 0f)
                )
            )

            // 5-Peso Coin Guide Circle on bottom-right corner next to the plate
            val coinCenterX = boxLeft + boxWidth - 36.dp.toPx()
            val coinCenterY = boxTop + boxHeight - 36.dp.toPx()
            val coinRadius = 38.dp.toPx() * pulseScale

            // Yellow 5-Pesos Coin Circular Guide
            drawCircle(
                color = Color(0xFFFBBF24).copy(alpha = 0.25f),
                radius = coinRadius,
                center = Offset(coinCenterX, coinCenterY)
            )
            drawCircle(
                color = Color(0xFFF59E0B),
                radius = coinRadius,
                center = Offset(coinCenterX, coinCenterY),
                style = Stroke(width = 4f)
            )
        }

        // Top Control Bar (Level Indicator, Flash, Close)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(42.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close Camera", tint = Color.White)
            }

            // Gyroscope Level HUD Pill
            Surface(
                color = Color.Black.copy(alpha = 0.7f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.5.dp, statusColor)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (isLevel) Icons.Default.CheckCircle else Icons.Default.ScreenRotation,
                        contentDescription = null,
                        tint = statusColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isLevel) "Level (Optimal Angle)" else "Tilt: ${pitchAngle.roundToInt()}° / ${rollAngle.roundToInt()}°",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Flash Toggle
            IconButton(
                onClick = {
                    val newFlash = !isFlashOn
                    isFlashOn = newFlash
                    cameraControl?.cameraControl?.enableTorch(newFlash)
                },
                modifier = Modifier
                    .size(42.dp)
                    .background(
                        if (isFlashOn) Color(0xFFFBBF24) else Color.Black.copy(alpha = 0.6f),
                        CircleShape
                    )
            ) {
                Icon(
                    imageVector = if (isFlashOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Toggle Flash",
                    tint = if (isFlashOn) Color.Black else Color.White
                )
            }
        }

        // Floating Instructions & Coin Placement Label
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.Center)
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(140.dp))
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "Center plate in frame. Place yellow ₱5 coin in the golden ring for 3D scale calibration.",
                    color = Color.White,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // 5-Peso Coin Floating Badge Callout
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .offset(x = 60.dp, y = 70.dp)
        ) {
            Surface(
                color = Color(0xFFD97706),
                shape = RoundedCornerShape(8.dp),
                shadowElevation = 4.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Icons.Default.MonetizationOn, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                    Text(
                        text = "₱5 Coin (27mm)",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Bottom Capture Controls
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.75f))
                .navigationBarsPadding()
                .padding(vertical = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Hint indicator
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = if (isLevel) "Angle is Perfect!" else "Hold flat over plate",
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                // Big Shutter Button
                Box(
                    modifier = Modifier
                        .size(76.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) Color.Gray else Color.White)
                        .clickable(enabled = !isCapturing) {
                            val capture = imageCapture ?: return@clickable
                            isCapturing = true

                            capture.takePicture(
                                cameraExecutor,
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        var croppedBitmap: Bitmap? = null
                                        try {
                                            val bitmap = imageProxyToBitmap(image)
                                            croppedBitmap = cropBitmapToFrame(
                                                sourceBitmap = bitmap,
                                                viewW = viewWidthPx,
                                                viewH = viewHeightPx,
                                                boxLeft = currentBoxLeftPx,
                                                boxTop = currentBoxTopPx,
                                                boxW = currentBoxWidthPx,
                                                boxH = currentBoxHeightPx
                                            )
                                            if (croppedBitmap !== bitmap && !bitmap.isRecycled) {
                                                bitmap.recycle()
                                            }
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        } finally {
                                            image.close()
                                        }

                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            isCapturing = false
                                            if (croppedBitmap != null) {
                                                onPhotoCaptured(croppedBitmap)
                                            }
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        exception.printStackTrace()
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            isCapturing = false
                                        }
                                    }
                                }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(
                            color = Color(0xFFF59E0B),
                            modifier = Modifier.size(32.dp),
                            strokeWidth = 3.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Capture Food Photo",
                            tint = Color.Black,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // Quick Close
                TextButton(onClick = onClose) {
                    Text("Cancel", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun imageProxyToBitmap(image: ImageProxy): Bitmap {
    val planeProxy = image.planes[0]
    val buffer = planeProxy.buffer
    val bytes = ByteArray(buffer.remaining())
    buffer.get(bytes)
    val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    val rotationDegrees = image.imageInfo.rotationDegrees

    return if (rotationDegrees != 0 && original != null) {
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(original, 0, 0, original.width, original.height, matrix, true)
        if (rotated != original) {
            original.recycle()
        }
        rotated
    } else {
        original
    }
}
