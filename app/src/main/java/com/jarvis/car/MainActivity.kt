package com.jarvis.car

import android.Manifest
import android.app.Activity
import android.app.PendingIntent
import android.app.RemoteAction
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import android.app.PictureInPictureParams
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.KeyboardVoice
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jarvis.car.core.bluetooth.ClassicSppTransport
import com.jarvis.car.ai.JarvisIntelligenceManager
import com.jarvis.car.ai.ConversationMessage
import com.jarvis.car.ai.IntelligenceDiagnostics
import com.jarvis.car.ai.JarvisPowerState
import com.jarvis.car.data.obd.Elm327Client
import com.jarvis.car.data.obd.ObdRepositoryImpl
import com.jarvis.car.domain.model.BluetoothDeviceInfo
import com.jarvis.car.domain.model.Telemetry
import com.jarvis.car.voice.JarvisVoiceService
import com.jarvis.car.voice.ProactiveCommentaryEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Void = Color(0xFF060708)
private val Panel = Color(0xFF101214)
private val PanelRaised = Color(0xFF15181B)
private val Gold = Color(0xFFD7A441)
private val GoldBright = Color(0xFFFFD98A)
private val GoldDim = Color(0xFF7E6028)
private val TextPrimary = Color(0xFFE8E4DC)
private val TextMuted = Color(0xFF898B8B)
private val Divider = Color(0xFF2B2D2D)
private val Error = Color(0xFFE07A68)

class MainActivity : ComponentActivity() {
    private val pipMode = mutableStateOf(false)
    internal var pipVoiceToggle: (() -> Unit)? = null
    private val pipReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_TOGGLE_VOICE -> pipVoiceToggle?.invoke()
                ACTION_EXIT_PIP -> returnToFullExperience()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter().apply {
            addAction(ACTION_TOGGLE_VOICE)
            addAction(ACTION_EXIT_PIP)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(pipReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(pipReceiver, filter)
        setContent { JarvisApp(this@MainActivity, pipMode.value) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipMode.value = isInPictureInPictureMode
    }

    override fun onDestroy() {
        unregisterReceiver(pipReceiver)
        super.onDestroy()
    }

    fun enterJarvisPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        setPictureInPictureParams(buildPipParams(commentaryEnabled = true))
        enterPictureInPictureMode(buildPipParams(commentaryEnabled = true))
    }

    fun updatePipActions(commentaryEnabled: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && pipMode.value) {
            setPictureInPictureParams(buildPipParams(commentaryEnabled))
        }
    }

    private fun buildPipParams(commentaryEnabled: Boolean): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val toggleTitle = if (commentaryEnabled) "Mute JARVIS commentary" else "Unmute JARVIS commentary"
            val toggleIcon = if (commentaryEnabled) android.R.drawable.ic_lock_silent_mode else android.R.drawable.ic_lock_silent_mode_off
            val toggleIntent = PendingIntent.getBroadcast(this, 401, pipIntent(ACTION_TOGGLE_VOICE), pendingIntentFlags())
            val exitIntent = PendingIntent.getBroadcast(this, 402, pipIntent(ACTION_EXIT_PIP), pendingIntentFlags())
            builder.setActions(listOf(
                RemoteAction(Icon.createWithResource(this, toggleIcon), toggleTitle, toggleTitle, toggleIntent),
                RemoteAction(Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Return to JARVIS", "Return to full JARVIS", exitIntent)
            ))
        }
        return builder.build()
    }

    private fun pipIntent(action: String) = Intent(action).setPackage(packageName)

    private fun pendingIntentFlags(): Int = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

    private fun returnToFullExperience() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    companion object {
        private const val ACTION_TOGGLE_VOICE = "com.jarvis.car.action.TOGGLE_VOICE"
        private const val ACTION_EXIT_PIP = "com.jarvis.car.action.EXIT_PIP"
    }
}

class JarvisViewModel : ViewModel() {
    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()
    private val _status = MutableStateFlow("Disconnected")
    val status: StateFlow<String> = _status.asStateFlow()
    private var repo: ObdRepositoryImpl? = null

    fun connect(context: Context, device: BluetoothDeviceInfo, onReady: () -> Unit) {
        viewModelScope.launch {
            _status.value = "Connecting..."
            runCatching {
                val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
                val transport = ClassicSppTransport(manager.adapter)
                transport.connect(device)
                val repository = ObdRepositoryImpl(Elm327Client(transport))
                repository.initialize()
                repo = repository
                _status.value = "Connected • ${device.name}"
                onReady()
                repository.telemetry().collect { reading ->
                    // Discard failed polling cycles and retain the last confirmed reading.
                    if (!reading.isStale) _telemetry.value = reading
                }
            }.onFailure { _status.value = it.message ?: "Connection failed" }
        }
    }

