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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Always-on microphone foreground service (prompt §3 "Arka plan"): runs the on-device wake word engine and
 * hands the mic to the voice session after "Hey Yaşar". The persistent notification carries LISTEN and STOP.
 */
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
                return START_STICKY
            }
            ACTION_LISTEN -> {
                session.onWake()
                return START_STICKY
            }
            ACTION_TOGGLE_WAKE -> {
                wakePaused = !wakePaused
                if (wakePaused) wake.stop() else resumeWake()
                notifyUpdate()
                return START_STICKY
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
            postStartHint(this)
            stopSelf()
            return START_NOT_STICKY
        }
        session.mic = this
        lifecycleScope.launch {
            runCatching { wake.load() }.onFailure { YasarLog.e("VoiceSvc", "wake model load failed", it) }
            settings.settings
                .map { Triple(it.wakeEnabled, it.wakeVariants to it.stopWords, it.wakeSensitivity) }
                .distinctUntilChanged()
                .collect {
                    current = settings.current()
                    if (!session.isActive) resumeWake()
                }
        }
        return START_STICKY
    }

    private fun matcher() = WakePhraseMatcher(current.wakeVariants, current.stopWords, current.wakeSensitivity)

    override fun resumeWake() {
        if (!wake.isLoaded || wakePaused || !current.wakeEnabled) {
            wake.stop()
            return
        }
        wake.start(matcher(), includeStop = false) { hit -> if (hit == WakeHit.WAKE) session.onWake() }
    }

    override fun releaseForStt() = wake.stop()

    override fun listenForBargeIn(onHit: (WakeHit) -> Unit) {
        if (!wake.isLoaded) return
        wake.start(matcher(), includeStop = true, onHit)
    }

    override fun onDestroy() {
        running = false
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
            .setContentText(if (wakePaused) "Uyandırma kelimesi kapalı" else "\"Hey Yaşar\" de. Ses cihazda işlenir.")
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Dinle", pi(ACTION_LISTEN, 1)).build())
            .addAction(Notification.Action.Builder(null, "DURDUR", pi(ACTION_STOP, 2)).build())
            .addAction(Notification.Action.Builder(null, if (wakePaused) "Devam" else "Duraklat", pi(ACTION_TOGGLE_WAKE, 3)).build())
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

        private fun postStartHint(context: Context) {
            createChannel(context)
            val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
            val pi = PendingIntent.getActivity(context, 7, open, PendingIntent.FLAG_IMMUTABLE)
            val n =
                Notification.Builder(context, HINT_CHANNEL_ID)
                    .setSmallIcon(R.drawable.ic_stat_yasar)
                    .setContentTitle("Yaşar'ı başlatmak için dokun")
                    .setContentText("Android, mikrofonu arka planda kendiliğinden açmamıza izin vermedi.")
                    .setContentIntent(pi)
                    .setAutoCancel(true)
                    .build()
            runCatching { context.getSystemService(NotificationManager::class.java).notify(43, n) }
        }
    }
}
