package com.x1npar1.yasar.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.x1npar1.yasar.core.ui.VoiceOrb
import com.x1npar1.yasar.core.ui.YasarColors

/** Onboarding + permission wizard (prompt §7): each permission explains why it is needed. */
@Composable
fun PermissionsScreen(
    firstRun: Boolean,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { tick++ } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val states = remember(tick) { Permissions.items.map { it to it.granted(ctx) } }
    val requiredOk = states.filter { it.first.required }.all { it.second }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (firstRun) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VoiceOrb(com.x1npar1.yasar.core.model.AssistantState.IDLE, 0f, size = 72.dp)
                Spacer(Modifier.size(12.dp))
                Column {
                    Text("Merhaba, ben Yaşar.", style = MaterialTheme.typography.headlineMedium)
                    Text("\"Hey Yaşar\" de, telefonu senin yerine kullanayım.", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text("İzinler", style = MaterialTheme.typography.titleLarge)
        Text("Her izni neden istediğimi yazdım. Zorunlu olmayanları sonra da açabilirsin.", style = MaterialTheme.typography.bodyMedium)
        states.forEach { (item, granted) ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = MaterialTheme.shapes.large) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            when {
                                granted -> Icons.Default.CheckCircle
                                item.required -> Icons.Default.Error
                                else -> Icons.Outlined.Circle
                            },
                            contentDescription = if (granted) "verildi" else "verilmedi",
                            tint = if (granted) YasarColors.Success else if (item.required) YasarColors.Warning else MaterialTheme.colorScheme.outline,
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(item.title + if (item.required) "  (zorunlu)" else "", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(item.why, style = MaterialTheme.typography.bodySmall)
                    if (!granted) {
                        OutlinedButton(onClick = {
                            if (item.runtime.isNotEmpty()) launcher.launch(item.runtime.toTypedArray()) else item.settingsIntent?.let { ctx.startActivity(it(ctx)) }
                        }) { Text("İzin ver") }
                    }
                }
            }
        }
        Permissions.vendorGuide()?.let { (brand, steps) ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$brand: arka planda kapanmasın", style = MaterialTheme.typography.titleMedium)
                    steps.forEachIndexed { i, s -> Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Button(onClick = onDone, enabled = requiredOk || !firstRun, modifier = Modifier.fillMaxWidth()) {
            Text(if (requiredOk) "Devam" else "Zorunlu izinleri ver")
        }
    }
}
