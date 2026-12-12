package com.x1npar1.yasar.core.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.core.model.AssistantState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The Yaşar "voice orb": a gradient core with three phase-shifted sine rings.
 * Ring amplitude follows [level] (0..1 mic or TTS level); the state selects speed and palette.
 */
@Composable
fun VoiceOrb(
    state: AssistantState,
    level: Float,
    modifier: Modifier = Modifier,
    size: Dp = 160.dp,
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val speed =
        when (state) {
            AssistantState.IDLE -> 6000
            AssistantState.LISTENING -> 1800
            AssistantState.THINKING, AssistantState.ACTING -> 1100
            AssistantState.SPEAKING -> 1400
            AssistantState.AWAITING_CONFIRMATION -> 2400
        }
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(speed, easing = LinearEasing), RepeatMode.Restart),
        label = "phase",
    )
    val breathe by transition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(2200), RepeatMode.Reverse),
        label = "breathe",
    )
    val amp by animateFloatAsState(
        targetValue =
            when (state) {
                AssistantState.IDLE -> 0.05f
                AssistantState.THINKING, AssistantState.ACTING -> 0.35f
                else -> 0.15f + level.coerceIn(0f, 1f) * 0.85f
            },
        animationSpec = tween(120),
        label = "amp",
    )
    val colors =
        when (state) {
            AssistantState.AWAITING_CONFIRMATION -> listOf(YasarColors.Warning, YasarColors.Coral)
            AssistantState.THINKING, AssistantState.ACTING -> listOf(YasarColors.Teal, YasarColors.Indigo)
            else -> listOf(YasarColors.Violet, YasarColors.Coral)
        }
    Canvas(modifier.size(size).semantics { contentDescription = "Yaşar ${state.name.lowercase()}" }) {
        val r = min(this.size.width, this.size.height) / 2f
        val c = Offset(this.size.width / 2, this.size.height / 2)
        drawCircle(
            brush = Brush.radialGradient(listOf(colors[0].copy(alpha = 0.35f), colors[1].copy(alpha = 0f)), c, r),
            radius = r,
            center = c,
        )
        drawCircle(
            brush = Brush.linearGradient(colors, Offset.Zero, Offset(this.size.width, this.size.height)),
            radius = r * 0.42f * breathe,
            center = c,
        )
        repeat(3) { ring ->
            val path = Path()
            val baseR = r * (0.55f + ring * 0.12f)
            val steps = 96
            for (i in 0..steps) {
                val t = i / steps.toFloat() * 2 * PI.toFloat()
                val rr = baseR + sin(t * (3 + ring) + phase * (1 + ring * 0.4f)) * amp * r * 0.12f
                val x = c.x + rr * cos(t)
                val y = c.y + rr * sin(t)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, colors[ring % 2].copy(alpha = 0.55f - ring * 0.12f), style = Stroke(width = 3.dp.toPx()))
        }
    }
}
