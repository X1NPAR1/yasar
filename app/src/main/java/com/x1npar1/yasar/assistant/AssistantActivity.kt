package com.x1npar1.yasar.assistant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.x1npar1.yasar.core.EmergencyStop
import com.x1npar1.yasar.core.model.AssistantState
import com.x1npar1.yasar.core.ui.VoiceOrb
import com.x1npar1.yasar.core.ui.YasarColors
import com.x1npar1.yasar.core.ui.YasarTheme
import com.x1npar1.yasar.voice.session.SessionUi
import com.x1npar1.yasar.voice.session.VoiceSession
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import javax.inject.Inject

/**
 * The wake-up panel (prompt §8): slides up from the bottom over whatever app is open, shows the orb, live
 * transcript, the agent's steps, a confirmation card and a STOP button. It closes itself when the session ends
 * so the agent can operate the app underneath.
 */
@AndroidEntryPoint
class AssistantActivity : ComponentActivity() {
    @Inject lateinit var session: VoiceSession

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            YasarTheme {
                val ui by session.ui.collectAsStateWithLifecycle()
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                // While the agent operates other apps the panel must get out of the way; it returns for questions.
                LaunchedEffect(ui.active, ui.state) {
                    if (!ui.active) {
                        // Leave the answer on screen long enough to read, like Gemini's overlay.
                        delay(if (session.ui.value.reply.length > 80) 9000 else 4500)
                        if (!session.ui.value.active) finish()
                    } else if (ui.state == AssistantState.ACTING) {
                        moveTaskToBack(true)
                    }
                }
                Box(
                    Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null) { if (!ui.active) finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    AnimatedVisibility(shown, enter = slideInVertically { it } + fadeIn()) {
                        Panel(ui, session) {
                            startActivity(android.content.Intent(this@AssistantActivity, com.x1npar1.yasar.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                            finish()
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // The panel resumes when the agent asks something; nothing else to do here.
    }
}

@Composable
private fun Panel(
    ui: SessionUi,
    session: VoiceSession,
    onOpenChat: () -> Unit,
) {
    val answer = ui.streaming.ifEmpty { ui.reply }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp))
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VoiceOrb(ui.state, ui.level, size = 44.dp)
            Spacer(Modifier.size(12.dp))
            Column(Modifier.weight(1f)) {
                val heard = ui.partial.ifEmpty { ui.userText }
                Text(
                    heard.ifEmpty { stateLabel(ui.state) },
                    style = MaterialTheme.typography.titleMedium,
                    color = if (heard.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                )
                if (heard.isNotEmpty()) {
                    Text(stateLabel(ui.state), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (ui.active) {
                FilledTonalButton(
                    onClick = { EmergencyStop.stop("panel") },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = YasarColors.Danger, contentColor = androidx.compose.ui.graphics.Color.White),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Icon(Icons.Default.Stop, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Durdur")
                }
            }
        }
        if (ui.steps.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ui.steps.takeLast(3).forEachIndexed { i, s ->
                    val done = i < ui.steps.takeLast(3).lastIndex || ui.state != AssistantState.ACTING
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            null,
                            tint = if (done) YasarColors.Success else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(s, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (answer.isNotEmpty() && ui.confirmText == null) {
            Spacer(Modifier.height(12.dp))
            Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }) {
                com.x1npar1.yasar.ui.chat.MarkdownText(answer)
            }
        }
        ui.confirmText?.let { text ->
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f), RoundedCornerShape(20.dp)).padding(16.dp),
            ) {
                Text(text, style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { session.confirmFromUi(true) }) { Text("Evet, yap") }
                    OutlinedButton(onClick = { session.confirmFromUi(false) }) { Text("Vazgeç") }
                }
                Spacer(Modifier.height(6.dp))
                Text("Sesle de \"evet\" ya da \"hayır\" diyebilirsin.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        ui.notice?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = YasarColors.Warning)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.AssistChip(onClick = onOpenChat, label = { Text("Sohbette devam et") })
            Spacer(Modifier.weight(1f))
            if (!ui.active) {
                androidx.compose.material3.IconButton(onClick = { session.onWake() }) {
                    Icon(Icons.Default.Mic, "Tekrar konuş", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

private fun stateLabel(s: AssistantState) =
    when (s) {
        AssistantState.IDLE -> "Hazır"
        AssistantState.LISTENING -> "Dinliyorum…"
        AssistantState.THINKING -> "Düşünüyorum…"
        AssistantState.ACTING -> "Yapıyorum…"
        AssistantState.SPEAKING -> "Yanıtlıyorum"
        AssistantState.AWAITING_CONFIRMATION -> "Onayını bekliyorum"
    }
