package com.example.accs_android

import android.os.Bundle
import android.content.Context
import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telephony.SmsManager
import android.util.Log
import android.widget.Toast

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.ManagedActivityResultLauncher
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.fastCoerceAtMost

import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.example.accs_android.SpotifyManager.spotifyAppRemote

import kotlinx.coroutines.launch

import com.example.accs_android.network.RetrofitClient
import com.example.accs_android.model.UserInput
import com.example.accs_android.model.IntentResponse
import com.example.accs_android.ui.theme.AccsandroidTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale


class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {

                    AssistantScreen()

        }
    }
}
@Composable
fun AssistantScreen() {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val speechQueue = ArrayDeque<String>()
    var isSpeaking by remember { mutableStateOf(false) }



    // 🔥 STATES
    var userInput by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Idle") }
    // 🔥 CONVERSATION STATE
    var pendingIntent by remember { mutableStateOf<IntentResponse?>(null) }
    var conversationStep by remember { mutableStateOf("") }
    var lastAction by remember { mutableStateOf<IntentResponse?>(null) }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }

// 🔥 PERMISSIONS
    var callPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>? = null
    var smsPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>? = null
    var contactPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>? = null
    var chatHistory by remember {
        mutableStateOf(listOf<Pair<String, Boolean>>())
    }
    var isConversationActive by remember { mutableStateOf(false) }
    //lateinit var tts: TextToSpeech

    fun speak(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    fun speakNext() {
        val next = if (speechQueue.isEmpty()) null else speechQueue.removeFirst()

        if (next == null) {
            isSpeaking = false
            return
        }

        isSpeaking = true

        tts?.speak(
            next,
            TextToSpeech.QUEUE_ADD,
            null,
            System.currentTimeMillis().toString()
        )
    }

    fun speakQueued(text: String) {
        speechQueue.add(text)

        if (!isSpeaking) {
            speakNext()
        }
    }



    fun shouldSpeak(text: String): Boolean {
        return !text.contains("Opening") &&
                !text.contains("Sending") &&
                !text.contains("Calling") &&
                text.length < 250
    }

    LaunchedEffect(Unit) {
        tts = TextToSpeech(context) {
            if (it == TextToSpeech.SUCCESS) {
                tts?.language = Locale.UK
                tts?.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                //tts?.speak(next, TextToSpeech.QUEUE_FLUSH, null, null)

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onDone(utteranceId: String?) {
                        speakNext()
                    }

                    override fun onError(utteranceId: String?) {}
                    override fun onStart(utteranceId: String?) {}
                })
                tts?.setSpeechRate(1.0f)
                tts?.setPitch(1.0f)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            tts?.stop()
            tts?.shutdown()
        }
    }



    fun handleAssistantResponse(response: String) {

        if (response.isNotBlank()) {
            chatHistory = chatHistory + (response to false)
            status = "Idle"

        }
    }

    fun getFollowUpQuestion(field: String?): String {
        return when (field) {

            // 🔥 SMS / WhatsApp
            "contact_name" -> "Who should I send it to?"
            "message" -> "What should I say?"

            // 🔥 EMAIL
            "recipient" -> "Who should I email?"
            "subject" -> "What is the subject?"
            "message_body" -> "What should the email say?"

            // 🔥 REMINDER
            "reminder_content" -> "What should I remind you about?"
            "reminder_date" -> "When should I set the reminder?"
            "reminder_time" -> "At what time?"

            // 🔥 CALL
            "contact_name_call" -> "Who should I call?"

            else -> "Can you provide more details?"
        }
    }

    fun retryLastAction() {
        lastAction?.let {
            executeAction(
                context,
                it,
                callPermissionLauncher,
                smsPermissionLauncher,
                contactPermissionLauncher,
                { lastAction = it },
                { response ->
                    handleAssistantResponse(response)
                    speakQueued(response)
                }
            )
        }
    }


    callPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { if (it) retryLastAction() }

    smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { if (it) retryLastAction() }

    contactPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { if (it) retryLastAction() }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}



    suspend fun processCommand(input: String) {

        if (input.isBlank()) return

        status = "Thinking"
        chatHistory = chatHistory + (input to true)

        if (pendingIntent != null) {

            val updatedParams = mutableMapOf<String, Any>()
            pendingIntent!!.parameters.forEach { (k, v) ->
                updatedParams[k] = v?.toString() ?: ""
            }

            updatedParams[conversationStep] = input

            val remaining = pendingIntent!!.missing_fields.toMutableList()
            remaining.remove(conversationStep)

            val updatedIntent = pendingIntent!!.copy(
                parameters = updatedParams,
                missing_fields = remaining,
                requires_input = remaining.isNotEmpty()
            )

            if (updatedIntent.requires_input) {
                pendingIntent = updatedIntent
                conversationStep = updatedIntent.missing_fields.first()
                val question = getFollowUpQuestion(conversationStep)

                handleAssistantResponse(question)   // 🔥 THIS WAS MISSING
                return

            } else {
                pendingIntent = null
                lastAction = updatedIntent

                executeAction(
                    context,
                    updatedIntent,
                    callPermissionLauncher,
                    smsPermissionLauncher,
                    contactPermissionLauncher,
                    { lastAction = it },
                    { response ->
                        handleAssistantResponse(response)
                        speakQueued(response)
                    }
                )
                status = "Idle"
            }

            return
        }

        try {
            val intent = withContext(Dispatchers.IO) {
                RetrofitClient.api.parseIntent(UserInput(input))
            }


            val preMsg = getPreActionMessage(intent)
            //chatHistory = chatHistory + (preMsg to false)

            if (intent.requires_input && intent.missing_fields.isNotEmpty()) {
                pendingIntent = intent
                conversationStep = intent.missing_fields.first()
                val question = getFollowUpQuestion(conversationStep)

                handleAssistantResponse(question)   // 🔥 THIS WAS MISSING
                speakQueued(question)
                return
            }
            else {
                lastAction = intent

                executeAction(
                    context,
                    intent,
                    callPermissionLauncher,
                    smsPermissionLauncher,
                    contactPermissionLauncher,
                    { lastAction = it },
                    { response ->
                        handleAssistantResponse(response)
                        speakQueued(response)
                    }
                )
            }



        } catch (e: Exception) {
            chatHistory = chatHistory + ("Error: ${e.message}" to false)
            status = "Idle"
        }
    }

    //ui

    val listState = rememberLazyListState()

    val voiceLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->

        if (result.resultCode == Activity.RESULT_OK) {

            val spokenText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()

            if (!spokenText.isNullOrBlank()) {
                scope.launch {
                    processCommand(spokenText)
                }
            }
        }

        status = "Idle"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0B0F1A))
    ) {

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {

            // 🔝 HEADER
            Text(
                text = "Kika",
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = status,
                color = Color.Gray,
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 💬 CHAT
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 100.dp) // 🔥 prevents overlap with mic
            ) {

                if (chatHistory.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillParentMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Ask me anything...",
                                color = Color.Gray
                            )
                        }
                    }
                }

                items(chatHistory) { (message, isUser) ->
                    ChatBubble(message, isUser)
                }
            }

            // ✅ AUTO SCROLL FIX
            LaunchedEffect(chatHistory.size) {
                if (chatHistory.isNotEmpty()) {
                    listState.animateScrollToItem(chatHistory.lastIndex)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // ⌨️ INPUT
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {

                TextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    shape = RoundedCornerShape(30.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color(0xFF1A1F2E),
                        unfocusedContainerColor = Color(0xFF1A1F2E),
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    placeholder = {
                        Text("Type something...", color = Color.Gray)
                    }
                )

                Spacer(modifier = Modifier.width(8.dp))

                IconButton(onClick = {
                    if (userInput.isNotBlank()) {
                        scope.launch {
                            processCommand(userInput)
                            userInput = ""
                        }
                    }
                }) {
                    Icon(Icons.Default.Send, contentDescription = null, tint = Color.White)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }

        // 🎤 FLOATING MIC (ALWAYS PRESENT)
        VoiceOrb(
            isListening = status == "Listening",
            onClick = {
                status = "Listening"

                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                ) {
                    startVoiceInput(context, voiceLauncher)
                } else {
                    audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 90.dp) // 🔥 sits above input cleanly
                .shadow(12.dp, CircleShape)
        )
    }


}

@Composable
fun VoiceOrb(
    isListening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val infinite = rememberInfiniteTransition(label = "")

    val scale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = if (isListening) 1.2f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600),
            repeatMode = RepeatMode.Reverse
        ),
        label = ""
    )

    val glowColor = if (isListening) Color(0xFF00E5FF) else Color(0xFF4CAF50)

    Box(
        modifier = modifier
            .size(60.dp) // ✅ proper size
            .scale(scale)
            .clip(CircleShape)
            .background(glowColor.copy(alpha = 0.15f))
            .border(2.dp, glowColor, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.Mic,
            contentDescription = null,
            tint = glowColor,
            modifier = Modifier.size(28.dp)
        )
    }
}