    fun disconnect() {
        viewModelScope.launch {
            repo?.disconnect()
            repo = null
            _telemetry.value = Telemetry()
            _status.value = "Disconnected"
        }
    }
}

private object JarvisViewModelFactory : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(JarvisViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return JarvisViewModel() as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}

private enum class ReactorState { Offline, Initializing, Connecting, Connected, Error }

@Composable
private fun JarvisApp(activity: MainActivity, pipMode: Boolean, vm: JarvisViewModel = viewModel(factory = JarvisViewModelFactory)) {
    val context = LocalContext.current
    val status by vm.status.collectAsStateWithLifecycle()
    val telemetry by vm.telemetry.collectAsStateWithLifecycle()
    var screen by remember { mutableStateOf("dashboard") }
    var bootComplete by remember { mutableStateOf(false) }
    var showApiBody by remember { mutableStateOf(false) }
    val permissions = remember {
        if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyArray()
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    val voiceService = remember { JarvisVoiceService(context) }
    val commentaryEngine = remember(vm, voiceService) {
        ProactiveCommentaryEngine(vm.telemetry, vm.status, voiceService, context)
    }
    val intelligenceManager = remember(vm, voiceService, commentaryEngine) {
        JarvisIntelligenceManager(vm.telemetry, vm.status, commentaryEngine.enabled, voiceService)
    }
    val powerState by intelligenceManager.powerState.collectAsStateWithLifecycle()
    val conversation by intelligenceManager.conversation.collectAsStateWithLifecycle()
    val intelligenceDiagnostics by intelligenceManager.diagnostics.collectAsStateWithLifecycle()
    val commentaryEnabled by commentaryEngine.enabled.collectAsStateWithLifecycle()
    val voiceLabel by voiceService.voiceLabel.collectAsStateWithLifecycle()
    val voiceSpeaking by voiceService.speaking.collectAsStateWithLifecycle()
    val voiceAmplitude by voiceService.speechAmplitude.collectAsStateWithLifecycle()
    val audioAmplitudeAvailable by voiceService.audioAmplitudeAvailable.collectAsStateWithLifecycle()
    KeepScreenAwake(active = !pipMode)
    DisposableEffect(intelligenceManager, voiceService) {
        onDispose {
            intelligenceManager.close()
            commentaryEngine.close()
            voiceService.close()
        }
    }
    DisposableEffect(commentaryEngine) {
        activity.pipVoiceToggle = { commentaryEngine.setEnabled(!commentaryEngine.enabled.value) }
        onDispose { activity.pipVoiceToggle = null }
    }
    LaunchedEffect(commentaryEnabled, pipMode) { activity.updatePipActions(commentaryEnabled) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(850)
        bootComplete = true
    }

    MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme(background = Void, surface = Panel, primary = Gold, onPrimary = Void, onBackground = TextPrimary, onSurface = TextPrimary)) {
        Surface(Modifier.fillMaxSize(), color = Void) {
            Box(Modifier.fillMaxSize()) {
                if (!bootComplete) StartupScreen()
                else if (pipMode) PipJarvisScreen(status, powerState, voiceSpeaking, voiceAmplitude, audioAmplitudeAvailable)
                else when (screen) {
                    "connect" -> ConnectionScreen(null, status, { screen = "dashboard" }, { device -> vm.connect(context, device) { screen = "dashboard" } }, { if (permissions.isNotEmpty()) permissionLauncher.launch(permissions) })
                    else -> CommandCentre(
                        status = status,
                        telemetry = telemetry,
                        powerState = powerState,
                        conversation = conversation,
                        diagnostics = intelligenceDiagnostics,
                        nextRequestAtMillis = intelligenceDiagnostics.nextRequestAtMillis,
                        commentaryEnabled = commentaryEnabled,
                        voiceLabel = voiceLabel,
                        voiceSpeaking = voiceSpeaking,
                        voiceAmplitude = voiceAmplitude,
                        audioAmplitudeAvailable = audioAmplitudeAvailable,
                        openConnect = { screen = "connect" },
                        disconnect = { vm.disconnect() },
                        toggleCommentary = { commentaryEngine.setEnabled(!commentaryEnabled) },
                        testVoice = { voiceService.testVoice() },
                        enterPip = { activity.enterJarvisPip() },
                        togglePower = { intelligenceManager.togglePower() },
                        openApiBody = { showApiBody = true },
                        testApi = { intelligenceManager.runFixtureRequest() }
                    )
                }
                if (showApiBody) {
                    ApiRequestBodyDialog(intelligenceDiagnostics.lastApiRequestBody) { showApiBody = false }
                }
            }
        }
    }
}

