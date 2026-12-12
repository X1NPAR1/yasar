package com.x1npar1.yasar.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/**
 * Android 13+ blocks accessibility for apps installed outside a store ("Kısıtlanmış ayar") until the user
 * allows restricted settings from the app info page, so the steps are spelled out here.
 */
@Composable
fun AccessibilityHelpDialog(
    onAppInfo: () -> Unit,
    onA11ySettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Erişilebilirliği aç") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Mesajı gönderme, dokunma ve yazma için gerekli.")
                Text("1. \"Uygulama bilgisi\"ne bas. Sağ üstteki ⋮ menüsünden \"Kısıtlanmış ayarlara izin ver\"i seç (menü yoksa bu adımı atla).")
                Text("2. Geri gel, \"Erişilebilirlik ayarları\"na bas: Yüklü uygulamalar > YAŞAR > Aç.")
                Text("Xiaomi: Ayarlar > Ek ayarlar > Erişilebilirlik. Samsung: Erişilebilirlik > Yüklü uygulamalar.")
                Text(
                    "Uygulamayı \"zorla durdur\" veya RAM temizleyici kapatırsa Android bu izni sıfırlar. Kalıcı çözüm (bir kez, bilgisayardan): " +
                        "adb shell pm grant com.x1npar1.yasar android.permission.WRITE_SECURE_SETTINGS",
                )
            }
        },
        confirmButton = { TextButton(onClick = onA11ySettings) { Text("Erişilebilirlik ayarları") } },
        dismissButton = { TextButton(onClick = onAppInfo) { Text("Uygulama bilgisi") } },
    )
}