@Composable
fun ChatBubble(message: String, isUser: Boolean) {
    if (message.isBlank()) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .background(
                    if (isUser) Color(0xFF4CAF50) else Color(0xFF1A1F2E),
                    RoundedCornerShape(12.dp)
                )
                .padding(12.dp)
        ) {
            Text(
                text = message,
                color = Color.White
            )
        }
    }
}
/*
@Composable
fun ActionButton(icon: String) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color(0xFF1A1F2E))
            .clickable { },
        contentAlignment = Alignment.Center
    ) {
        Text(text = icon)
    }
}*/


@RequiresApi(Build.VERSION_CODES.ECLAIR)
fun getContactNumber(context: Context, name: String): String? {
    val cursor = context.contentResolver.query(
        ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
        null,
        "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
        arrayOf("%$name%"),
        null
    )

    cursor?.use {
        if (it.moveToFirst()) {
            val numberIndex = it.getColumnIndex(
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            return it.getString(numberIndex)
        }
    }
    return null
}

fun getPreActionMessage(intent: IntentResponse): String {
    return when (intent.action) {

        "SEND_SMS" ->
            "Sending message to ${intent.parameters["contact_name"] ?: "contact"}..."

        "MAKE_CALL" ->
            "Calling ${intent.parameters["contact_name"] ?: "contact"}..."

        "SEND_EMAIL" ->
            "Drafting email..."

        "SEND_WHATSAPP" ->
            "Opening WhatsApp..."

        "SET_REMINDER" ->
            "Setting reminder..."

        else -> ""
    }
}

fun getPostActionMessage(intent: IntentResponse): String {

    return when (intent.action) {

        "SEND_SMS" -> "Message sent."
        "SEND_EMAIL" -> "Email sent successfully."
        "MAKE_CALL" -> "Call initiated."
        "SET_REMINDER" -> "Reminder set."
        "OPEN_WHATSAPP" -> "Here you go."
        else -> "Done."
    }
}

fun openSpotifyUri(context: Context, spotifyId: String) {

    val uri = spotifyId.toUri()

    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.spotify.music")
    }

    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Spotify not installed", Toast.LENGTH_SHORT).show()
    }
}

