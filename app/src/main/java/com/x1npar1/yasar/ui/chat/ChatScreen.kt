package com.x1npar1.yasar.ui.chat

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.core.model.AssistantState
import com.x1npar1.yasar.data.db.MessageEntity
import com.x1npar1.yasar.voice.ListenState
import com.x1npar1.yasar.voice.session.SessionUi
import java.time.LocalTime

/** One thing that keeps Yaşar from working fully, shown as a single tappable row. */
enum class Issue(val text: String, val action: String) {
    MIC_BLOCKED("Android mikrofonu arka planda kapattı; \"Hey Yaşar\" duyulmuyor.", "Düzelt"),
    WAKE_OFF("\"Hey Yaşar\" dinleme kapalı.", "Aç"),
    A11Y_OFF("Telefonu kontrol izni (Erişilebilirlik) kapalı.", "Aç"),
    NO_KEY("Soru-cevap için bir API anahtarı ekle.", "Ekle"),
}

data class ChatStatus(
    val listen: ListenState,
    val issue: Issue?,
)

class ChatActions(
    val onSend: (String) -> Unit,
    val onMic: () -> Unit,
    val onLive: () -> Unit,
    val onStop: () -> Unit,
    val onConfirm: (Boolean) -> Unit,
    val onNewChat: () -> Unit,
    val onMenu: () -> Unit,
    val onFix: (Issue) -> Unit,
    val onSpeak: (String) -> Unit,
)

private val ACTIVE = setOf(AssistantState.LISTENING, AssistantState.THINKING, AssistantState.ACTING, AssistantState.SPEAKING, AssistantState.AWAITING_CONFIRMATION)

@Composable
fun ChatScreen(
    messages: List<MessageEntity>,
    ui: SessionUi,
    status: ChatStatus,
    actions: ChatActions,
    banner: @Composable () -> Unit = {},
) {
    val listState = rememberLazyListState()
    val newestAssistant = messages.firstOrNull()?.takeIf { it.role == "assistant" }?.text
    val liveText = ui.streaming.ifEmpty { ui.reply }
    // The live turn is shown until its answer has been saved as a normal message.
    val showLive = ui.active && ui.state in ACTIVE && !(liveText.isNotEmpty() && liveText == newestAssistant && ui.state != AssistantState.AWAITING_CONFIRMATION)
    LaunchedEffect(messages.size, ui.streaming.length, showLive) { if (messages.isNotEmpty() || showLive) listState.animateScrollToItem(0) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar(status.listen, actions)
        status.issue?.let { IssueRow(it) { actions.onFix(it) } }
        banner()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (messages.isEmpty() && !showLive) {
                EmptyState(actions.onSend)
            } else {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (showLive) item(key = "live") { LiveTurn(ui, liveText, actions) }
                    items(messages, key = { it.id }) { m ->
                        if (m.role == "user") UserBubble(m.text) else AssistantMessage(m.text, actions.onSpeak)
                    }
                }
            }
        }
        Composer(ui, actions)
    }
}

@Composable
private fun TopBar(
    listen: ListenState,
    actions: ChatActions,
) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = actions.onMenu) { Icon(Icons.Default.Menu, "Sohbetler") }
        Text("YAŞAR", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.size(8.dp))
        val (dot, label) =
            when (listen) {
                ListenState.LISTENING -> Color(0xFF30A46C) to "Dinliyor"
                ListenState.LOADING -> Color(0xFFF5A524) to "Hazırlanıyor"
                ListenState.MIC_BLOCKED -> Color(0xFFE5484D) to "Duyamıyor"
                ListenState.PAUSED -> Color(0xFF9E9E9E) to "Duraklatıldı"
                ListenState.OFF -> Color(0xFF9E9E9E) to "Kapalı"
            }
        Row(
            Modifier.background(MaterialTheme.colorScheme.surfaceContainer, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(7.dp).background(dot, CircleShape))
            Spacer(Modifier.size(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = actions.onNewChat) { Icon(Icons.Default.EditNote, "Yeni sohbet") }
    }
}

