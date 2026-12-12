package com.x1npar1.yasar.agent.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.telephony.SmsManager
import android.view.KeyEvent
import com.x1npar1.yasar.agent.tools.MediaCommand
import com.x1npar1.yasar.agent.tools.SettingsPanel
import com.x1npar1.yasar.agent.tools.SystemActions
import com.x1npar1.yasar.automation.service.NotificationItem
import com.x1npar1.yasar.automation.service.YasarNotificationListener
import com.x1npar1.yasar.core.log.YasarLog
import com.x1npar1.yasar.core.model.Outcome
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Singleton
class AndroidSystemActions
    @Inject
    constructor(
        @ApplicationContext private val ctx: Context,
    ) : SystemActions {
        private fun start(
            intent: Intent,
            ok: String,
        ): Outcome<String> =
            try {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                Outcome.Ok(ok)
            } catch (e: ActivityNotFoundException) {
                Outcome.Err("Bunu açabilecek uygulama yok", e)
            } catch (e: SecurityException) {
                Outcome.Err("İzin eksik: ${e.message}", e)
            }

        private fun granted(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

        override fun call(phone: String): Outcome<String> =
            if (granted(Manifest.permission.CALL_PHONE)) {
                start(Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(phone))), "Aranıyor")
            } else {
                start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(phone))), "Arama ekranı açıldı (arama izni verilmediği için yeşil tuşa senin basman gerekiyor)")
            }

        override fun sendSms(
            phone: String,
            text: String,
        ): Outcome<String> {
            if (!granted(Manifest.permission.SEND_SMS)) {
                return start(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(phone))).putExtra("sms_body", text), "SMS ekranı açıldı, gönder'e basmak gerekiyor")
            }
            return runCatching {
                val sms = ctx.getSystemService(SmsManager::class.java)
                sms.sendMultipartTextMessage(phone, null, sms.divideMessage(text), null, null)
                Outcome.Ok("SMS gönderildi")
            }.getOrElse { Outcome.Err("SMS gönderilemedi: ${it.message}", it) }
        }

        override fun openWhatsAppChat(
            phone: String,
            text: String,
        ): Outcome<String> {
            val digits = phone.filter { it.isDigit() }.let { if (it.startsWith("0")) "90" + it.drop(1) else if (it.length == 10) "90$it" else it }
            val uri = Uri.parse("https://wa.me/$digits?text=" + URLEncoder.encode(text, "UTF-8").replace("+", "%20"))
            val pkg = listOf("com.whatsapp", "com.whatsapp.w4b").firstOrNull { isInstalled(it) } ?: return Outcome.Err("WhatsApp yüklü değil")
            return start(Intent(Intent.ACTION_VIEW, uri).setPackage(pkg), "WhatsApp sohbeti açıldı")
        }

        private fun isInstalled(pkg: String) = runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess

        override fun setAlarm(
            hour: Int,
            minute: Int,
            label: String?,
            days: List<Int>,
        ): Outcome<String> {
            val i =
                Intent(AlarmClock.ACTION_SET_ALARM)
                    .putExtra(AlarmClock.EXTRA_HOUR, hour)
                    .putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            label?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            if (days.isNotEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(days))
            return start(i, "Alarm %02d:%02d için kuruldu".format(hour, minute))
        }

        override fun setTimer(
            seconds: Int,
            label: String?,
        ): Outcome<String> {
            val i = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            label?.let { i.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
            val human = if (seconds % 60 == 0) "${seconds / 60} dakikalık" else "$seconds saniyelik"
            return start(i, "$human zamanlayıcı başladı")
        }

        override fun addCalendarEvent(
            title: String,
            startMillis: Long,
            durationMin: Int,
        ) = start(
            Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
                .putExtra(CalendarContract.Events.TITLE, title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, startMillis)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, startMillis + durationMin * 60_000L),
            "Takvim etkinliği ekranı açıldı; kaydet'e basılması gerekiyor",
        )

        override fun openUrl(url: String): Outcome<String> {
            val u = if (Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE).containsMatchIn(url)) url else "https://$url"
            // YouTube links go straight to the YouTube app (plays there), never to a browser or a chooser.
            if (Regex("^https?://(www\\.|m\\.)?(youtube\\.com|youtu\\.be)/", RegexOption.IGNORE_CASE).containsMatchIn(u)) {
                val yt = start(Intent(Intent.ACTION_VIEW, Uri.parse(u)).setPackage("com.google.android.youtube"), "YouTube'da açıldı")
                if (yt is Outcome.Ok) return yt
            }
            return start(Intent(Intent.ACTION_VIEW, Uri.parse(u)), "Açıldı")
        }

        override fun navigate(destination: String) =
            start(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(destination))), "$destination için yol tarifi başladı")
                .let { if (it is Outcome.Err) start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(destination))), "Harita açıldı") else it }

        override fun media(cmd: MediaCommand): Outcome<String> {
            val am = ctx.getSystemService(AudioManager::class.java)
            val code =
                when (cmd) {
                    MediaCommand.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
                    MediaCommand.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
                    MediaCommand.TOGGLE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                    MediaCommand.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
                    MediaCommand.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                }
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return Outcome.Ok(
                when (cmd) {
                    MediaCommand.PLAY -> "Çalıyor"
                    MediaCommand.PAUSE -> "Durduruldu"
                    MediaCommand.TOGGLE -> "Tamam"
                    MediaCommand.NEXT -> "Sonraki parça"
                    MediaCommand.PREVIOUS -> "Önceki parça"
                },
            )
        }

        override fun setVolume(percent: Int): Outcome<String> {
            val am = ctx.getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, (max * percent / 100f).roundToInt(), AudioManager.FLAG_SHOW_UI)
            return Outcome.Ok("Ses yüzde $percent")
        }

        override fun flashlight(on: Boolean): Outcome<String> =
            runCatching {
                val cm = ctx.getSystemService(CameraManager::class.java)
                val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                cm.setTorchMode(id, on)
                Outcome.Ok(if (on) "Fener açık" else "Fener kapalı")
            }.getOrElse { Outcome.Err("Fener kullanılamıyor", it) }

        override fun openSettings(panel: SettingsPanel): Outcome<String> {
            val action =
                when (panel) {
                    SettingsPanel.WIFI -> Settings.Panel.ACTION_WIFI
                    SettingsPanel.INTERNET -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                    SettingsPanel.VOLUME -> Settings.Panel.ACTION_VOLUME
                    SettingsPanel.NFC -> Settings.Panel.ACTION_NFC
                    SettingsPanel.BLUETOOTH -> Settings.ACTION_BLUETOOTH_SETTINGS
                    SettingsPanel.LOCATION -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    SettingsPanel.DISPLAY -> Settings.ACTION_DISPLAY_SETTINGS
                    SettingsPanel.SOUND -> Settings.ACTION_SOUND_SETTINGS
                    SettingsPanel.BATTERY -> Intent.ACTION_POWER_USAGE_SUMMARY
                    SettingsPanel.APP_SETTINGS -> Settings.ACTION_APPLICATION_SETTINGS
                    SettingsPanel.DND -> Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS
                }
            return start(Intent(action), "${panel.name.lowercase()} ayarları açıldı")
        }

        override fun openCamera(video: Boolean) =
            start(Intent(if (video) MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "Kamera açıldı")

        override fun notifications(): List<NotificationItem> = YasarNotificationListener.items.value

        override fun replyNotification(
            key: String,
            text: String,
        ): Outcome<String> {
            val l = YasarNotificationListener.instance ?: return Outcome.Err("Bildirim erişimi kapalı")
            return if (l.reply(key, text)) Outcome.Ok("Cevap gönderildi") else Outcome.Err("Cevap gönderilemedi").also { YasarLog.w("Sys", "reply failed") }
        }
    }