@Composable
private fun StartupScreen() {
    val transition = rememberInfiniteTransition(label = "startup")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(3_600, easing = LinearEasing)), label = "startup-rotation")
    val core by transition.animateFloat(.55f, 1f, infiniteRepeatable(tween(1_100), RepeatMode.Reverse), label = "startup-core")
    Column(Modifier.fillMaxSize().background(Void), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        ArcReactor(ReactorState.Initializing, Modifier.size(210.dp), rotation, core)
        Spacer(Modifier.height(30.dp))
        Text("J.A.R.V.I.S.", color = TextPrimary, fontSize = 28.sp, letterSpacing = 7.sp, fontWeight = FontWeight.Light)
        Spacer(Modifier.height(10.dp))
        Text("PERSONAL VEHICLE INTELLIGENCE", color = Gold, fontSize = 10.sp, letterSpacing = 2.5.sp)
        Spacer(Modifier.height(28.dp))
        Text("SYSTEM INITIALIZATION  /  ONLINE", color = TextMuted, fontSize = 10.sp, letterSpacing = 1.5.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun KeepScreenAwake(active: Boolean) {
    val context = LocalContext.current
    val window = (context as? Activity)?.window
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(window, lifecycleOwner) {
        fun setKeepScreenOn(enabled: Boolean) {
            if (enabled) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> setKeepScreenOn(active)
                Lifecycle.Event.ON_STOP -> setKeepScreenOn(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) setKeepScreenOn(active)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            setKeepScreenOn(false)
        }
    }
}

@Composable
private fun CommandCentre(
    status: String,
    telemetry: Telemetry,
    powerState: JarvisPowerState,
    conversation: List<ConversationMessage>,
    diagnostics: IntelligenceDiagnostics,
    nextRequestAtMillis: Long?,
    commentaryEnabled: Boolean,
    voiceLabel: String,
    voiceSpeaking: Boolean,
    voiceAmplitude: Float,
    audioAmplitudeAvailable: Boolean,
    openConnect: () -> Unit,
    disconnect: () -> Unit,
    toggleCommentary: () -> Unit,
    testVoice: () -> Unit,
    enterPip: () -> Unit,
    togglePower: () -> Unit,
    openApiBody: () -> Unit,
    testApi: () -> Unit
) {
    val jarvisState = jarvisReactorState(powerState)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val landscape = maxWidth > maxHeight
        if (landscape) {
            Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
                CommandHeader(status, openConnect, enterPip)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    IdentityPanel(jarvisState, powerState, status, voiceSpeaking, voiceAmplitude, audioAmplitudeAvailable, openConnect, disconnect, togglePower, Modifier.widthIn(max = 360.dp).weight(.38f))
                    Column(Modifier.weight(.62f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        ConversationPanel(conversation, diagnostics, nextRequestAtMillis, Modifier.weight(.48f).fillMaxWidth())
                        TelemetryPanel(telemetry, Modifier.weight(.52f).fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(14.dp))
                ControlStrip(openConnect, commentaryEnabled, voiceLabel, toggleCommentary, testVoice, testApi)
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)) {
                CommandHeader(status, openConnect, enterPip)
                Spacer(Modifier.height(14.dp))
                IdentityPanel(jarvisState, powerState, status, voiceSpeaking, voiceAmplitude, audioAmplitudeAvailable, openConnect, disconnect, togglePower, Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                ConversationPanel(conversation, diagnostics, nextRequestAtMillis, Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                TelemetryPanel(telemetry, Modifier.fillMaxWidth())
                Spacer(Modifier.height(14.dp))
                ControlStrip(openConnect, commentaryEnabled, voiceLabel, toggleCommentary, testVoice, testApi)
            }
        }
        ApiActivityIndicator(diagnostics, Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 86.dp), openApiBody)
    }
}

@Composable
private fun CommandHeader(status: String, openConnect: () -> Unit, enterPip: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("J.A.R.V.I.S.", color = TextPrimary, fontSize = 23.sp, letterSpacing = 4.sp, fontWeight = FontWeight.Light)
            Text("VEHICLE INTELLIGENCE / 2050", color = Gold, fontSize = 9.sp, letterSpacing = 2.sp, fontFamily = FontFamily.Monospace)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = enterPip) { Icon(Icons.Default.PictureInPictureAlt, "Enter floating mode", tint = Gold) }
            StatusChip(status, openConnect)
        }
    }
}

