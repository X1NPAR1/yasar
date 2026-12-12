package com.x1npar1.yasar.ui.chat

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.data.db.ConversationSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal fun groupLabel(
    at: Long,
    today: LocalDate = LocalDate.now(),
): String {
    val d = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    return when {
        d == today -> "Bugün"
        d == today.minusDays(1) -> "Dün"
        d.isAfter(today.minusDays(7)) -> "Son 7 gün"
        d.isAfter(today.minusDays(30)) -> "Son 30 gün"
        else -> "Daha eski"
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationDrawer(
    conversations: List<ConversationSummary>,
    current: Long,
    onNew: () -> Unit,
    onOpen: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onSettings: () -> Unit,
    onPermissions: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    ModalDrawerSheet(drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxHeight()) {
        Column(Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding()) {
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Sohbetlerde ara") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors =
                    TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                modifier = Modifier.fillMaxWidth().padding(12.dp),
            )
            NavigationDrawerItem(
                label = { Text("Yeni sohbet") },
                icon = { Icon(Icons.Default.EditNote, null) },
                selected = false,
                onClick = onNew,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            val filtered = conversations.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
            LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                var lastGroup = ""
                filtered.forEach { c ->
                    val g = groupLabel(c.lastAt)
                    if (g != lastGroup) {
                        lastGroup = g
                        item(key = "g-$g") {
                            Text(
                                g,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 6.dp),
                            )
                        }
                    }
                    item(key = c.conversationId) {
                        var menu by remember { mutableStateOf(false) }
                        val selected = c.conversationId == current
                        Box {
                            Row(
                                Modifier.fillMaxWidth()
                                    .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(24.dp))
                                    .combinedClickable(onClick = { onOpen(c.conversationId) }, onLongClick = { menu = true })
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(c.title.ifBlank { "Sohbet" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Sil") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = {
                                    menu = false
                                    onDelete(c.conversationId)
                                })
                            }
                        }
                    }
                }
                if (filtered.isEmpty()) {
                    item {
                        Text(
                            if (query.isBlank()) "Henüz sohbet yok." else "Sonuç yok.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                NavigationDrawerItem(label = { Text("İzinler ve kurulum") }, icon = { Icon(Icons.Default.Shield, null) }, selected = false, onClick = onPermissions)
                NavigationDrawerItem(label = { Text("Ayarlar") }, icon = { Icon(Icons.Default.Settings, null) }, selected = false, onClick = onSettings)
            }
            Spacer(Modifier.size(4.dp))
        }
    }
}
