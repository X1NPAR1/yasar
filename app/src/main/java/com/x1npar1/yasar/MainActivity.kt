package com.x1npar1.yasar

import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.x1npar1.yasar.automation.DeviceController
import com.x1npar1.yasar.core.ui.YasarTheme
import com.x1npar1.yasar.data.db.MessageDao
import com.x1npar1.yasar.data.secure.ApiKeyType
import com.x1npar1.yasar.data.secure.KeyStore
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.settings.ui.SettingsScreen
import com.x1npar1.yasar.ui.HomeScreen
import com.x1npar1.yasar.ui.HomeStatus
import com.x1npar1.yasar.ui.Permissions
import com.x1npar1.yasar.ui.PermissionsScreen
import com.x1npar1.yasar.voice.YasarVoiceService
import com.x1npar1.yasar.voice.session.VoiceSession
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var settings: SettingsSource

    @Inject lateinit var session: VoiceSession

    @Inject lateinit var messages: MessageDao

    @Inject lateinit var keys: KeyStore

    @Inject lateinit var device: DeviceController

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Long-press-home "assist" gesture starts a session directly.
        if (intent?.action == Intent.ACTION_ASSIST) session.onWake()
        setContent {
            YasarTheme {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { Root() }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_ASSIST) session.onWake()
    }

    @Composable
    private fun Root() {
        val s by settings.settings.collectAsStateWithLifecycle(initialValue = null)
        val current = s ?: return
        val nav = rememberNavController()
        val start = if (current.onboardingDone) "home" else "onboarding"
        NavHost(nav, startDestination = start) {
            composable("onboarding") {
                PermissionsScreen(firstRun = true) {
                    lifecycleScope.launch {
                        settings.update { it.copy(onboardingDone = true) }
                        YasarVoiceService.start(this@MainActivity)
                    }
                    nav.navigate("home") { popUpTo("onboarding") { inclusive = true } }
                }
            }
            composable("permissions") { PermissionsScreen(firstRun = false) { nav.popBackStack() } }
            composable("home") { Home(current, onSettings = { nav.navigate("settings") }, onPermissions = { nav.navigate("permissions") }) }
            composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }, onOpenPermissions = { nav.navigate("permissions") }) }
        }
    }

    @Composable
    private fun Home(
        s: YasarSettings,
        onSettings: () -> Unit,
        onPermissions: () -> Unit,
    ) {
        val ui by session.ui.collectAsStateWithLifecycle()
        val convo by session.conversation.collectAsStateWithLifecycle()
        val msgs by remember(convo) { messages.inConversation(convo, 100) }.collectAsStateWithLifecycle(initialValue = emptyList())
        val convos by remember { messages.conversations() }.collectAsStateWithLifecycle(initialValue = emptyList())
        var showHistory by remember { mutableStateOf(false) }
        var showA11yHelp by remember { mutableStateOf(false) }
        if (showA11yHelp) {
            com.x1npar1.yasar.ui.AccessibilityHelpDialog(
                onAppInfo = {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                },
                onA11ySettings = {
                    showA11yHelp = false
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                onDismiss = { showA11yHelp = false },
            )
        }
        val scope = rememberCoroutineScope()
        if (showHistory) {
            com.x1npar1.yasar.ui.HistoryDialog(
                conversations = convos,
                current = convo,
                onOpen = { session.openConversation(it); showHistory = false },
                onDelete = { id ->
                    scope.launch {
                        messages.deleteConversation(id)
                        if (id == convo) session.newConversation()
                    }
                },
                onNew = { session.newConversation(); showHistory = false },
                onDismiss = { showHistory = false },
            )
        }
        var tick by remember { mutableIntStateOf(0) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
        val status =
            remember(tick, ui.active) {
                HomeStatus(
                    listening = YasarVoiceService.running,
                    a11y = Permissions.accessibilityEnabled(this),
                    hasKey = ApiKeyType.entries.any { keys.get(it) != null },
                    wakeEnabled = s.wakeEnabled,
                )
            }
        HomeScreen(
            status = status,
            state = ui.state,
            level = ui.level,
            reply = ui.reply,
            messages = msgs,
            onToggleListening = { on ->
                if (on) YasarVoiceService.start(this) else YasarVoiceService.start(this, YasarVoiceService.ACTION_SHUTDOWN)
                tick++
            },
            onTalk = { session.onWake() },
            onSend = { session.submitText(it) },
            onSettings = onSettings,
            onFix = { what ->
                when (what) {
                    "a11y" -> showA11yHelp = true
                    "key" -> onSettings()
                    else -> onPermissions()
                }
            },
            banner = { com.x1npar1.yasar.update.UpdateBanner() },
            onNewChat = { session.newConversation() },
            onHistory = { showHistory = true },
        )
    }
}