@Composable
private fun IdentityPanel(state: ReactorState, powerState: JarvisPowerState, status: String, voiceSpeaking: Boolean, voiceAmplitude: Float, audioAmplitudeAvailable: Boolean, openConnect: () -> Unit, disconnect: () -> Unit, togglePower: () -> Unit, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(PanelRaised, Panel))).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("CORE IDENTITY", color = TextMuted, fontSize = 9.sp, letterSpacing = 2.2.sp, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        ArcReactor(
            state,
            Modifier.size(210.dp).clickable(enabled = powerState == JarvisPowerState.OFF || powerState == JarvisPowerState.ONLINE, onClick = togglePower),
            voiceSpeaking = voiceSpeaking,
            voiceAmplitude = voiceAmplitude,
            audioAmplitudeAvailable = audioAmplitudeAvailable
        )
        Spacer(Modifier.height(8.dp))
        Text(powerStateLabel(powerState), color = if (powerState == JarvisPowerState.ONLINE) Gold else TextMuted, fontSize = 10.sp, letterSpacing = 1.6.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(6.dp))
        Text("HYUNDAI EON", color = TextPrimary, fontSize = 20.sp, letterSpacing = 2.sp, fontWeight = FontWeight.Light)
        Text("PERSONAL VEHICLE LINK", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.8.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.height(20.dp))
        ConnectionReadout(status)
        Spacer(Modifier.height(16.dp))
        if (state == ReactorState.Connected) {
            Button(onClick = disconnect, colors = ButtonDefaults.buttonColors(containerColor = Gold.copy(alpha = .12f), contentColor = Gold), shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.PowerSettingsNew, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)); Text("DISCONNECT", fontSize = 11.sp, letterSpacing = 1.sp)
            }
        } else {
            Button(onClick = openConnect, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Void), shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.Bluetooth, null, Modifier.size(16.dp)); Spacer(Modifier.width(8.dp)); Text("SELECT OBD2", fontSize = 11.sp, letterSpacing = 1.sp)
            }
        }
    }
}

@Composable
private fun ConnectionReadout(status: String) {
    val state = reactorState(status)
    val highlight = if (state == ReactorState.Error) Error else Gold
    Column(Modifier.fillMaxWidth().border(1.dp, Divider, RoundedCornerShape(10.dp)).padding(14.dp)) {
        ReadoutLine("LINK STATE", readableStatus(status), state == ReactorState.Connected, highlight)
        ReadoutLine("ADAPTER", if (state == ReactorState.Connected) status.substringAfter("• ", "ELM327") else "N/A", state == ReactorState.Connected, highlight)
        ReadoutLine("ECU CHANNEL", if (state == ReactorState.Connected) "ACTIVE" else "STANDBY", state == ReactorState.Connected, highlight)
    }
}

@Composable
private fun ConversationPanel(messages: List<ConversationMessage>, diagnostics: IntelligenceDiagnostics, nextRequestAtMillis: Long?, modifier: Modifier) {
    val latest = messages.lastOrNull()
    var revealed by remember(latest?.id) { mutableStateOf("") }
    LaunchedEffect(latest?.id, latest?.text) {
        val text = latest?.text.orEmpty()
        revealed = ""
        if (text.isBlank()) return@LaunchedEffect
        if (text.length > 110) {
            text.split(" ").fold("") { shown, word ->
                val next = if (shown.isBlank()) word else "$shown $word"
                revealed = next
                kotlinx.coroutines.delay(72L)
                next
            }
        } else {
            text.forEachIndexed { index, _ ->
                revealed = text.substring(0, index + 1)
                kotlinx.coroutines.delay(if (text[index].isWhitespace()) 42L else 24L)
            }
        }
    }
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(Brush.verticalGradient(listOf(PanelRaised, Panel))).padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("J.A.R.V.I.S. TALKBACK", color = Gold, fontSize = 10.sp, letterSpacing = 2.2.sp)
                Text("CONVERSATIONAL VEHICLE INTELLIGENCE", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
            }
            NextObservationCountdown(nextRequestAtMillis)
        }
        Spacer(Modifier.height(18.dp))
        if (latest == null) {
            val message = when (diagnostics.connectionStatus) {
                "Waiting for vehicle" -> "Please connect the OBD2 adapter so I can begin the diagnostic."
                "Waiting for fresh telemetry" -> "Waiting for a fresh vehicle telemetry sample."
                "Requesting" -> "I am diagnosing the vehicle now, Sir."
                "Error" -> "The diagnostic service is temporarily unavailable. I will try again on the next cycle."
                else -> "Activate the Arc Reactor to bring J.A.R.V.I.S. online."
            }
            Text(message, color = TextMuted, fontSize = 15.sp, lineHeight = 23.sp)
        } else {
            Text(revealed, color = TextPrimary, fontSize = 20.sp, lineHeight = 29.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(8.dp))
            Text("${latest.priority?.uppercase(Locale.US) ?: "OBSERVATION"}  /  ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(latest.timestampMillis))}", color = GoldDim, fontSize = 9.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace)
        }
        if (messages.size > 1) {
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
            LazyColumn(Modifier.heightIn(max = 96.dp), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(top = 10.dp)) {
                items(messages.dropLast(1), key = { it.id }) { message ->
                    Text("${SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(message.timestampMillis))}  ${message.text}", color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp)
                }
            }
        }
    }
}

