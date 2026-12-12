package com.x1npar1.yasar.update

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** Home-screen card for update status; hidden while idle or up to date. */
@Composable
fun UpdateBanner() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by AppUpdater.state.collectAsStateWithLifecycle()
    val install = { scope.launch { AppUpdater.run(context.applicationContext, install = true) } }
    val (title, body) =
        when (val s = state) {
            is AppUpdater.State.Available -> "Yeni sürüm: ${s.version}" to "Güncelleme hazırlanıyor."
            is AppUpdater.State.Downloading -> "Güncelleme indiriliyor (${s.version})" to "%${s.percent}"
            is AppUpdater.State.Installing -> "Güncelleme kuruluyor (${s.version})" to "Uygulama birazdan yeniden başlayacak."
            is AppUpdater.State.NeedsPermission ->
                "Yeni sürüm: ${s.version}" to "Otomatik güncelleme için bir kereliğine \"Bu kaynaktan yüklemeye izin ver\" iznini aç."
            is AppUpdater.State.Failed -> "Güncelleme" to s.message
            else -> return
        }
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            (state as? AppUpdater.State.Downloading)?.let {
                LinearProgressIndicator(progress = { it.percent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                when (state) {
                    is AppUpdater.State.NeedsPermission -> {
                        Button(onClick = { context.startActivity(AppUpdater.permissionIntent(context)) }) { Text("İzin ver") }
                        TextButton(onClick = { install() }) { Text("İzni verdim, güncelle") }
                    }
                    is AppUpdater.State.Available, is AppUpdater.State.Failed -> Button(onClick = { install() }) { Text("Şimdi güncelle") }
                    else -> Unit
                }
            }
        }
    }
}
