package com.example.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.AppSettings
import com.example.data.Expense
import com.example.data.FoodLog
import java.util.Locale

/**
 * State machine for Live Voice Conversation mode.
 */
enum class LiveVoiceState {
    READY,
    LISTENING,
    THINKING,
    SPEAKING,
    ERROR
}

/**
 * Helper to select a distinctive, non-generic female voice on the device.
 */
object ModernVoiceSelector {
    var currentVoiceDisplayName: String = "Evelyn • UK Studio Neural"
        private set

    private var currentVoiceIndex = 0

    // Curated priority list of modern, distinctive, non-generic female voices in Google / Android TTS:
    // 1. "en-gb-x-gba" -> Evelyn (UK Studio Neural - distinctive, elegant, articulate, not generic)
    // 2. "en-au-x-aub" -> Maya (AU Natural Female - lively, friendly, modern)
    // 3. "en-us-x-tpc" -> Nova (US Expressive Neural Female - warm, human-like, non-generic studio)
    // 4. "en-gb-x-rjs" -> Eleanor (UK Natural Female)
    // 5. "en-gb-x-fis" -> Claire (UK Warm Female)
    // 6. "en-au-x-afh" -> Harper (AU Studio Female)
    // 7. "en-ie-x-ief" -> Fiona (Irish Melodic Female)
    // 8. "en-us-x-cue" -> Aria (US Studio Female)
    // 9. "en-us-x-iob" -> Stella (Modern Natural Female)
    // 10. "en-us-x-iol" -> Lyra (Crisp Studio Female)
    private val preferredFemaleVoiceTags = listOf(
        "en-gb-x-gba",
        "en-au-x-aub",
        "en-us-x-tpc",
        "en-gb-x-rjs",
        "en-gb-x-fis",
        "en-au-x-afh",
        "en-ie-x-ief",
        "en-us-x-cue",
        "en-us-x-iob",
        "en-us-x-iol"
    )

    private fun isEligibleFemaleVoice(voice: Voice): Boolean {
        val name = voice.name.lowercase(Locale.ROOT)
        val features = voice.features ?: emptySet()

        // 1. Disallow male voices
        if (features.any { it.contains("gender=male", ignoreCase = true) }) return false
        if (name.contains("male") && !name.contains("female")) return false
        val maleTags = listOf("tpf", "cxx", "sfd", "gbc", "gbd", "-m-", "-m0")
        if (maleTags.any { name.contains(it) }) return false

        // 2. Disallow the generic default assistant voice (sfg is the standard generic Assistant voice)
        if (name.contains("sfg")) return false

        // 3. Allow known curated female voices
        if (preferredFemaleVoiceTags.any { name.contains(it) }) return true

        // 4. Allow explicit female features or names
        if (features.any { it.contains("gender=female", ignoreCase = true) }) return true
        if (name.contains("female") || name.contains("fem") || name.contains("-f-") || name.contains("-f0") || name.contains("f00")) return true

        return false
    }

    private fun getEligibleVoices(tts: TextToSpeech?): List<Voice> {
        val allVoices = tts?.voices?.filter { voice ->
            voice.locale.language == "en" &&
                    voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true
        } ?: return emptyList()

        return allVoices.filter { isEligibleFemaleVoice(it) }.sortedWith(
            compareBy(
                { voice ->
                    val index = preferredFemaleVoiceTags.indexOfFirst { voice.name.contains(it, ignoreCase = true) }
                    if (index >= 0) index else 999
                },
                { -it.quality }
            )
        )
    }

