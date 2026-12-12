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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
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
            YasarTheme(darkTheme = true) {
                val ui by session.ui.collectAsStateWithLifecycle()
                var shown by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) { shown = true }
                // While the agent operates other apps the panel must get out of the way; it returns for questions.
                LaunchedEffect(ui.active, ui.state) {
                    if (!ui.active) {
                        delay(1200)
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
                        Panel(ui, session)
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
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(YasarColors.InkSurface, RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(width = 40.dp, height = 4.dp).background(Color4, RoundedCornerShape(2.dp)))
        Spacer(Modifier.height(12.dp))
        VoiceOrb(ui.state, ui.level, size = 132.dp)
        Text(
            stateLabel(ui.state),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        val heard = ui.partial.ifEmpty { ui.userText }
        if (heard.isNotEmpty()) {
            Text("“$heard”", style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
        }
        if (ui.reply.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                ui.reply,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (ui.steps.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ui.steps.forEachIndexed { i, s ->
                    val done = i < ui.steps.lastIndex || ui.state != AssistantState.ACTING
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (done) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                            null,
                            tint = if (done) YasarColors.Teal else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(s, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        ui.confirmText?.let { text ->
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier.fillMaxWidth().background(YasarColors.InkSurfaceHigh, RoundedCornerShape(20.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Onay gerekiyor", style = MaterialTheme.typography.labelLarge, color = YasarColors.Warning)
                Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { session.confirmFromUi(false) }) { Text("Hayır") }
                    Button(onClick = { session.confirmFromUi(true) }) { Text("Evet, yap") }
                }
                Text("Sesle de \"evet\" ya da \"hayır\" diyebilirsin.", style = MaterialTheme.typography.bodySmall)
            }
        }
        ui.notice?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = YasarColors.Warning)
        }
        Spacer(Modifier.height(16.dp))
        if (ui.active) {
            FilledTonalButton(
                onClick = { EmergencyStop.stop("panel") },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = YasarColors.Danger, contentColor = androidx.compose.ui.graphics.Color.White),
            ) {
                Icon(Icons.Default.Stop, null)
                Spacer(Modifier.size(6.dp))
                Text("DURDUR")
            }
        }
    }
}

private val Color4 = androidx.compose.ui.graphics.Color(0x55FFFFFF)

private fun stateLabel(s: AssistantState) =
    when (s) {
        AssistantState.IDLE -> "Hazır"
        AssistantState.LISTENING -> "Dinliyorum…"
        AssistantState.THINKING -> "Düşünüyorum…"
        AssistantState.ACTING -> "Yapıyorum…"
        AssistantState.SPEAKING -> "Konuşuyorum"
        AssistantState.AWAITING_CONFIRMATION -> "Onayını bekliyorum"
    }