@RequiresApi(Build.VERSION_CODES.CUPCAKE)
fun openApp(context: Context, rawName: String): Boolean {

    val pm = context.packageManager

    // 🔹 normalize input
    val query = rawName
        .lowercase()
        .replace("open", "")
        .replace("app", "")
        .trim()

    // 🔹 basic mapping (small + reliable)
    val appMap = HashMap<String, String>()
    appMap["youtube"] = "com.google.android.youtube"
    appMap["instagram"] = "com.instagram.android"
    appMap["whatsapp"] = "com.whatsapp"
    appMap["spotify"] = "com.spotify.music"
    appMap["chrome"] = "com.android.chrome"
    appMap["photos"] = "com.google.android.apps.photos"
    appMap["google"] = "com.google.android.googlequicksearchbox"
    appMap["gmail"] = "com.google.android.gm"

    // 🔹 try mapping first
    for (entry in appMap.entries) {
        if (query.contains(entry.key)) {

            val intent = pm.getLaunchIntentForPackage(entry.value)
            if (intent != null) {
                context.startActivity(intent)
                return true
            }
        }
    }

    // 🔹 fallback → launcher apps
    val intent = Intent(Intent.ACTION_MAIN)
    intent.addCategory(Intent.CATEGORY_LAUNCHER)

    @Suppress("DEPRECATION")
    val apps = pm.queryIntentActivities(intent, 0)

    for (app in apps) {
        val label = app.loadLabel(pm).toString().lowercase()

        if (label.contains(query)) {
            val launchIntent = pm.getLaunchIntentForPackage(app.activityInfo.packageName)
            if (launchIntent != null) {
                context.startActivity(launchIntent)
                return true
            }
        }
    }

    return false
}

//Helper function for scheduleReminder
fun parseDateTime(date: String, time: String): Long {

    return try {
        val format = java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.getDefault())
        val parsed = format.parse("$date $time")
        parsed?.time ?: (System.currentTimeMillis() + 60000)
    } catch (e: Exception) {
        System.currentTimeMillis() + 60000
    }
}

