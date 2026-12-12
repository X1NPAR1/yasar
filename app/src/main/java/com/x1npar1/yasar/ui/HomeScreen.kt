package com.x1npar1.yasar.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.core.model.AssistantState
import com.x1npar1.yasar.core.ui.VoiceOrb
import com.x1npar1.yasar.core.ui.YasarColors
import com.x1npar1.yasar.data.db.MessageEntity

data class HomeStatus(
    val listening: Boolean,
    val a11y: Boolean,
    val hasKey: Boolean,
    val wakeEnabled: Boolean,
)

/** Main screen: orb, status chips, conversation history and a text box for typed commands. */
@Composable
fun HomeScreen(
    status: HomeStatus,
    state: AssistantState,
    level: Float,
    reply: String,
    messages: List<MessageEntity>,
    onToggleListening: (Boolean) -> Unit,
    onTalk: () -> Unit,
    onSend: (String) -> Unit,
    onSettings: () -> Unit,
    onFix: (String) -> Unit,
    banner: @Composable () -> Unit = {},
    onNewChat: () -> Unit = {},
    onHistory: () -> Unit = {},
) {
    var text by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("YAŞAR", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onHistory) { Icon(Icons.Default.History, "Sohbet geçmişi") }
            IconButton(onClick = onNewChat) { Icon(Icons.Default.Add, "Yeni sohbet") }
            Switch(checked = status.listening, onCheckedChange = onToggleListening)
            IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Ayarlar") }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusChip(if (status.listening) "Dinlemede" else "Kapalı", status.listening) { onFix("listen") }
            StatusChip(if (status.a11y) "Erişilebilirlik açık" else "Erişilebilirlik kapalı", status.a11y) { onFix("a11y") }
            StatusChip(if (status.hasKey) "API hazır" else "API anahtarı yok", status.hasKey) { onFix("key") }
        }
        banner()
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).clickable(onClick = onTalk), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                VoiceOrb(state, level, size = 168.dp)
                Text(
                    if (reply.isNotEmpty()) reply else if (status.listening && status.wakeEnabled) "\"Hey Yaşar\" de ya da küreye dokun" else "Küreye dokun ve konuş",
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp),
            reverseLayout = true,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (messages.isEmpty()) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Örnekler", style = MaterialTheme.typography.titleSmall)
                        listOf(
                            "WhatsApp'ta Ahmet'e akşam 8'de geliyorum yaz",
                            "Yarın sabah 7'ye alarm kur",
                            "Ekran görüntüsü al",
                            "Spotify'da müzik çal",
                        ).forEach { ex ->
                            Text("“$ex”", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(4.dp).clickable { onSend(ex) })
                        }
                    }
                }
            }
            items(messages, key = { it.id }) { m -> Bubble(m) }
        }
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Yaz veya konuş…") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(28.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions =
                    KeyboardActions(onSend = {
                        onSend(text)
                        text = ""
                    }),
            )
            Spacer(Modifier.size(8.dp))
            FilledIconButton(onClick = {
                if (text.isBlank()) {
                    onTalk()
                } else {
                    onSend(text)
                    text = ""
                }
            }, modifier = Modifier.size(52.dp)) {
                Icon(if (text.isBlank()) Icons.Default.Mic else Icons.AutoMirrored.Filled.Send, if (text.isBlank()) "Konuş" else "Gönder")
            }
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    ok: Boolean,
    onClick: () -> Unit,
) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
        leadingIcon = { Box(Modifier.size(8.dp).background(if (ok) YasarColors.Success else YasarColors.Warning, RoundedCornerShape(4.dp))) },
        colors = AssistChipDefaults.assistChipColors(),
    )
}

@Composable
private fun Bubble(m: MessageEntity) {
    val mine = m.role == "user"
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
        Text(
            m.text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier =
                Modifier
                    .widthIn(max = 300.dp)
                    .background(
                        if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                        RoundedCornerShape(20.dp, 20.dp, if (mine) 4.dp else 20.dp, if (mine) 20.dp else 4.dp),
                    ).padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}
