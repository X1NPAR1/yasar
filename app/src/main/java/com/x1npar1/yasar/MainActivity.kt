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
import com.x1npar1.yasar.ui.chat.ChatActions
import com.x1npar1.yasar.ui.chat.ChatScreen
import com.x1npar1.yasar.ui.chat.ChatStatus
import com.x1npar1.yasar.ui.chat.ConversationDrawer
import com.x1npar1.yasar.ui.chat.Issue
import com.x1npar1.yasar.ui.chat.LiveMode
import com.x1npar1.yasar.voice.ListenState
import androidx.activity.compose.BackHandler
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.rememberDrawerState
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

    override fun onStart() {
        super.onStart()
        com.x1npar1.yasar.core.EmergencyStop.appVisible.value = true
        // Starting the mic service while our window is visible grants Android's "while-in-use" microphone access,
        // which a service started from the background (boot, accessibility hook) does not get.
        lifecycleScope.launch {
            val s = settings.current()
            if (s.onboardingDone && s.wakeEnabled) YasarVoiceService.start(this@MainActivity)
            session.ensureFreshConversation()
        }
    }

    override fun onStop() {
        com.x1npar1.yasar.core.EmergencyStop.appVisible.value = false
        super.onStop()
    }

    @Composable
    private fun Home(
        s: YasarSettings,
        onSettings: () -> Unit,
        onPermissions: () -> Unit,
    ) {
        val ui by session.ui.collectAsStateWithLifecycle()
        val convo by session.conversation.collectAsStateWithLifecycle()
        val listen by YasarVoiceService.state.collectAsStateWithLifecycle()
        val msgs by remember(convo) { messages.inConversation(convo, 200) }.collectAsStateWithLifecycle(initialValue = emptyList())
        val convos by remember { messages.conversations() }.collectAsStateWithLifecycle(initialValue = emptyList())
        val drawer = rememberDrawerState(DrawerValue.Closed)
        val scope = rememberCoroutineScope()
        var showA11yHelp by remember { mutableStateOf(false) }
        var live by remember { mutableStateOf(false) }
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
        var tick by remember { mutableIntStateOf(0) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
        val issue =
            remember(tick, listen, s.wakeEnabled) {
                when {
                    listen == ListenState.MIC_BLOCKED -> Issue.MIC_BLOCKED
                    !s.wakeEnabled -> Issue.WAKE_OFF
                    !Permissions.accessibilityEnabled(this) -> Issue.A11Y_OFF
                    ApiKeyType.entries.none { keys.get(it) != null } -> Issue.NO_KEY
                    else -> null
                }
            }
        val actions =
            ChatActions(
                onSend = { session.submitText(it) },
                onMic = { session.onWake() },
                onLive = {
                    live = true
                    session.onWake()
                },
                onStop = { session.stopAll("kullanıcı durdurdu") },
                onConfirm = { session.confirmFromUi(it) },
                onNewChat = { session.newConversation() },
                onMenu = { scope.launch { drawer.open() } },
                onFix = { i ->
                    when (i) {
                        Issue.A11Y_OFF -> showA11yHelp = true
                        Issue.NO_KEY -> onSettings()
                        Issue.WAKE_OFF ->
                            lifecycleScope.launch {
                                settings.update { it.copy(wakeEnabled = true) }
                                YasarVoiceService.start(this@MainActivity)
                            }
                        Issue.MIC_BLOCKED -> {
                            // Restarting while visible re-acquires the microphone.
                            YasarVoiceService.start(this, YasarVoiceService.ACTION_SHUTDOWN)
                            window.decorView.postDelayed({ YasarVoiceService.start(this) }, 600)
                        }
                    }
                },
                onSpeak = { session.speakAgain(it) },
            )
        ModalNavigationDrawer(
            drawerState = drawer,
            drawerContent = {
                ConversationDrawer(
                    conversations = convos,
                    current = convo,
                    onNew = {
                        session.newConversation()
                        scope.launch { drawer.close() }
                    },
                    onOpen = {
                        session.openConversation(it)
                        scope.launch { drawer.close() }
                    },
                    onDelete = { id ->
                        scope.launch {
                            messages.deleteConversation(id)
                            if (id == convo) session.newConversation()
                        }
                    },
                    onSettings = {
                        scope.launch { drawer.close() }
                        onSettings()
                    },
                    onPermissions = {
                        scope.launch { drawer.close() }
                        onPermissions()
                    },
                )
            },
        ) {
            ChatScreen(
                messages = msgs,
                ui = ui,
                status = ChatStatus(listen, issue),
                actions = actions,
                banner = { com.x1npar1.yasar.update.UpdateBanner() },
            )
        }
        if (live) {
            BackHandler { live = false; session.stopAll("canlı mod kapandı") }
            LiveMode(
                ui = ui,
                onClose = {
                    live = false
                    session.stopAll("canlı mod kapandı")
                },
                onTap = { if (!ui.active) session.onWake() },
            )
        }
    }
}