@Composable
private fun IssueRow(
    issue: Issue,
    onFix: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        onClick = onFix,
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ErrorOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
            Spacer(Modifier.size(10.dp))
            Text(issue.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(issue.action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyState(onSend: (String) -> Unit) {
    val hour = remember { LocalTime.now().hour }
    val greeting =
        when (hour) {
            in 5..11 -> "Günaydın"
            in 12..17 -> "İyi günler"
            in 18..22 -> "İyi akşamlar"
            else -> "İyi geceler"
        }
    val gradient = Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFFF7A59)))
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp), verticalArrangement = Arrangement.Center) {
        Text(
            "$greeting,",
            style = MaterialTheme.typography.displaySmall.copy(brush = gradient, fontWeight = FontWeight.SemiBold),
        )
        Text(
            "bugün ne yapalım?",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        )
        Spacer(Modifier.height(28.dp))
        val suggestions =
            listOf(
                "Annemi ara",
                "Yarın sabah 7'ye alarm kur",
                "Ahmet'e WhatsApp'tan geliyorum yaz",
                "Bugün hava nasıl giyineyim?",
                "Bana kısa bir fıkra anlat",
                "Feneri aç",
            )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.forEach { s ->
                Surface(
                    onClick = { onSend(s) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(s, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                }
            }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp),
            modifier = Modifier.widthIn(max = 300.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
        }
    }
}

@Composable
private fun YasarMark(spinning: Boolean = false) {
    val t = rememberInfiniteTransition(label = "mark")
    val a by t.animateFloat(if (spinning) 0.45f else 1f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    Box(
        Modifier.size(28.dp).alpha(a).background(Brush.linearGradient(listOf(Color(0xFF8B5CF6), Color(0xFFFF7A59))), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AssistantMessage(
    text: String,
    onSpeak: (String) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    Row(Modifier.fillMaxWidth()) {
        YasarMark()
        Spacer(Modifier.size(12.dp))
        Box(Modifier.weight(1f).combinedClickable(onClick = {}, onLongClick = { menu = true })) {
            MarkdownText(text, Modifier.padding(top = 3.dp))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Kopyala") }, leadingIcon = { Icon(Icons.Default.ContentCopy, null) }, onClick = {
                    clipboard.setText(AnnotatedString(text))
                    menu = false
                })
                DropdownMenuItem(text = { Text("Sesli oku") }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) }, onClick = {
                    onSpeak(text)
                    menu = false
                })
            }
        }
    }
}

/** The turn in progress: live steps, streamed answer, inline confirmation. */
@Composable
private fun LiveTurn(
    ui: SessionUi,
    liveText: String,
    actions: ChatActions,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (ui.state == AssistantState.LISTENING) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(22.dp)) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Mic, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.size(8.dp))
                        Text(ui.partial.ifEmpty { "Dinliyorum…" }, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth()) {
            YasarMark(spinning = liveText.isEmpty())
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (ui.steps.isNotEmpty()) ActionCard(ui.steps, done = ui.state == AssistantState.SPEAKING)
                if (liveText.isNotEmpty() && ui.state != AssistantState.AWAITING_CONFIRMATION) {
                    MarkdownText(liveText, Modifier.padding(top = 3.dp))
                } else if (ui.steps.isEmpty() && ui.state != AssistantState.AWAITING_CONFIRMATION) {
                    Text("Düşünüyorum…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
                }
                AnimatedVisibility(ui.state == AssistantState.AWAITING_CONFIRMATION && ui.confirmText != null, enter = fadeIn(), exit = fadeOut()) {
                    ConfirmCard(ui.confirmText.orEmpty(), actions.onConfirm)
                }
            }
        }
    }
}

