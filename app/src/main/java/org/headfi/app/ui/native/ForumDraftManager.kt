package org.headfi.app.ui.native

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.headfi.app.data.ForumDraftStore
import org.headfi.app.data.SavedForumDraft
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.theme.GlassPanel
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ForumDraftManager(store: ForumDraftStore, open: (SavedForumDraft) -> Unit, close: () -> Unit) {
    val drafts by store.drafts.collectAsState()
    val ready by store.ready.collectAsState()
    val failed by store.writeFailed.collectAsState()
    var deleting by remember(store) { mutableStateOf<String?>(null) }
    val colors = MaterialTheme.colorScheme
    val dates = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    AppSheet("Forum drafts", close) {
        if (failed) {
            Text("Couldn’t update drafts on this device. Keep a copy before leaving the app.",
                color = colors.error, style = MaterialTheme.typography.bodyMedium)
        }
        if (!ready) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (drafts.isEmpty()) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.EditNote, null, tint = colors.primary, modifier = Modifier.size(32.dp))
                    Text("No drafts yet", style = MaterialTheme.typography.titleMedium)
                    Text("Replies, new threads and post edits you save on this device appear here.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        } else {
            Text("Drafts stay on this device until you post, delete them or sign out.",
                Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant)
            drafts.forEach { draft ->
                key(draft.id) {
                    val mode = WritingMode.forUrl(draft.url).heading
                    val title = draft.title.ifBlank { mode }
                    GlassPanel(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).clickable(
                                role = Role.Button, onClickLabel = "Resume draft", onClick = { open(draft) }
                            ).padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(mode, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis)
                                if (draft.uncertain) {
                                    Text("Posting wasn’t confirmed. Check Head-Fi before trying again.",
                                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(dates.format(Date(draft.updatedAt)), Modifier.weight(1f, fill = false),
                                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    if (draft.attachments.isNotEmpty()) {
                                        Icon(Icons.Outlined.AttachFile, "Attachments", Modifier.size(16.dp))
                                        Text(draft.attachments.size.toString(), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            IconButton(onClick = { deleting = draft.id }) {
                                Icon(Icons.Outlined.DeleteOutline, "Delete draft for $title")
                            }
                        }
                    }
                }
            }
        }
    }

    val selected = drafts.firstOrNull { it.id == deleting } ?: return
    AlertDialog(
        onDismissRequest = { deleting = null },
        title = { Text("Delete draft?") },
        text = { Text("This removes the local draft for “" +
            selected.title.ifBlank { WritingMode.forUrl(selected.url).heading } +
            "”. Your original files and posts on Head-Fi stay unchanged.") },
        confirmButton = {
            TextButton(onClick = { store.remove(selected.id); deleting = null }) {
                Text("Delete", color = colors.error)
            }
        },
        dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
    )
}