    fun getDisplayName(voice: Voice?): String {
        if (voice == null) return "Evelyn • UK Studio Neural"
        val name = voice.name.lowercase(Locale.ROOT)
        return when {
            name.contains("en-gb-x-gba") -> "Evelyn • UK Studio Neural"
            name.contains("en-gb-x-rjs") -> "Eleanor • UK Natural Female"
            name.contains("en-gb-x-fis") -> "Claire • UK Warm Female"
            name.contains("en-au-x-aub") -> "Maya • AU Natural Female"
            name.contains("en-au-x-afh") -> "Harper • AU Studio Female"
            name.contains("en-ie-x-ief") -> "Fiona • Irish Melodic Female"
            name.contains("en-us-x-tpc") -> "Nova • Expressive Neural"
            name.contains("en-us-x-cue") -> "Aria • US Studio Female"
            name.contains("en-us-x-iob") -> "Stella • Modern Female"
            name.contains("en-us-x-iol") -> "Lyra • Crisp Studio Female"
            name.contains("gb") || name.contains("british") -> "British Studio Female"
            name.contains("au") -> "Australian Natural Female"
            name.contains("ie") -> "Irish Natural Female"
            name.contains("female") -> "Expressive Female Voice"
            else -> "Nova • Modern Female Voice"
        }
    }

    fun configureModernVoice(tts: TextToSpeech?): String {
        if (tts == null) return currentVoiceDisplayName
        try {
            val eligibleVoices = getEligibleVoices(tts)
            var chosenVoice: Voice? = null

            if (eligibleVoices.isNotEmpty()) {
                val safeIndex = currentVoiceIndex % eligibleVoices.size
                chosenVoice = eligibleVoices[safeIndex]
            }

            if (chosenVoice != null) {
                tts.voice = chosenVoice
            } else {
                // If device lacks custom packs, use UK locale for an elegant non-generic accent
                tts.language = Locale.UK
            }

            // Fresh, expressive female vocal resonance:
            // Bright pitch (1.07f) and natural conversational speech rate (1.04f)
            tts.setPitch(1.07f)
            tts.setSpeechRate(1.04f)

            currentVoiceDisplayName = getDisplayName(chosenVoice)
            return currentVoiceDisplayName
        } catch (e: Exception) {
            Log.e("ModernVoiceSelector", "Error configuring female voice", e)
            tts.language = Locale.UK
            tts.setPitch(1.07f)
            tts.setSpeechRate(1.04f)
            currentVoiceDisplayName = "Evelyn • UK Studio Neural"
            return currentVoiceDisplayName
        }
    }

    fun cycleNextFemaleVoice(tts: TextToSpeech?): String {
        if (tts == null) return currentVoiceDisplayName
        try {
            val eligibleVoices = getEligibleVoices(tts)
            if (eligibleVoices.size > 1) {
                currentVoiceIndex = (currentVoiceIndex + 1) % eligibleVoices.size
                val nextVoice = eligibleVoices[currentVoiceIndex]
                tts.voice = nextVoice
                tts.setPitch(1.07f)
                tts.setSpeechRate(1.04f)
                currentVoiceDisplayName = getDisplayName(nextVoice)
            } else if (eligibleVoices.size == 1) {
                tts.voice = eligibleVoices[0]
                tts.setPitch(1.07f)
                tts.setSpeechRate(1.04f)
                currentVoiceDisplayName = getDisplayName(eligibleVoices[0])
            }
            return currentVoiceDisplayName
        } catch (e: Exception) {
            Log.e("ModernVoiceSelector", "Error cycling voice", e)
            return currentVoiceDisplayName
        }
    }