@Composable
private fun ActionCard(
    steps: List<String>,
    done: Boolean,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            steps.takeLast(4).forEachIndexed { i, s ->
                val last = i == steps.takeLast(4).lastIndex
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (last && !done) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF30A46C), modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.size(10.dp))
                    Text(s, style = MaterialTheme.typography.bodyMedium, color = if (last) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ConfirmCard(
    text: String,
    onConfirm: (Boolean) -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(18.dp)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val question = text.substringBefore(com.x1npar1.yasar.agent.tools.CONFIRM_DETAIL)
            Text(question, style = MaterialTheme.typography.bodyLarge)
            if (question != text) {
                Text(
                    text.substringAfter(com.x1npar1.yasar.agent.tools.CONFIRM_DETAIL),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier =
                        Modifier.fillMaxWidth().heightIn(max = 260.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                            .verticalScroll(androidx.compose.foundation.rememberScrollState())
                            .padding(12.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { onConfirm(true) }) { Text("Evet, yap") }
                OutlinedButton(onClick = { onConfirm(false) }) { Text("Vazgeç") }
            }
            Text("Sesle de \"evet\" ya da \"hayır\" diyebilirsin.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Composer(
    ui: SessionUi,
    actions: ChatActions,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val busy = ui.active && ui.state in ACTIVE
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(Modifier.padding(start = 4.dp, end = 6.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Yaşar'a sor") },
                modifier = Modifier.weight(1f),
                maxLines = 5,
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
            )
            when {
                busy ->
                    IconButton(onClick = actions.onStop) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.Stop, "Durdur", tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(20.dp))
                        }
                    }
                text.isNotBlank() ->
                    IconButton(onClick = {
                        actions.onSend(text.trim())
                        text = ""
                    }) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Gönder", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                else -> {
                    IconButton(onClick = actions.onMic) { Icon(Icons.Default.Mic, "Konuş") }
                    IconButton(onClick = actions.onLive) {
                        Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.GraphicEq, "Canlı sohbet", tint = MaterialTheme.colorScheme.surface, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}

/** Full-screen voice conversation (Gemini Live style). */
@Composable
fun LiveMode(
    ui: SessionUi,
    onClose: () -> Unit,
    onTap: () -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0B0B1A), Color(0xFF1B1340), Color(0xFF0B0B1A))))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(Color(0xFFFF7A59), CircleShape))
                Spacer(Modifier.size(8.dp))
                Text("Canlı", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.weight(1f))
            Box(Modifier.clickable(onClick = onTap)) {
                com.x1npar1.yasar.core.ui.VoiceOrb(ui.state, ui.level, size = 220.dp)
            }
            Spacer(Modifier.height(32.dp))
            val caption =
                when {
                    ui.state == AssistantState.LISTENING -> ui.partial.ifEmpty { "Dinliyorum…" }
                    ui.streaming.isNotEmpty() -> ui.streaming
                    ui.confirmText != null -> ui.confirmText.orEmpty().replace(com.x1npar1.yasar.agent.tools.CONFIRM_DETAIL, "\n\n")
                    ui.reply.isNotEmpty() && ui.state == AssistantState.SPEAKING -> ui.reply
                    ui.steps.isNotEmpty() -> ui.steps.last()
                    ui.state == AssistantState.THINKING -> "Düşünüyorum…"
                    else -> "Konuşmak için küreye dokun"
                }
            // Long answers or messages scroll instead of being cut off.
            Text(
                com.x1npar1.yasar.voice.session.SpeechText.clean(caption),
                color = Color.White.copy(alpha = 0.9f),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().weight(2f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState()),
            )
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onTap, modifier = Modifier.size(64.dp).background(Color.White.copy(alpha = 0.12f), CircleShape)) {
                    Icon(Icons.Default.Mic, "Konuş", tint = Color.White)
                }
                IconButton(onClick = onClose, modifier = Modifier.size(64.dp).background(Color(0xFFE5484D), CircleShape)) {
                    Icon(Icons.Default.Close, "Bitir", tint = Color.White)
                }
            }
        }
    }
}
