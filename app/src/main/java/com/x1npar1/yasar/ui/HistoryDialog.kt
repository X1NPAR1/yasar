package com.x1npar1.yasar.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.x1npar1.yasar.data.db.ConversationSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Past conversations; tapping one continues it, the trash icon deletes it. */
@Composable
fun HistoryDialog(
    conversations: List<ConversationSummary>,
    current: Long,
    onOpen: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    val fmt = SimpleDateFormat("d MMM HH:mm", Locale.forLanguageTag("tr"))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sohbetler") },
        text = {
            if (conversations.isEmpty()) {
                Text("Henüz sohbet yok.")
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(conversations, key = { it.conversationId }) { c ->
                        ListItem(
                            modifier = Modifier.clickable { onOpen(c.conversationId) },
                            headlineContent = {
                                Text(
                                    c.title.ifBlank { "Sohbet" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (c.conversationId == current) FontWeight.Bold else null,
                                )
                            },
                            supportingContent = {
                                Text("${fmt.format(Date(c.lastAt))} · ${c.count} mesaj", style = MaterialTheme.typography.bodySmall)
                            },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(onClick = { onDelete(c.conversationId) }) { Icon(Icons.Default.Delete, "Sil") }
                                }
                            },
                        )
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Text("Yeni sohbet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Kapat") } },
        modifier = Modifier.fillMaxWidth().padding(8.dp),
    )
}