    fun formatMoneyForSpeech(text: String): String {
        var result = text

        // 1. Match Peso amounts: e.g., ₱1,500.50, ₱50.00, ₱50, PHP 300, ₱1, ₱0.50
        val pesoRegex = Regex("""(?:₱|PHP\s*)\s*([0-9,]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
        result = pesoRegex.replace(result) { matchResult ->
            val fullNumberStr = matchResult.groupValues[1]
            val cleanNumberStr = fullNumberStr.replace(",", "")
            val doubleVal = cleanNumberStr.toDoubleOrNull()
            if (doubleVal != null) {
                val wholePesos = doubleVal.toLong()
                val centavos = Math.round((doubleVal - wholePesos) * 100).toInt()
                when {
                    centavos > 0 && wholePesos == 1L -> "1 peso and $centavos centavos"
                    centavos > 0 && wholePesos > 0L -> "$wholePesos pesos and $centavos centavos"
                    centavos > 0 && wholePesos == 0L -> "$centavos centavos"
                    wholePesos == 1L -> "1 peso"
                    else -> "$wholePesos pesos"
                }
            } else {
                "$fullNumberStr pesos"
            }
        }

        // 2. Match Dollar amounts: e.g., $1,500.50, $50.00, $50, USD 300
        val dollarRegex = Regex("""(?:\$|USD\s*)\s*([0-9,]+(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
        result = dollarRegex.replace(result) { matchResult ->
            val fullNumberStr = matchResult.groupValues[1]
            val cleanNumberStr = fullNumberStr.replace(",", "")
            val doubleVal = cleanNumberStr.toDoubleOrNull()
            if (doubleVal != null) {
                val wholeDollars = doubleVal.toLong()
                val cents = Math.round((doubleVal - wholeDollars) * 100).toInt()
                when {
                    cents > 0 && wholeDollars == 1L -> "1 dollar and $cents cents"
                    cents > 0 && wholeDollars > 0L -> "$wholeDollars dollars and $cents cents"
                    cents > 0 && wholeDollars == 0L -> "$cents cents"
                    wholeDollars == 1L -> "1 dollar"
                    else -> "$wholeDollars dollars"
                }
            } else {
                "$fullNumberStr dollars"
            }
        }

        return result
    }

    fun cleanTextForSpeech(text: String): String {
        val withConversationalMoney = formatMoneyForSpeech(text)
        return withConversationalMoney
            .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
            .replace(Regex("\\*(.*?)\\*"), "$1")
            .replace(Regex("#{1,6}\\s*"), "")
            .replace(Regex("`{1,3}.*?`{1,3}"), "")
            .replace(Regex("""\b(\d+)\s*g\s+protein\b""", RegexOption.IGNORE_CASE), "$1 grams of protein")
            .replace(Regex("""\b(\d+)\s*g\s+carbs?\b""", RegexOption.IGNORE_CASE), "$1 grams of carbs")
            .replace(Regex("""\b(\d+)\s*g\s+fat\b""", RegexOption.IGNORE_CASE), "$1 grams of fat")
            .replace(Regex("""\b(\d+)\s*g\b""", RegexOption.IGNORE_CASE), "$1 grams")
            .replace(Regex("""\bkcals?\b""", RegexOption.IGNORE_CASE), "calories")
            .replace("₱", " pesos ")
            .replace("•", "")
            .replace("-", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }
}

/**
 * Fullscreen Live Voice Conversation Dialog.
 * Enables real-time back-and-forth hands-free conversation with the AI assistant.
 */
@Composable
fun LiveVoiceConversationDialog(
    settings: AppSettings,
    viewModel: MainViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var liveState by remember { mutableStateOf(LiveVoiceState.READY) }
    var userSpokenText by remember { mutableStateOf("") }
    var aiSpokenText by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf("Initializing Live Voice Session...") }
    var activeVoiceName by remember { mutableStateOf(ModernVoiceSelector.currentVoiceDisplayName) }
    var isMuted by remember { mutableStateOf(false) }

    // Audio level for pulsating orb animation
    var rmsLevel by remember { mutableFloatStateOf(0f) }

    // TTS Reference
    var tts: TextToSpeech? by remember { mutableStateOf(null) }
    var isTtsReady by remember { mutableStateOf(false) }

    // SpeechRecognizer Reference
    var speechRecognizer: SpeechRecognizer? by remember { mutableStateOf(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    // Function to speak AI response using modern voice
    fun speakAIResponse(text: String, onFinished: () -> Unit) {
        val cleanSpeech = ModernVoiceSelector.cleanTextForSpeech(text)
        if (cleanSpeech.isBlank()) {
            onFinished()
            return
        }

        liveState = LiveVoiceState.SPEAKING
        statusMessage = "AI is answering..."

        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                mainHandler.post {
                    liveState = LiveVoiceState.SPEAKING
                    statusMessage = "AI is answering..."
                }
            }

            override fun onDone(utteranceId: String?) {
                mainHandler.post {
                    // When AI finishes speaking, wait 350ms and seamlessly resume listening for the user's next question!
                    mainHandler.postDelayed({
                        onFinished()
                    }, 350)
                }
            }

            override fun onError(utteranceId: String?) {
                mainHandler.post {
                    onFinished()
                }
            }
        })

        val utteranceId = "LiveUtterance_${System.currentTimeMillis()}"
        tts?.speak(cleanSpeech, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    // Function to stop speaking / interrupt
    fun stopSpeaking() {
        tts?.stop()
    }

    // Function to start listening
    fun startListeningInternal() {
        if (isMuted) return
        stopSpeaking()

        mainHandler.post {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                    liveState = LiveVoiceState.ERROR
                    statusMessage = "Speech recognition is not available on this device."
                    return@post
                }
                if (speechRecognizer == null) {
                    speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
                }

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toString())
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                }

                speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) {
                        liveState = LiveVoiceState.LISTENING
                        statusMessage = "Listening... Speak your question"
                        rmsLevel = 1f
                    }

                    override fun onBeginningOfSpeech() {
                        statusMessage = "Listening to you..."
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        rmsLevel = (rmsdB.coerceIn(0f, 10f) / 10f)
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {}

                    override fun onEndOfSpeech() {
                        liveState = LiveVoiceState.THINKING
                        statusMessage = "Processing your query..."
                        rmsLevel = 0f
                    }

                    override fun onError(error: Int) {
                        rmsLevel = 0f
                        when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                                // User paused or silence; if not muted, softly restart listening
                                if (!isMuted && liveState != LiveVoiceState.SPEAKING && liveState != LiveVoiceState.THINKING) {
                                    mainHandler.postDelayed({
                                        startListeningInternal()
                                    }, 400)
                                }
                            }
                            else -> {
                                liveState = LiveVoiceState.READY
                                statusMessage = "Tap orb to speak or ask a question"
                            }
                        }
                    }

                    override fun onResults(results: Bundle?) {
                        rmsLevel = 0f
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spokenQuery = matches?.firstOrNull()?.trim().orEmpty()

                        if (spokenQuery.isNotBlank()) {
                            userSpokenText = spokenQuery
                            liveState = LiveVoiceState.THINKING
                            statusMessage = "Dona is analyzing databases..."

                            // Real-time query to Gemini with latest database contents
                            viewModel.sendAssistantQuery(spokenQuery) { aiReply ->
                                aiSpokenText = aiReply
                                speakAIResponse(aiReply) {
                                    // Automatic back-and-forth conversational loop!
                                    if (!isMuted) {
                                        startListeningInternal()
                                    } else {
                                        liveState = LiveVoiceState.READY
                                        statusMessage = "Microphone muted. Tap mic to unmute."
                                    }
                                }
                            }
                        } else {
                            if (!isMuted) {
                                startListeningInternal()
                            }
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) {
                        val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val partial = matches?.firstOrNull()
                        if (!partial.isNullOrBlank()) {
                            userSpokenText = partial
                        }
                    }

                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })

