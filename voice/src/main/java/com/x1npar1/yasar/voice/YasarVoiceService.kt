package com.x1npar1.yasar.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.x1npar1.yasar.core.EmergencyStop
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.data.settings.SettingsSource
import com.x1npar1.yasar.data.settings.YasarSettings
import com.x1npar1.yasar.voice.session.MicArbiter
import com.x1npar1.yasar.voice.session.VoiceSession
import com.x1npar1.yasar.voice.wake.VoskWakeWordEngine
import com.x1npar1.yasar.voice.wake.WakeHit
import com.x1npar1.yasar.voice.wake.WakePhraseMatcher
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Always-on microphone foreground service (prompt §3 "Arka plan"): runs the on-device wake word engine and
 * hands the mic to the voice session after "Hey Yaşar". The persistent notification carries LISTEN and STOP.
 */
enum class ListenState { OFF, LOADING, LISTENING, PAUSED, MIC_BLOCKED }

@AndroidEntryPoint
class YasarVoiceService : LifecycleService(), MicArbiter {
    @Inject lateinit var session: VoiceSession

    @Inject lateinit var settings: SettingsSource

    private lateinit var wake: VoskWakeWordEngine
    private var current: YasarSettings = YasarSettings()
    private var wakePaused = false

    override fun onCreate() {
        super.onCreate()
        wake = VoskWakeWordEngine(this)
        createChannel(this)
        running = true
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_STOP -> {
                EmergencyStop.stop("notification")
                return START_NOT_STICKY
            }
            ACTION_LISTEN -> {
                session.onWake()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_WAKE -> {
                wakePaused = !wakePaused
                if (!initialized) return START_NOT_STICKY
                if (wakePaused) wake.stop() else resumeWake()
                notifyUpdate()
                return START_NOT_STICKY
            }
            ACTION_SHUTDOWN -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            YasarLog.w("VoiceSvc", "no mic permission; stopping")
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            // Android 14+ refuses mic FGS from the background (e.g. at boot without a11y); ask the user to tap.
            YasarLog.w("VoiceSvc", "startForeground refused", e)
            // A repeated start from the background must never kill a service that is already listening.
            if (initialized) return START_NOT_STICKY
            postStartHint(this)
            stopSelf()
            return START_NOT_STICKY
        }
        session.mic = this
        // Repeated start() calls (app, a11y hook, toggle) must not create a second recorder: init exactly once.
        if (initialized) return START_NOT_STICKY
        initialized = true
        mutableState.value = ListenState.LOADING
        lifecycleScope.launch {
            runCatching { wake.load() }.onFailure {
                YasarLog.e("VoiceSvc", "wake model load failed", it)
                mutableState.value = ListenState.OFF
            }
            settings.settings
                .map { Triple(it.wakeEnabled, it.wakeVariants to it.stopWords, it.wakeSensitivity) }
                .distinctUntilChanged()
                .collect {
                    current = settings.current()
                    if (!session.isActive) resumeWake()
                }
        }
        return START_NOT_STICKY
    }

    private fun matcher() = WakePhraseMatcher(current.wakeVariants, current.stopWords, current.wakeSensitivity)

    override fun resumeWake() {
        if (!wake.isLoaded || wakePaused || !current.wakeEnabled) {
            wake.stop()
            mutableState.value = if (wakePaused) ListenState.PAUSED else ListenState.OFF
            return
        }
        wake.start(matcher(), includeStop = false, onMicBlocked = ::onMicBlocked) { hit -> if (hit == WakeHit.WAKE) session.onWake() }
        if (mutableState.value != ListenState.MIC_BLOCKED) mutableState.value = ListenState.LISTENING
    }

    private fun onMicBlocked(blocked: Boolean) {
        mutableState.value = if (blocked) ListenState.MIC_BLOCKED else ListenState.LISTENING
        if (blocked) postStartHint(this, "Yaşar seni duyamıyor", "Android mikrofonu arka planda kapattı. Yeniden dinlemesi için dokun.")
    }

    override fun releaseForStt() = wake.stop()