fun scheduleReminder(context: Context, message: String, triggerTime: Long) {

    val intent = Intent(context, ReminderReceiver::class.java)
    intent.putExtra("message", message)

    val pendingIntent = PendingIntent.getBroadcast(
        context,
        System.currentTimeMillis().toInt(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    alarmManager.set(
        AlarmManager.RTC_WAKEUP,
        triggerTime,
        pendingIntent
    )
}
fun saveNote(context: Context, note: String) {

    val prefs = context.getSharedPreferences("notes", Context.MODE_PRIVATE)
    val existing = prefs.getStringSet("notes_set", mutableSetOf()) ?: mutableSetOf()

    val updated = existing.toMutableSet()
    updated.add(note)

    prefs.edit().putStringSet("notes_set", updated).apply()
}
fun getNotes(context: Context): List<String> {

    val prefs = context.getSharedPreferences("notes", Context.MODE_PRIVATE)
    return prefs.getStringSet("notes_set", emptySet())?.toList() ?: emptyList()
}
fun searchNotes(context: Context, query: String): List<String> {
    return getNotes(context).filter {
        it.contains(query, ignoreCase = true)
    }
}
fun openSpotifySearch(context: Context, query: String) {

    val uri = "spotify:search:${query}".toUri()

    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        setPackage("com.spotify.music")
    }

    try {
        context.startActivity(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Spotify not installed", Toast.LENGTH_SHORT).show()
    }
}
fun openNotificationAccess(context: Context) {
    val intent = Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
    context.startActivity(intent)
}

fun filterNotifications(query: String): List<AppNotification> {

    val lower = query.lowercase()

    return NotificationStore.notifications.filter {
        it.app.lowercase().contains(lower) ||
                it.title.lowercase().contains(lower) ||
                it.text.lowercase().contains(lower)
    }
}
suspend fun summarizeNotifications(notifs: List<AppNotification>): String {

    val text = notifs.joinToString("\n") {
        "${it.app}: ${it.title} - ${it.text}"
    }

    return try {
        val response = RetrofitClient.api.summarizeNotifications(
            mapOf("text" to text)
        )
        response["summary"] ?: "No summary"
    } catch (e: Exception) {
        "Failed to summarize"
    }
}

fun toggleFlashlight(context: Context, turnOn: Boolean) {

    val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager

    try {
        val cameraId = cameraManager.cameraIdList[0]
        cameraManager.setTorchMode(cameraId, turnOn)
    } catch (e: Exception) {
        Toast.makeText(context, "Flashlight not available", Toast.LENGTH_SHORT).show()
    }
}

fun adjustVolume(context: Context, mode: String) {

    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager

    val stream = android.media.AudioManager.STREAM_MUSIC

    val current = audioManager.getStreamVolume(stream)
    val max = audioManager.getStreamMaxVolume(stream)

    val step = (max / 20).coerceAtLeast(1) // always at least 1 step

    val newVolume = when (mode) {

        "UP" -> (current + step).coerceAtMost(max)

        "DOWN" -> (current - step).coerceAtLeast(0)

        "MAX" -> max

        "MIN" -> 0

        else -> current
    }

    audioManager.setStreamVolume(stream, newVolume, android.media.AudioManager.FLAG_SHOW_UI)
}

fun openSystemSetting(context: Context, type: String) {

    val intent = when (type.lowercase()) {

        "wifi" -> Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
        "bluetooth" -> Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)
        "display" -> Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS)

        else -> Intent(android.provider.Settings.ACTION_SETTINGS)
    }

    context.startActivity(intent)
}
fun playFromSearch(query: String) {
    spotifyAppRemote?.playerApi?.play("spotify:search:$query")
}
fun playTrackByName(name: String) {

    val track = when (name.lowercase()) {
        "believer" -> "spotify:track:0pqnGHJpmpxLKifKRmU6WP"
        "shape of you" -> "spotify:track:7qiZfU4dY1lWllzX7mPBI3"
        else -> null
    }

    track?.let {
        spotifyAppRemote?.playerApi?.play(it)
    }
}

//Mic
fun startVoiceInput(context: Context, launcher: ActivityResultLauncher<Intent>) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your command")
    }

    try {
        launcher.launch(intent)
    } catch (e: Exception) {
        Toast.makeText(context, "Voice not supported", Toast.LENGTH_SHORT).show()
    }
}