                speechRecognizer?.startListening(intent)
            } catch (e: Exception) {
                Log.e("LiveVoice", "Speech recognition failed to start", e)
                liveState = LiveVoiceState.READY
                statusMessage = "Tap orb to start speaking"
            }
        }
    }

    // Initialize TTS and Voice on Mount
    DisposableEffect(Unit) {
        var ttsInstance: TextToSpeech? = null
        ttsInstance = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                isTtsReady = true
                activeVoiceName = ModernVoiceSelector.configureModernVoice(ttsInstance)
                // Start live voice session right after ready!
                mainHandler.postDelayed({
                    startListeningInternal()
                }, 400)
            } else {
                statusMessage = "Unable to initialize speech engine."
            }
        }
        tts = ttsInstance

        onDispose {
            try {
                ttsInstance?.stop()
                ttsInstance?.shutdown()
            } catch (_: Exception) {}

            try {
                speechRecognizer?.stopListening()
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {}
        }
    }

    // Animated pulsation for Voice Orb
    val infiniteTransition = rememberInfiniteTransition(label = "orb_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = when (liveState) {
            LiveVoiceState.LISTENING -> 1.15f + (rmsLevel * 0.25f)
            LiveVoiceState.THINKING -> 1.08f
            LiveVoiceState.SPEAKING -> 1.22f
            else -> 1.0f
        },
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (liveState == LiveVoiceState.THINKING) 800 else 600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(4000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ring_rotation"
    )

    val insets = rememberWindowInsetsMetrics()

    Dialog(
        onDismissRequest = {
            stopSpeaking()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF0F172A) // Deep Slate / Indigo Modern Canvas
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = insets.statusBarTop + 12.dp,
                        bottom = insets.navBarBottom + 16.dp,
                        start = 20.dp,
                        end = 20.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // --- Top Bar: Model & Voice Status ---
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when (liveState) {
                                            LiveVoiceState.LISTENING -> Color(0xFF10B981) // Green
                                            LiveVoiceState.THINKING -> Color(0xFFF59E0B) // Amber
                                            LiveVoiceState.SPEAKING -> Color(0xFF38BDF8) // Cyan
                                            else -> Color(0xFF94A3B8)
                                        }
                                    )
                            )
                            Text(
                                text = "Live Voice Session",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Dona • $activeVoiceName",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF94A3B8)
                            )
                            IconButton(
                                onClick = {
                                    if (isTtsReady && tts != null) {
                                        activeVoiceName = ModernVoiceSelector.cycleNextFemaleVoice(tts)
                                    }
                                },
                                modifier = Modifier.size(20.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapHoriz,
                                    contentDescription = "Switch female voice",
                                    tint = Color(0xFF38BDF8),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    // Close / Dismiss button
                    IconButton(
                        onClick = {
                            stopSpeaking()
                            onDismiss()
                        },
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.1f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Live Voice")
                    }
                }

                // --- Live Spoken Captions & Transcription ---
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (userSpokenText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(
                                    text = "YOU ASKED:",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color(0xFF38BDF8)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = userSpokenText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    if (aiSpokenText.isNotBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF38BDF8).copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.3f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                                        contentDescription = null,
                                        tint = Color(0xFF38BDF8),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "AI RESPONSE (DATABASE GROUNDED):",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFF38BDF8)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = aiSpokenText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = Color(0xFFF1F5F9)
                                )
                            }
                        }
                    }
                }

                // --- Centerpiece: Interactive Animated Live Voice Orb ---
                Box(
                    modifier = Modifier
                        .size(240.dp)
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    // Outer diffuse aura
                    Box(
                        modifier = Modifier
                            .size(190.dp)
                            .scale(pulseScale)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    colors = when (liveState) {
                                        LiveVoiceState.LISTENING -> listOf(Color(0xFF38BDF8).copy(alpha = 0.45f), Color.Transparent)
                                        LiveVoiceState.THINKING -> listOf(Color(0xFFF59E0B).copy(alpha = 0.45f), Color.Transparent)
                                        LiveVoiceState.SPEAKING -> listOf(Color(0xFF10B981).copy(alpha = 0.55f), Color.Transparent)
                                        else -> listOf(Color(0xFF6366F1).copy(alpha = 0.3f), Color.Transparent)
                                    }
                                )
                            )
                    )

                    // Middle pulsing glowing ring
                    Box(
                        modifier = Modifier
                            .size(140.dp)
                            .scale(pulseScale * 0.95f)
                            .clip(CircleShape)
                            .border(
                                width = 3.dp,
                                brush = Brush.sweepGradient(
                                    colors = when (liveState) {
                                        LiveVoiceState.LISTENING -> listOf(Color(0xFF38BDF8), Color(0xFF818CF8), Color(0xFF38BDF8))
                                        LiveVoiceState.THINKING -> listOf(Color(0xFFF59E0B), Color(0xFFEF4444), Color(0xFFF59E0B))
                                        LiveVoiceState.SPEAKING -> listOf(Color(0xFF10B981), Color(0xFF34D399), Color(0xFF10B981))
                                        else -> listOf(Color(0xFF94A3B8), Color(0xFF64748B), Color(0xFF94A3B8))
                                    }
                                ),
                                shape = CircleShape
                            )
                    )

                    // Core Interactive Orb Button
                    Box(
                        modifier = Modifier
                            .size(105.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(
                                    colors = when (liveState) {
                                        LiveVoiceState.LISTENING -> listOf(Color(0xFF0284C7), Color(0xFF4F46E5))
                                        LiveVoiceState.THINKING -> listOf(Color(0xFFD97706), Color(0xFFB45309))
                                        LiveVoiceState.SPEAKING -> listOf(Color(0xFF059669), Color(0xFF0D9488))
                                        else -> listOf(Color(0xFF334155), Color(0xFF1E293B))
                                    }
                                )
                            )
                            .clickable {
                                if (liveState == LiveVoiceState.SPEAKING) {
                                    stopSpeaking()
                                    startListeningInternal()
                                } else if (liveState == LiveVoiceState.LISTENING) {
                                    speechRecognizer?.stopListening()
                                } else {
                                    startListeningInternal()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when (liveState) {
                                LiveVoiceState.LISTENING -> Icons.Default.Mic
                                LiveVoiceState.THINKING -> Icons.Default.AutoAwesome
                                LiveVoiceState.SPEAKING -> Icons.AutoMirrored.Filled.VolumeUp
                                else -> Icons.Default.MicNone
                            },
                            contentDescription = "Voice State",
                            tint = Color.White,
                            modifier = Modifier.size(46.dp)
                        )
                    }
                }

                // --- Status Caption ---
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = when (liveState) {
                        LiveVoiceState.LISTENING -> Color(0xFF38BDF8)
                        LiveVoiceState.THINKING -> Color(0xFFFBBF24)
                        LiveVoiceState.SPEAKING -> Color(0xFF34D399)
                        else -> Color(0xFF94A3B8)
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                // --- Live Controls Bar ---
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp, bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Mute / Unmute
                        IconButton(
                            onClick = {
                                isMuted = !isMuted
                                if (isMuted) {
                                    speechRecognizer?.stopListening()
                                    stopSpeaking()
                                    liveState = LiveVoiceState.READY
                                    statusMessage = "Muted. Tap mic to resume listening."
                                } else {
                                    startListeningInternal()
                                }
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (isMuted) Color(0xFFEF4444) else Color.White.copy(alpha = 0.12f),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                                contentDescription = if (isMuted) "Unmute" else "Mute"
                            )
                        }

                        // Interrupt / Tap to Speak
                        Button(
                            onClick = {
                                if (liveState == LiveVoiceState.SPEAKING) {
                                    stopSpeaking()
                                    startListeningInternal()
                                } else {
                                    startListeningInternal()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF0284C7),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(20.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = if (liveState == LiveVoiceState.SPEAKING) Icons.Default.Stop else Icons.Default.Hearing,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (liveState == LiveVoiceState.SPEAKING) "Interrupt AI" else "Tap to Speak",
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // End Live Conversation
                        IconButton(
                            onClick = {
                                stopSpeaking()
                                onDismiss()
                            },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = Color(0xFFEF4444),
                                contentColor = Color.White
                            )
                        ) {
                            Icon(Icons.Default.CallEnd, contentDescription = "End Live Conversation")
                        }
                    }
                }
            }
        }
    }
}