@Composable
private fun ApiActivityIndicator(diagnostics: IntelligenceDiagnostics, modifier: Modifier, onClick: () -> Unit) {
    val requesting = diagnostics.connectionStatus == "Requesting"
    val transition = rememberInfiniteTransition(label = "api-indicator")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "api-indicator-rotation")
    val (label, color) = when {
        requesting -> "API / DIAGNOSING" to Gold
        diagnostics.connectionStatus == "Waiting for vehicle" -> "API / WAITING FOR OBD2" to GoldDim
        diagnostics.connectionStatus == "Waiting for fresh telemetry" -> "API / WAITING DATA" to GoldDim
        diagnostics.connectionStatus == "Error" -> "API / RETRY NEXT CYCLE" to Error
        diagnostics.lastHttpStatus != null -> "API / HTTP ${diagnostics.lastHttpStatus}" to GoldDim
        else -> "API / STANDBY" to TextMuted
    }
    Row(modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick).background(PanelRaised.copy(alpha = .96f)).border(1.dp, color.copy(alpha = .55f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(16.dp)) {
            rotate(if (requesting) rotation else 0f) {
                drawArc(color, -70f, if (requesting) 250f else 110f, false, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
            }
        }
        Spacer(Modifier.width(7.dp))
        Text(label, color = color, fontSize = 8.sp, letterSpacing = .7.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun ApiRequestBodyDialog(body: String?, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth(.92f).clip(RoundedCornerShape(16.dp)).background(PanelRaised).border(1.dp, Gold.copy(alpha = .55f), RoundedCornerShape(16.dp)).padding(18.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SUPABASE POST BODY", color = Gold, fontSize = 12.sp, letterSpacing = 1.8.sp)
                    Text("LAST LIVE TELEMETRY REQUEST", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace)
                }
                Text("CLOSE", color = Gold, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp))
            }
            Spacer(Modifier.height(14.dp))
            Text(
                body ?: "No API request has been sent yet. J.A.R.V.I.S. is waiting for connected, fresh OBD2 telemetry.",
                color = TextPrimary,
                fontSize = 11.sp,
                lineHeight = 17.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()).background(Void, RoundedCornerShape(10.dp)).padding(14.dp)
            )
        }
    }
}

@Composable
private fun NextObservationCountdown(nextRequestAtMillis: Long?) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(1_000L)
            now = System.currentTimeMillis()
        }
    }
    val remaining = nextRequestAtMillis?.let { ((it - now).coerceAtLeast(0L) + 999L) / 1_000L }
    Text(if (remaining == null) "STANDBY" else "NEXT ${remaining}s", color = GoldDim, fontSize = 9.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace)
}

