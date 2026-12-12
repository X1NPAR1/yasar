package com.x1npar1.yasar.settings.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.data.db.UsageEventEntity
import com.x1npar1.yasar.settings.SettingsViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Usage dashboard (prompt §6.3): requests per day, tokens, errors and failover history per model. */
@Composable
fun UsagePage(vm: SettingsViewModel) {
    val events by vm.usage.collectAsState()
    val s by vm.settings.collectAsState()
    val today = startOfDay(0)
    val todayCount = events.count { it.timestamp >= today }

    Section("Bugün") {
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Stat("İstek", "$todayCount")
            Stat("Token", formatK(events.filter { it.timestamp >= today }.sumOf { it.inputTokens + it.outputTokens }))
            Stat("Hata", "${events.count { it.timestamp >= today && !it.success }}")
        }
        LinearProgressIndicator(progress = { (todayCount.toFloat() / s.dailyRequestLimit).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
        Text(
            if (todayCount >= s.dailyRequestLimit) "Günlük limit aşıldı (${s.dailyRequestLimit})" else "Günlük limit: $todayCount / ${s.dailyRequestLimit}",
            style = MaterialTheme.typography.bodySmall,
            color = if (todayCount >= s.dailyRequestLimit * 0.9) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Section("Son 7 gün (istek)") { DailyBars(events) }
    Section("Model bazında") {
        events.groupBy { "${it.provider.lowercase()} · ${it.model.substringAfterLast('/')}" }
            .entries.sortedByDescending { it.value.size }
            .forEach { (k, list) ->
                Column {
                    Text(k, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${list.size} istek · ${formatK(list.sumOf { it.inputTokens + it.outputTokens })} token · ${list.count { !it.success }} hata",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        if (events.isEmpty()) Text("Henüz kullanım yok.")
    }
    Section("Model geçiş geçmişi") {
        val fmt = SimpleDateFormat("d MMM HH:mm", Locale.forLanguageTag("tr"))
        val switches = events.filter { it.failoverFrom != null && it.success }.take(30)
        if (switches.isEmpty()) Text("Otomatik geçiş olmadı.")
        switches.forEach { e ->
            Text("${fmt.format(Date(e.timestamp))}  ${e.failoverFrom!!.substringAfterLast('/')} → ${e.model.substringAfterLast('/')}", style = MaterialTheme.typography.bodySmall)
        }
        val errors = events.filter { !it.success }.groupingBy { it.error ?: "?" }.eachCount()
        if (errors.isNotEmpty()) Text("Hata türleri: " + errors.entries.joinToString { "${it.key.lowercase()} ${it.value}" }, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Stat(
    label: String,
    value: String,
) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DailyBars(events: List<UsageEventEntity>) {
    val days = (6 downTo 0).map { d -> startOfDay(d) }
    val counts = days.map { start -> events.count { it.timestamp in start until start + DAY_MS } to events.count { it.timestamp in start until start + DAY_MS && !it.success } }
    val max = (counts.maxOfOrNull { it.first } ?: 0).coerceAtLeast(1)
    val ok = MaterialTheme.colorScheme.primary
    val err = MaterialTheme.colorScheme.error
    val labelFmt = SimpleDateFormat("EEE", Locale.forLanguageTag("tr"))
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).semantics {
            contentDescription = "Son 7 gün istek sayıları: " + counts.joinToString { it.first.toString() }
        },
    ) {
        val slot = size.width / counts.size
        val barW = slot * 0.55f
        counts.forEachIndexed { i, (total, errs) ->
            val h = size.height * total / max
            val x = i * slot + (slot - barW) / 2
            drawRoundRect(ok, Offset(x, size.height - h), Size(barW, h), CornerRadius(6f, 6f))
            val eh = size.height * errs / max
            if (eh > 0) drawRoundRect(err, Offset(x, size.height - eh), Size(barW, eh), CornerRadius(6f, 6f))
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
        days.forEach { Text(labelFmt.format(Date(it)), style = MaterialTheme.typography.labelSmall) }
    }
}

private const val DAY_MS = 24 * 3600_000L

private fun startOfDay(daysAgo: Int): Long =
    Calendar.getInstance().apply {
        add(Calendar.DAY_OF_YEAR, -daysAgo)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

private fun formatK(n: Int) = if (n >= 1000) "%.1fk".format(n / 1000f) else "$n"
