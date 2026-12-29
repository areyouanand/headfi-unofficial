package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest

@Composable
private fun LocalPhoto(file: ForumFile, modifier: Modifier, scale: ContentScale) {
    val context = LocalContext.current
    val request = remember(context, file) {
        ImageRequest.Builder(context).data(file.uri)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .networkCachePolicy(CachePolicy.DISABLED)
            .build()
    }
    AsyncImage(request, file.name, modifier.clip(MaterialTheme.shapes.medium), contentScale = scale)
}

@Composable
internal fun ForumAttachmentStrip(
    attachments: ForumAttachments, enabled: Boolean, draft: ForumDraft, onEdit: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (attachments.hasFiles) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(attachments.files, key = { _, file -> file.marker }) { index, file ->
                val inline = file.marker in draft.body.text
                val active = enabled && !attachments.picking
                val insert = file.isImage && attachments.canInsert
                val label = if (inline) "Remove inline" else "Insert inline"
                val toggle = {
                    if (inline) draft.removeToken(file.marker)
                    else draft.insert(file.marker)
                    onEdit()
                }
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = if (inline) colors.primaryContainer else colors.surfaceContainerHigh
                ) {
                    Row(Modifier.padding(start = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.clip(MaterialTheme.shapes.medium).clickable(
                                enabled = insert && active, onClickLabel = label, onClick = toggle
                            ).heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (file.isImage) LocalPhoto(file, Modifier.size(46.dp), ContentScale.Crop)
                            else Icon(Icons.Outlined.AttachFile, null, tint = colors.primary)
                            Column(Modifier.widthIn(max = 104.dp)) {
                                val number = if (attachments.files.size > 1) "${index + 1} of ${attachments.files.size} · " else ""
                                Text(number + file.name, style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (insert) Text(label, style = MaterialTheme.typography.labelSmall,
                                    color = if (inline) colors.onPrimaryContainer else colors.primary)
                            }
                        }
                        if (attachments.files.size > 1 && !attachments.hasUploads) {
                            IconButton(onClick = { attachments.move(file, -1); onEdit() },
                                enabled = active && index > 0) {
                                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Move ${file.name} earlier")
                            }
                            IconButton(onClick = { attachments.move(file, 1); onEdit() },
                                enabled = active && index < attachments.files.lastIndex) {
                                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Move ${file.name} later")
                            }
                        }
                        when {
                            attachments.uploading == file -> CircularProgressIndicator(
                                Modifier.padding(14.dp).size(20.dp), strokeWidth = 2.dp)
                            attachments.uploaded(file) -> Icon(Icons.Outlined.CheckCircle, "Uploaded",
                                Modifier.padding(12.dp), tint = colors.primary)
                            else -> IconButton(onClick = {
                                if (inline) draft.removeToken(file.marker)
                                attachments.remove(file)
                                onEdit()
                            }, enabled = active) { Icon(Icons.Outlined.Close, "Remove ${file.name}") }
                        }
                    }
                }
            }
        }
        val note = when {
            attachments.hasUploads -> "Checked files are linked to this draft on Head-Fi."
            attachments.files.any { !it.persisted } -> "Some files are available only until you close the editor."
            else -> null
        }
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        attachments.problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
    }
}

/** Slice the annotated body so existing emphasis, links and line breaks survive around each photo. */
@Composable
internal fun ForumAttachmentPreview(
    attachments: ForumAttachments, styled: AnnotatedString, style: TextStyle
) {
    val colors = MaterialTheme.colorScheme
    val files = attachments.files
    val inserted = files.filter { it.isImage && it.marker in styled.text }.associateBy { it.marker }
    if (styled.text.isBlank() && files.isEmpty()) Text("Nothing to preview yet.", color = colors.onSurfaceVariant)
    fun section(start: Int, end: Int) = styled.subSequence(start, end)
    @Composable fun picture(file: ForumFile) {
        LocalPhoto(file, Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 328.dp)
            .clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer), ContentScale.Fit)
    }
    var start = 0
    for (match in photoMarker.findAll(styled.text)) {
        val text = section(start, match.range.first)
        if (text.isNotBlank()) SelectionContainer { Text(text, style = style) }
        val photo = inserted[match.value]
        if (photo != null) picture(photo)
        else Text("Photo unavailable. Reattach it or remove its marker.", color = colors.error)
        start = match.range.last + 1
    }
    val rest = section(start, styled.length)
    if (rest.isNotBlank()) SelectionContainer { Text(rest, style = style) }
    val remaining = files.filterNot { it.marker in inserted }
    if (remaining.isNotEmpty()) {
        HorizontalDivider(color = colors.outlineVariant)
        Text("Attachments", style = MaterialTheme.typography.titleSmall)
        remaining.forEach { file ->
            if (file.isImage) picture(file)
            else Text(file.name, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