@Composable
private fun ReadoutLine(label: String, value: String, active: Boolean, accent: Color) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (active) accent else Divider))
        Text(label, color = TextMuted, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 9.dp).weight(1f))
        Text(value.uppercase(), color = if (active) accent else TextPrimary, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun TelemetryPanel(t: Telemetry, modifier: Modifier) {
    val age = t.lastUpdatedMillis?.let { (System.currentTimeMillis() - it).coerceAtLeast(0L) }
    val streamLabel = if (age != null && age <= 8_000L) "REAL-TIME" else "LAST REAL-TIME"
    Column(modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()).clip(RoundedCornerShape(18.dp)).background(Panel).padding(horizontal = 22.dp, vertical = 20.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("LIVE TELEMETRY", color = Gold, fontSize = 10.sp, letterSpacing = 2.2.sp)
                Text("ECU DATA STREAM", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace)
            }
            Text(streamLabel, color = if (streamLabel == "REAL-TIME") Gold else GoldDim, fontSize = 9.sp, letterSpacing = 1.2.sp, fontFamily = FontFamily.Monospace)
        }
        Spacer(Modifier.height(14.dp))
        TelemetryRow("ENGINE RPM", t.rpm?.let { "$it rpm" })
        TelemetryRow("VEHICLE SPEED", t.speedKph?.let { "$it km/h" })
        TelemetryRow("COOLANT TEMPERATURE", t.coolantC?.let { "$it °C" })
        TelemetryRow("THROTTLE POSITION", t.throttlePercent?.let { "%.1f %%".format(Locale.US, it) })
        TelemetryRow("ENGINE LOAD", t.engineLoadPercent?.let { "%.1f %%".format(Locale.US, it) })
        TelemetryRow("INTAKE AIR TEMPERATURE", t.intakeAirC?.let { "$it °C" })
        TelemetryRow("ADAPTER VOLTAGE", t.adapterVoltage?.let { "%.1f V".format(Locale.US, it) })
        val updated = t.lastUpdatedMillis?.let { SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(it)) } ?: "N/A"
        Spacer(Modifier.height(10.dp))
        Text("LAST REAL-TIME READING  $updated", color = if (streamLabel == "REAL-TIME") TextMuted else GoldDim, fontSize = 9.sp, fontFamily = FontFamily.Monospace, letterSpacing = .6.sp)
    }
}

@Composable
private fun TelemetryRow(label: String, value: String?) {
    val display = value ?: "N/A"
    Column {
        Row(Modifier.fillMaxWidth().padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextMuted, fontSize = 10.sp, letterSpacing = .8.sp, modifier = Modifier.weight(1f))
            Text(display, color = if (value == null) TextMuted else TextPrimary, fontSize = 17.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Divider))
    }
}

@Composable
private fun ControlStrip(openConnect: () -> Unit, commentaryEnabled: Boolean, voiceLabel: String, toggleCommentary: () -> Unit, testVoice: () -> Unit, testApi: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        VoiceControl(commentaryEnabled, voiceLabel, toggleCommentary, testVoice)
        ConnectorIndicator("OBD2", true, Icons.Default.Bluetooth, openConnect)
        ConnectorIndicator("DASHCAM", false, Icons.Default.CameraAlt, {})
        if (BuildConfig.DEBUG) {
            Button(
                onClick = testApi,
                colors = ButtonDefaults.buttonColors(containerColor = Gold.copy(alpha = .14f), contentColor = Gold),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) { Text("TEST API", fontSize = 9.sp, letterSpacing = .8.sp, fontFamily = FontFamily.Monospace) }
        }
    }
}

@Composable
private fun VoiceControl(enabled: Boolean, voiceLabel: String, toggle: () -> Unit, testVoice: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(12.dp)).background(PanelRaised).border(1.dp, if (enabled) Gold.copy(alpha = .45f) else Divider, RoundedCornerShape(12.dp)).padding(horizontal = 11.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clickable(onClick = toggle).padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.KeyboardVoice, "Toggle proactive voice commentary", tint = if (enabled) Gold else GoldDim, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(8.dp))
            Column {
                Text("AUTO VOICE", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.sp)
                Text(if (enabled) "ENABLED" else "DISABLED", color = if (enabled) Gold else GoldDim, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.width(1.dp).height(27.dp).background(Divider))
        Spacer(Modifier.width(4.dp))
        IconButton(onClick = testVoice, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.KeyboardVoice, "Test selected voice", tint = if (enabled) TextPrimary else TextMuted, modifier = Modifier.size(17.dp))
        }
        Text(voiceLabel.substringBefore(" / ").take(10), color = TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.widthIn(max = 82.dp))
    }
}