// 🔧 Execution logic
fun executeAction(
    context: Context,
    res: IntentResponse,
    callPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>?,
    smsPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>?,
    contactPermissionLauncher: ManagedActivityResultLauncher<String, Boolean>?,
    onSaveLastAction: (IntentResponse) -> Unit,
    onShowResponse: (String) -> Unit


    ) {



    // 🔥 DEBUG (DO NOT REMOVE)
    Log.d("EXEC_DEBUG", "Action: ${res.action}")
    Log.d("EXEC_DEBUG", "Params: ${res.parameters}")

    // 🔥 ACTION NORMALIZATION (IMPORTANT)
    val rawAction = res.action ?: run {
        onShowResponse("Invalid action from backend")
        return
    }

    val action = when (rawAction) {
        "INCREASE_VOLUME" -> "VOLUME_UP"
        "DECREASE_VOLUME" -> "VOLUME_DOWN"
        else -> rawAction
    }

    val params = res.parameters ?: emptyMap()
    val preMsg = getPreActionMessage(res)
    if (preMsg.isNotBlank()) {
        onShowResponse(preMsg)
    }


    when (action) {

        "MAKE_CALL" -> {

            // 🔐 CALL permission (FIXED)
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CALL_PHONE
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                onSaveLastAction(res)
                callPermissionLauncher!!.launch(Manifest.permission.CALL_PHONE)
                return
            }

            // 🔐 CONTACT permission
            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_CONTACTS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                onSaveLastAction(res)
                callPermissionLauncher!!.launch(Manifest.permission.READ_CONTACTS)
                return
            }

            val name = params["contact_name"]?.toString() ?: ""

            if (name.isBlank()) {
                onShowResponse("Missing contact name")
                return
            }

            val number = getContactNumber(context, name)

            if (number.isNullOrBlank()) {
               onShowResponse("Contact not found")
                return
            }

            Handler(Looper.getMainLooper()).post {
                onShowResponse("Message")
            }

            val intent = Intent(Intent.ACTION_CALL)
            intent.data = "tel:$number".toUri()
            context.startActivity(intent)
            onShowResponse("Calling $name")
        }

        "SEND_SMS" -> {

            if (ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.SEND_SMS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                onSaveLastAction(res)
                smsPermissionLauncher!!.launch(Manifest.permission.SEND_SMS)
                return
            }

            val name = params["contact_name"]?.toString() ?: ""
            val message = params["message"]?.toString() ?: ""

            Log.d("SMS_DEBUG", "Name: $name")
            Log.d("SMS_DEBUG", "Message: $message")

            if (name.isBlank() || message.isBlank()) {
                onShowResponse("Missing SMS details")
                return
            }

            var number = if (name.matches(Regex("\\d+"))) {
                name
            } else {
                getContactNumber(context, name)
            }


            if (number.isNullOrBlank()) {
                onShowResponse("Contact not found")
                Log.d("SMS_DEBUG", "No number found")
                return
            }
            if (!number.startsWith("91")) {
                number = "91$number"
            }

            number = "+$number"

            try {
                val smsManager = SmsManager.getDefault()
                smsManager.sendTextMessage(number, null, message, null, null)



                Log.d("SMS_DEBUG", "SMS sent to $number")

                onShowResponse(getPostActionMessage(res))

            } catch (e: Exception) {
                Log.e("SMS_DEBUG", "SMS failed: ${e.message}")
            }
            onShowResponse("SMS has been sent to $name")
        }

        "OPEN_APP" -> {

            val appName = params["app_name"]?.toString()?.lowercase(Locale.getDefault()) ?: ""
            val success = openApp(context, appName)

            Handler(Looper.getMainLooper()).post {
                if (success) {
                    onShowResponse( "Opening $appName")
                } else {
                    onShowResponse("App not found: $appName")
                }
            }
        }

        "SEND_EMAIL" -> {

            val recipient = params["recipient"]?.toString() ?: ""
            val subject = params["subject"]?.toString() ?: ""
            val message = params["message"]?.toString() ?: ""

            if (recipient.isBlank()) {
                onShowResponse("Missing recipient")
                return
            }

            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "message/rfc822"
                putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, message)
                setPackage("com.google.android.gm") // 🔥 FORCE GMAIL
            }

            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                onShowResponse("Gmail not installed")
            }
        }

        "SEND_WHATSAPP" -> {

            val name = params["contact_name"]?.toString() ?: ""
            val message = params["message"]?.toString() ?: ""

            val number = getContactNumber(context, name)

            if (number.isNullOrBlank()) {
                onShowResponse("Contact not found")
                return
            }

            val cleanNumber = number.replace("\\D".toRegex(), "")

            val uri = "https://api.whatsapp.com/send?phone=$cleanNumber&text=${Uri.encode(message)}".toUri()

            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.whatsapp")
            }

            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                onShowResponse("WhatsApp not installed")
            }
        }

        "SET_REMINDER" -> {

            val content = params["reminder_content"]?.toString() ?: "Reminder"
            val date = params["reminder_date"]?.toString() ?: ""
            val time = params["reminder_time"]?.toString() ?: ""

            val triggerTime = parseDateTime(date, time)

            scheduleReminder(context, content, triggerTime)

            onShowResponse("Reminder set")
        }

        "CREATE_NOTE" -> {

            val note = params["note_content"]?.toString() ?: ""

            if (note.isNotBlank()) {
                saveNote(context, note)
                onShowResponse("Note saved")
            }
        }

        "SEARCH_NOTES" -> {

            val query = params["query"]?.toString() ?: ""

            val results = searchNotes(context, query)

            onShowResponse("No matching notes")
        }

        "SPOTIFY_PLAY" -> {

            val spotifyId = params["spotify_id"]?.toString() ?: ""
            val song = params["song_name"]?.toString() ?: ""

            val isConnected = SpotifyManager.spotifyAppRemote != null

            when {
                // 🎯 If already connected → resume playback
                isConnected -> {
                    SpotifyManager.resume(context)
                }

                // 🎯 Otherwise open specific track
                spotifyId.isNotBlank() -> {
                    openSpotifyUri(context, spotifyId)
                }

                // 🎯 Otherwise search
                song.isNotBlank() -> {
                    openSpotifySearch(context, song)
                }

                else -> {
                    Toast.makeText(context, "No song specified", Toast.LENGTH_SHORT).show()
                }
            }
        }
        "SPOTIFY_NEXT" -> {
            SpotifyManager.ensureConnected(context) {
                SpotifyManager.spotifyAppRemote?.playerApi?.skipNext()
            }
        }

        "SPOTIFY_PREVIOUS" -> {
            SpotifyManager.ensureConnected(context) {
                SpotifyManager.spotifyAppRemote?.playerApi?.skipPrevious()
            }
        }

        "SPOTIFY_PAUSE" -> {
            SpotifyManager.ensureConnected(context) {
                SpotifyManager.spotifyAppRemote?.playerApi?.pause()
            }
        }
        "FLASHLIGHT_ON" -> {
            toggleFlashlight(context, true)
            onShowResponse("Turning on Flashlight")
        }
        "FLASHLIGHT_OFF" -> {
            toggleFlashlight(context, false)
            onShowResponse("Turning off Flashlight")
        }

        "VOLUME_UP" -> {
            adjustVolume(context, "UP")
            onShowResponse("Adjusting Volume")
        }
        "VOLUME_DOWN" -> {
            adjustVolume(context, "DOWN")
            onShowResponse("Adjusting Volume")
        }
        "VOLUME_MAX" -> {
            adjustVolume(context, "MAX")
            onShowResponse("Volume has been set to Maximum")
        }
        "VOLUME_MIN" -> {
            adjustVolume(context, "MIN")
            onShowResponse("Volume has been set to Minimum")
        }

        "OPEN_SETTINGS" -> {

            val type = params["setting"]?.toString() ?: ""
            openSystemSetting(context, type)
            onShowResponse("Opening Settings")
        }

        "GENERAL_CHAT" -> {

            val response = params["response"]?.toString() ?: "I didn't understand that."
            onShowResponse(response)
        }

        "OPEN_URL" -> {

            var url = params["url"]?.toString() ?: ""
            val possibleApp = url.substringBefore(".")
            val opened = openApp(context, possibleApp)

            if (opened) {
                onShowResponse("Opening $possibleApp")
                return
            }

            if (!url.startsWith("http")) {
                url = "https://$url"
            }

            val intent = Intent(Intent.ACTION_VIEW, url.toUri())
            context.startActivity(intent)
        }
    }
}
@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    AccsandroidTheme {
        Greeting(modifier = Modifier)
    }
}

@Composable
fun Greeting(modifier: Modifier.Companion) {
    TODO("Not yet implemented")
}