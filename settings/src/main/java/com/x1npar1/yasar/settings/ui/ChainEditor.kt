package com.x1npar1.yasar.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.data.settings.ChainModel
import com.x1npar1.yasar.data.settings.LlmProviderId
import com.x1npar1.yasar.settings.SettingsViewModel

/**
 * Model chain editor (prompt §6.2): long-press the handle and drag to reorder, or use the arrows (TalkBack
 * friendly). Each model can be switched off and its tool/vision flags corrected.
 */
@Composable
fun ChainEditor(
    vm: SettingsViewModel,
    chain: List<ChainModel>,
) {
    val rowHeight = 76.dp
    val rowPx = with(LocalDensity.current) { rowHeight.toPx() }
    val items = remember(chain) { mutableStateListOf<ChainModel>().apply { addAll(chain) } }
    var dragging by remember { mutableIntStateOf(-1) }
    var offset by remember { mutableFloatStateOf(0f) }
    var expanded by remember { mutableStateOf<String?>(null) }
    val cooldowns = remember(chain) { vm.cooldowns() }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.refreshModels(LlmProviderId.NVIDIA) }) { Text("NVIDIA modellerini çek") }
            OutlinedButton(onClick = { vm.refreshModels(LlmProviderId.GEMINI) }) { Text("Gemini modellerini çek") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.recommendOrder(LlmProviderId.NVIDIA) }) { Text("Önerilen sıra") }
            OutlinedButton(onClick = { vm.resetCooldowns() }) { Text("Beklemeleri sıfırla") }
        }
        if (items.isEmpty()) {
            Text("Henüz model yok. API anahtarını girip modelleri çek; boş bırakılırsa Yaşar listeyi kendisi çeker ve önerilen sırayı kullanır.", style = MaterialTheme.typography.bodySmall)
        }
        items.forEachIndexed { index, m ->
            val key = "${m.provider}/${m.id}"
            val isDragged = index == dragging
            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = if (isDragged) offset else 0f
                        shadowElevation = if (isDragged) 12f else 0f
                    }
                    .background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)
                    .padding(horizontal = 8.dp),
            ) {
                Row(Modifier.height(rowHeight).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.DragHandle,
                        contentDescription = "Sürükle",
                        modifier =
                            Modifier.size(28.dp).pointerInput(m) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = items.indexOf(m)
                                        offset = 0f
                                    },
                                    onDrag = { change, drag ->
                                        change.consume()
                                        offset += drag.y
                                        val i = dragging
                                        if (offset > rowPx * 0.6f && i < items.lastIndex) {
                                            items.add(i + 1, items.removeAt(i))
                                            dragging = i + 1
                                            offset -= rowPx
                                        } else if (offset < -rowPx * 0.6f && i > 0) {
                                            items.add(i - 1, items.removeAt(i))
                                            dragging = i - 1
                                            offset += rowPx
                                        }
                                    },
                                    onDragEnd = {
                                        dragging = -1
                                        offset = 0f
                                        vm.reorderChain(items.toList())
                                    },
                                    onDragCancel = {
                                        dragging = -1
                                        offset = 0f
                                    },
                                )
                            },
                    )
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp).semantics { contentDescription = "${index + 1}. ${m.id}" }) {
                        Text("${index + 1}. ${m.id.substringAfterLast('/')}", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                        val tags =
                            listOfNotNull(
                                m.provider.name.lowercase(),
                                "araç".takeIf { m.tools },
                                "görsel".takeIf { m.vision },
                                "${m.contextTokens / 1000}k",
                                cooldowns[key]?.let { "beklemede" },
                            )
                        Text(tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.moveModel(m, -1) }) { Icon(Icons.Default.KeyboardArrowUp, "Yukarı taşı") }
                    IconButton(onClick = { vm.moveModel(m, 1) }) { Icon(Icons.Default.KeyboardArrowDown, "Aşağı taşı") }
                    Switch(checked = m.enabled, onCheckedChange = { on -> vm.editModel(m) { it.copy(enabled = on) } })
                }
                if (expanded == key) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                        AssistChip(onClick = { vm.editModel(m) { it.copy(tools = !it.tools) } }, label = { Text(if (m.tools) "Araç: var" else "Araç: yok") })
                        AssistChip(onClick = { vm.editModel(m) { it.copy(vision = !it.vision) } }, label = { Text(if (m.vision) "Görsel: var" else "Görsel: yok") })
                    }
                }
                Text(
                    if (expanded == key) "Yetenekleri gizle" else "Yetenekleri düzenle",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 6.dp).clickable { expanded = if (expanded == key) null else key },
                )
            }
        }
    }
}