    override val frames: com.x1npar1.yasar.voice.stt.FrameSource?
        get() =
            if (wake.isListening && mutableState.value != ListenState.MIC_BLOCKED) {
                com.x1npar1.yasar.voice.stt.FrameSource { t -> wake.tap = t?.let { f -> VoskWakeWordEngine.FrameTap { a, n -> f(a, n) } } }
            } else {
                null
            }

    override fun setWakeDecoding(on: Boolean) {
        wake.decoding = on
    }

    /** Swiping YAŞAR away from recents closes it: listening stops and costs no battery (user setting). */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (current.stopWhenAppClosed) {
            YasarLog.i("VoiceSvc", "app closed; stopping")
            EmergencyStop.stop("app closed")
            stopSelf()
        }
    }

    override fun listenForBargeIn(onHit: (WakeHit) -> Unit) {
        if (!wake.isLoaded) return
        wake.start(matcher(), includeStop = true, onMicBlocked = ::onMicBlocked, onHit = onHit)
    }

    override fun onDestroy() {
        running = false
        initialized = false
        mutableState.value = ListenState.OFF
        session.mic = null
        wake.release()
        super.onDestroy()
    }

    private fun notifyUpdate() = getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification())

    private fun buildNotification(): Notification {
        fun pi(
            action: String,
            code: Int,
        ) = PendingIntent.getService(this, code, Intent(this, YasarVoiceService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let { PendingIntent.getActivity(this, 9, it, PendingIntent.FLAG_IMMUTABLE) }
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_yasar)
            .setContentTitle(if (wakePaused) "Yaşar duraklatıldı" else "Yaşar dinlemede")
            .setContentText(if (wakePaused) "Uyandırma kelimesi kapalı" else "\"Hey Yaşar\" ya da \"Yaşo\" de. Uygulamayı kapatınca dinleme durur.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Dinle", pi(ACTION_LISTEN, 1)).build())
            .addAction(Notification.Action.Builder(null, "DURDUR", pi(ACTION_STOP, 2)).build())
            .addAction(Notification.Action.Builder(null, if (wakePaused) "Devam" else "Duraklat", pi(ACTION_TOGGLE_WAKE, 3)).build())
            .addAction(Notification.Action.Builder(null, "Kapat", pi(ACTION_SHUTDOWN, 4)).build())
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "yasar_listening"
        const val HINT_CHANNEL_ID = "yasar_hints"
        const val NOTIF_ID = 42
        const val ACTION_STOP = "com.x1npar1.yasar.STOP"
        const val ACTION_LISTEN = "com.x1npar1.yasar.LISTEN"
        const val ACTION_TOGGLE_WAKE = "com.x1npar1.yasar.TOGGLE_WAKE"
        const val ACTION_SHUTDOWN = "com.x1npar1.yasar.SHUTDOWN"

        @Volatile
        var running = false
            private set

        @Volatile
        private var initialized = false

        private val mutableState = MutableStateFlow(ListenState.OFF)

        /** What the wake engine is really doing; the UI shows this instead of "service exists". */
        val state: StateFlow<ListenState> = mutableState.asStateFlow()

        fun start(
            context: Context,
            action: String? = null,
        ) {
            val i = Intent(context, YasarVoiceService::class.java).setAction(action)
            runCatching { context.startForegroundService(i) }.onFailure {
                YasarLog.w("VoiceSvc", "start refused", it)
                postStartHint(context)
            }
        }

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Yaşar dinleme", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
            nm.createNotificationChannel(NotificationChannel(HINT_CHANNEL_ID, "Yaşar uyarıları", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun postStartHint(
            context: Context,
            title: String = "Yaşar'ı başlatmak için dokun",
            text: String = "Android, mikrofonu arka planda kendiliğinden açmamıza izin vermedi.",
        ) {
            createChannel(context)
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            val pi = PendingIntent.getActivity(context, 7, open, PendingIntent.FLAG_IMMUTABLE)
            val n =
                Notification.Builder(context, HINT_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_yasar)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
            runCatching { context.getSystemService(NotificationManager::class.java).notify(43, n) }
        }
    }
}