@Composable
private fun ConnectorIndicator(label: String, active: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = active, onClick = onClick).background(if (active) Gold.copy(alpha = .08f) else PanelRaised).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (active) Gold else TextMuted, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(7.dp))
        Column {
            Text(label, color = if (active) TextPrimary else TextMuted, fontSize = 9.sp, letterSpacing = .8.sp)
            Text(if (active) "AVAILABLE" else "COMING SOON", color = if (active) Gold else TextMuted, fontSize = 8.sp, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun StatusChip(status: String, openConnect: () -> Unit) {
    val state = reactorState(status)
    val color = when (state) { ReactorState.Connected -> Gold; ReactorState.Error -> Error; else -> TextMuted }
    Row(Modifier.clip(RoundedCornerShape(50)).clickable(onClick = openConnect).border(1.dp, color.copy(alpha = .45f), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Text(readableStatus(status), color = color, fontSize = 9.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 7.dp))
    }
}

@Composable
private fun ArcReactor(
    state: ReactorState,
    modifier: Modifier,
    rotationOverride: Float? = null,
    intensityOverride: Float? = null,
    voiceSpeaking: Boolean = false,
    voiceAmplitude: Float = 0f,
    audioAmplitudeAvailable: Boolean = false
) {
    val activation = remember(state) { Animatable(if (state == ReactorState.Initializing) 0f else 1f) }
    LaunchedEffect(state) {
        if (state == ReactorState.Initializing) activation.animateTo(1f, tween(1_450))
    }
    val transition = rememberInfiniteTransition(label = "reactor-$state")
    val rotation by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(if (state == ReactorState.Connecting) 3_200 else 12_000, easing = LinearEasing)), label = "reactor-rotation")
    val pulse by transition.animateFloat(.72f, 1f, infiniteRepeatable(tween(if (state == ReactorState.Offline) 2_800 else 1_800), RepeatMode.Reverse), label = "reactor-pulse")
    val animatedIntensity by animateFloatAsState(if (state == ReactorState.Offline) .45f else 1f, tween(500), label = "reactor-intensity")
    val angle = rotationOverride ?: rotation
    val speechLevel = if (voiceSpeaking) {
        if (audioAmplitudeAvailable) voiceAmplitude.coerceIn(0f, 1f) else .38f
    } else 0f
    val voiceGlow by animateFloatAsState(speechLevel, tween(160), label = "reactor-voice-glow")
    val intensity = intensityOverride ?: (animatedIntensity * pulse + voiceGlow * .28f).coerceIn(0f, 1.25f)
    val core = when (state) { ReactorState.Error -> Error; ReactorState.Offline -> GoldDim; else -> Gold }
    val activationProgress = activation.value
    Canvas(modifier.alpha(intensity)) {
        val center = this.center
        val radius = size.minDimension / 2f
        val voiceScale = 1f + voiceGlow * .1f
        drawCircle(core.copy(alpha = .08f + voiceGlow * .12f), radius = radius * voiceScale)
        drawCircle(core.copy(alpha = .22f + voiceGlow * .15f), radius = radius * .67f * voiceScale, style = Stroke(width = 2f + voiceGlow * 2f))
        if (activationProgress > .18f) drawCircle(core.copy(alpha = .16f * activationProgress), radius = radius * .86f, style = Stroke(width = 1.4f))
        if (activationProgress > .46f) drawCircle(core.copy(alpha = .24f * activationProgress), radius = radius * .74f, style = Stroke(width = 1.8f))
        if (activationProgress > .76f) drawCircle(core.copy(alpha = .34f * activationProgress), radius = radius * .57f, style = Stroke(width = 2.2f))
        rotate(angle, center) {
            drawArc(core, 20f, 105f, false, style = Stroke(width = 4f, cap = StrokeCap.Round))
            drawArc(core.copy(alpha = .6f), 200f, 85f, false, style = Stroke(width = 2f, cap = StrokeCap.Round))
            drawLine(core, Offset(center.x - radius * .78f, center.y), Offset(center.x - radius * .54f, center.y), strokeWidth = 2f)
            drawLine(core, Offset(center.x + radius * .54f, center.y), Offset(center.x + radius * .78f, center.y), strokeWidth = 2f)
        }
        drawCircle(core.copy(alpha = .18f), radius = radius * .43f)
        drawCircle(core, radius = radius * .22f)
        drawCircle(GoldBright.copy(alpha = .8f), radius = radius * .1f)
        if (voiceGlow > .02f) {
            drawArc(core.copy(alpha = .34f + voiceGlow * .3f), 0f, 360f, false, style = Stroke(width = 1.5f + voiceGlow * 2f))
            drawArc(core.copy(alpha = .55f), -90f, 120f + voiceGlow * 160f, false, style = Stroke(width = 2f, cap = StrokeCap.Round))
        }
    }
}

