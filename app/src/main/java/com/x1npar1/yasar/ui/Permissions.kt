package com.x1npar1.yasar.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import com.x1npar1.yasar.automation.service.YasarAccessibilityService
import com.x1npar1.yasar.automation.service.YasarNotificationListener

/** One row of the permission wizard: why it is needed, whether it is granted, and how to grant it. */
data class PermissionItem(
    val id: String,
    val title: String,
    val why: String,
    val required: Boolean,
    val runtime: List<String> = emptyList(),
    val settingsIntent: ((Context) -> Intent)? = null,
    val granted: (Context) -> Boolean,
)

object Permissions {
    private fun has(
        ctx: Context,
        p: String,
    ) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun accessibilityEnabled(ctx: Context): Boolean {
        val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, YasarAccessibilityService::class.java).flattenToString()
        return TextUtils.SimpleStringSplitter(':').apply { setString(enabled) }.any { it.equals(me, true) }
    }

    /**
     * Android removes an app's accessibility service from the enabled list when the app is force-stopped (RAM
     * cleaners and OEM battery managers do this). If the user granted WRITE_SECURE_SETTINGS once over adb, put
     * it back silently. Returns true when the service is (now) enabled.
     */
    fun restoreAccessibility(ctx: Context): Boolean {
        if (accessibilityEnabled(ctx)) return true
        if (ctx.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return false
        val me = ComponentName(ctx, YasarAccessibilityService::class.java).flattenToString()
        val current = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return runCatching {
            Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, listOf(current, me).filter { it.isNotBlank() }.joinToString(":"))
            Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            true
        }.getOrDefault(false)
    }

    fun notificationListenerEnabled(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        return flat.contains(ComponentName(ctx, YasarNotificationListener::class.java).flattenToString())
    }

    val items =
        listOf(
            PermissionItem(
                "mic", "Mikrofon",
                "\"Hey Yaşar\"ı duyabilmem için. Uyandırma kelimesi tamamen telefonda algılanır; sen seslenmeden hiçbir ses dışarı gitmez.",
                required = true, runtime = listOf(Manifest.permission.RECORD_AUDIO),
            ) { has(it, Manifest.permission.RECORD_AUDIO) },
            PermissionItem(
                "notif", "Bildirim gösterme",
                "Arka planda dinlerken kalıcı bildirim ve DURDUR düğmesi göstermek zorunlu.",
                required = true, runtime = listOf(Manifest.permission.POST_NOTIFICATIONS),
            ) { Build.VERSION.SDK_INT < 33 || has(it, Manifest.permission.POST_NOTIFICATIONS) },
            PermissionItem(
                "a11y", "Erişilebilirlik (telefonu kullanma)",
                "Ekranı okuyup senin yerine dokunabilmem, yazabilmem ve kaydırabilmem için. Bankacılık/ödeme/şifre ekranlarında otomasyon kapalıdır. Ayarlar > Erişilebilirlik > Yüklü uygulamalar > Yaşar Asistan'ı aç.",
                required = true, settingsIntent = { Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            ) { accessibilityEnabled(it) },
            PermissionItem(
                "contacts", "Rehber",
                "\"Ahmet'e yaz\" dediğinde Ahmet'i bulabilmem için. Rehber telefonda kalır.",
                required = false, runtime = listOf(Manifest.permission.READ_CONTACTS),
            ) { has(it, Manifest.permission.READ_CONTACTS) },
            PermissionItem(
                "phone", "Arama ve SMS",
                "Onayınla arama yapabilmem ve SMS gönderebilmem için. Vermezsen arama/SMS ekranını açarım, son tuşa sen basarsın.",
                required = false, runtime = listOf(Manifest.permission.CALL_PHONE, Manifest.permission.SEND_SMS),
            ) { has(it, Manifest.permission.CALL_PHONE) && has(it, Manifest.permission.SEND_SMS) },
            PermissionItem(
                "listener", "Bildirim erişimi",
                "\"Mesajlarımı oku\" veya bildirime cevap verebilmem için.",
                required = false, settingsIntent = { Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
            ) { notificationListenerEnabled(it) },
            PermissionItem(
                "overlay", "Diğer uygulamaların üzerinde göster",
                "Kilit ekranında ve başka uygulamalardayken Yaşar panelini açabilmem için (yedek yöntem).",
                required = false,
                settingsIntent = { Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + it.packageName)) },
            ) { Settings.canDrawOverlays(it) },
            PermissionItem(
                "battery", "Pil optimizasyonu muafiyeti",
                "Telefon Yaşar'ı arka planda kapatmasın diye. Dinleme düşük güçte çalışır.",
                required = false,
                settingsIntent = { Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + it.packageName)) },
            ) { it.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(it.packageName) },
        )

    /** Manufacturer-specific background survival steps (Samsung, Xiaomi, Huawei, Oppo/Realme/OnePlus, Vivo). */
    fun vendorGuide(): Pair<String, List<String>>? {
        val m = Build.MANUFACTURER.lowercase()
        return when {
            "samsung" in m ->
                "Samsung (One UI)" to
                    listOf(
                        "Ayarlar > Pil > Arka plan kullanım sınırları > Hiç uyumayan uygulamalar > + > YAŞAR",
                        "Ayarlar > Uygulamalar > YAŞAR > Pil > Kısıtlanmamış",
                        "Son uygulamalar ekranında YAŞAR simgesine bas > Açık tut (kilit)",
                    )
            "xiaomi" in m || "redmi" in m || "poco" in m ->
                "Xiaomi (HyperOS/MIUI)" to
                    listOf(
                        "Ayarlar > Uygulamalar > İzinler > Otomatik başlatma > YAŞAR'ı aç",
                        "Ayarlar > Uygulamalar > YAŞAR > Pil tasarrufu > Kısıtlama yok",
                        "Son uygulamalarda YAŞAR kartını aşağı çekip kilitle",
                        "Ayarlar > Uygulamalar > YAŞAR > Diğer izinler > Kilit ekranında göster + Arka planda açılır pencere",
                    )
            "huawei" in m || "honor" in m ->
                "Huawei/Honor" to listOf("Ayarlar > Pil > Uygulama başlatma > YAŞAR > Manuel yönet: üçünü de aç", "Son uygulamalarda kartı kilitle")
            "oppo" in m || "realme" in m || "oneplus" in m ->
                "Oppo/Realme/OnePlus" to listOf("Ayarlar > Pil > Daha fazla > Arka planda çalışmaya izin ver", "Uygulama bilgisi > Otomatik başlatma: açık", "Son uygulamalarda kartı kilitle")
            "vivo" in m -> "Vivo" to listOf("i Yönetici > Uygulama yöneticisi > Otomatik başlatma > YAŞAR", "Pil > Arka planda yüksek güç tüketimi > YAŞAR")
            else -> null
        }
    }
}