@Composable
private fun PipJarvisScreen(status: String, powerState: JarvisPowerState, voiceSpeaking: Boolean, voiceAmplitude: Float, audioAmplitudeAvailable: Boolean) {
    val state = jarvisReactorState(powerState)
    Box(Modifier.fillMaxSize().background(Void), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            ArcReactor(
                state = state,
                modifier = Modifier.size(132.dp),
                voiceSpeaking = voiceSpeaking,
                voiceAmplitude = voiceAmplitude,
                audioAmplitudeAvailable = audioAmplitudeAvailable
            )
            Spacer(Modifier.height(4.dp))
            Text("J.A.R.V.I.S.", color = TextPrimary, fontSize = 12.sp, letterSpacing = 2.5.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(if (state == ReactorState.Connected) Gold else TextMuted))
                Text("  ${powerStateLabel(powerState)}", color = if (state == ReactorState.Connected) Gold else TextMuted, fontSize = 8.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace)
                if (voiceSpeaking) Text("  /  VOICE", color = GoldBright, fontSize = 8.sp, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun ConnectionScreen(selected: BluetoothDeviceInfo?, status: String, onBack: () -> Unit, onConnect: (BluetoothDeviceInfo) -> Unit, requestPermissions: () -> Unit) {
    val context = LocalContext.current
    val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    val hasPermission = Build.VERSION.SDK_INT < 31 || ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    val devices = remember(hasPermission) { if (hasPermission) ClassicSppTransport(manager.adapter).pairedDevices() else emptyList() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = Gold) }
            Column {
                Text("OBD2 DEVICE LINK", color = TextPrimary, fontSize = 20.sp, letterSpacing = 2.sp)
                Text("PAIRED BLUETOOTH ADAPTERS", color = TextMuted, fontSize = 9.sp, letterSpacing = 1.4.sp, fontFamily = FontFamily.Monospace)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Select a paired ELM327 adapter. The existing Classic SPP transport will be used.", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        Spacer(Modifier.height(14.dp))
        if (status != "Disconnected") Text(readableStatus(status), color = if (reactorState(status) == ReactorState.Error) Error else Gold, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        if (!hasPermission) {
            Button(onClick = requestPermissions, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Void), modifier = Modifier.padding(16.dp)) { Text("GRANT BLUETOOTH ACCESS", fontSize = 11.sp, letterSpacing = 1.sp) }
        } else if (devices.isEmpty()) {
            Text("NO PAIRED BLUETOOTH DEVICES FOUND", color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.padding(16.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) { items(devices) { device -> DeviceRow(device, device == selected) { onConnect(device) } } }
    }
}

@Composable
private fun DeviceRow(device: BluetoothDeviceInfo, selected: Boolean, click: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = click), colors = CardDefaults.cardColors(containerColor = if (selected) Gold.copy(alpha = .12f) else Panel), shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bluetooth, null, tint = Gold, modifier = Modifier.size(25.dp))
            Spacer(Modifier.width(15.dp))
            Column(Modifier.weight(1f)) { Text(device.name, color = TextPrimary, fontSize = 16.sp); Text(device.address, color = TextMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
            Text("LINK", color = Gold, fontSize = 9.sp, letterSpacing = 1.sp)
        }
    }
}

private fun reactorState(status: String): ReactorState = when {
    status.startsWith("Connected") -> ReactorState.Connected
    status.startsWith("Connecting") -> ReactorState.Connecting
    status == "Disconnected" -> ReactorState.Offline
    status.isBlank() -> ReactorState.Initializing
    else -> ReactorState.Error
}

private fun jarvisReactorState(powerState: JarvisPowerState): ReactorState = when (powerState) {
    JarvisPowerState.OFF -> ReactorState.Offline
    JarvisPowerState.POWERING_UP -> ReactorState.Initializing
    JarvisPowerState.ONLINE -> ReactorState.Connected
    JarvisPowerState.POWERING_DOWN -> ReactorState.Offline
}

private fun powerStateLabel(powerState: JarvisPowerState): String = when (powerState) {
    JarvisPowerState.OFF -> "JARVIS POWER / OFFLINE"
    JarvisPowerState.POWERING_UP -> "JARVIS POWER / INITIALIZING"
    JarvisPowerState.ONLINE -> "JARVIS POWER / ONLINE"
    JarvisPowerState.POWERING_DOWN -> "JARVIS POWER / STANDING BY"
}

private fun readableStatus(status: String): String = when {
    status.startsWith("Connected") -> "CONNECTED"
    status.startsWith("Connecting") -> "CONNECTING"
    status == "Disconnected" -> "OFFLINE"
    status.isBlank() -> "INITIALIZING"
    else -> "LINK ERROR"
}
