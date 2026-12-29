package org.headfi.app.ui.native

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.headfi.app.net.xenforo.ForumWriteParser
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass

/** Keep the subject visible while writing. Longer settings share the draft with the main editor. */
@Composable
internal fun ForumDetails(
    draft: ForumDraft, options: List<Int>, validation: Map<Int, String>, enabled: Boolean,
    compact: Boolean, preview: Boolean, onEdit: () -> Unit, onFieldFocus: (Boolean) -> Unit
) {
    val form = draft.form
    val poll = remember(form) { ForumWriteParser.poll(form) }
    val title = options.firstOrNull { form.fields[it].name == "title" }
    val details = options.filter { it != title && form.active(it, draft.fields) }
    if (title == null && details.isEmpty()) return
    var open by remember(draft) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val needsAttention = details.any { it in validation }
    val hasPoll = poll != null && poll.question in details &&
        (draft.fields[poll.question].any(String::isNotBlank) || poll.answers.any { draft.fields[it].any(String::isNotBlank) })
    val label = when {
        title == null -> "Post options"
        hasPoll || poll != null && !preview -> "Options & poll"
        else -> "Options"
    }

    if (title == null && details.size == 1 && form.fields[details.first()].name in setOf("reason", "edit_reason")) {
        val index = details.first()
        val text = draft.fields[index].firstOrNull().orEmpty()
        if (!preview || text.isNotBlank()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).glass(24.dp)
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.EditNote, null, tint = colors.primary)
                if (preview) Text(text, style = MaterialTheme.typography.bodyMedium)
                else BasicTextField(text, onValueChange = { draft.option(index, listOf(it)); onEdit() },
                    modifier = Modifier.weight(1f).onFocusChanged { onFieldFocus(it.isFocused) }
                        .semantics { contentDescription = "Reason for editing" },
                    singleLine = true, enabled = enabled && !form.fields[index].readOnly,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    decorationBox = { field ->
                        Box {
                            if (text.isBlank()) Text(if (form.fields[index].required) "Reason for editing" else "Reason for editing (optional)",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (index in validation) colors.error else colors.onSurfaceVariant)
                            field()
                        }
                    })
            }
        }
        return
    }

    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
        if (title != null) {
            val value = draft.fields[title].firstOrNull().orEmpty()
            if (preview) {
                Text(value.ifBlank { "Untitled thread" }, Modifier.weight(1f).padding(start = 6.dp),
                    style = MaterialTheme.typography.titleMedium, maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis)
            } else {
                val issue = validation[title]
                val field = form.fields[title]
                BasicTextField(
                    value = value, onValueChange = { draft.option(title, listOf(it)); onEdit() },
                    modifier = Modifier.weight(1f).glass(20.dp).onFocusChanged { onFieldFocus(it.isFocused) }.semantics {
                        contentDescription = "Thread title"
                        if (issue != null) error(issue)
                    },
                    enabled = enabled && !field.readOnly, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next),
                    textStyle = MaterialTheme.typography.titleMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    decorationBox = { input ->
                        Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 56.dp)
                            .padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                if (value.isEmpty()) Text("Thread title", maxLines = 1,
                                    color = if (issue != null) colors.error else colors.onSurfaceVariant)
                                input()
                            }
                            if (issue != null) Icon(Icons.Outlined.ErrorOutline, issue, tint = colors.error)
                            else field.limit?.takeIf { value.length + 12 >= it }?.let { limit ->
                                Text(value.length.toString() + "/$limit", Modifier.padding(start = 4.dp),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                )
            }
        }
        if (details.isNotEmpty()) {
            FilledTonalButton(
                onClick = { focus.clearFocus(); open = true }, enabled = enabled || preview,
                modifier = Modifier.widthIn(max = 152.dp),
                colors = if (needsAttention) ButtonDefaults.filledTonalButtonColors(
                    containerColor = colors.errorContainer, contentColor = colors.onErrorContainer
                ) else ButtonDefaults.filledTonalButtonColors(),
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Icon(when {
                    needsAttention -> Icons.Outlined.ErrorOutline
                    hasPoll -> Icons.Outlined.Poll
                    else -> Icons.Outlined.Tune
                }, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    if (!open) return
    val close = { open = false }
    AppSheet(if (title == null) "Post options" else "Thread details", close) {
        if (preview && title != null) Text(draft.fields[title].firstOrNull().orEmpty(),
            style = MaterialTheme.typography.titleMedium)
        val general = details.filterNot { poll != null && it in poll.indices }
        if (general.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for (i in general) key(i) {
                    DetailField(draft, i, validation[i], enabled, preview, onEdit)
                }
            }
        }
        if (poll != null && poll.question in details && (!preview || hasPoll)) {
            val answers = poll.answers.filter { it in details }
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Outlined.Poll, null, tint = colors.primary)
                        Text("Poll", style = MaterialTheme.typography.titleMedium)
                    }
                    if (!preview && poll.type == null && !form.fields[poll.question].required) {
                        Text("Leave the question and choices blank to skip the poll.",
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                    DetailField(draft, poll.question, validation[poll.question], enabled, preview, onEdit)
                    PollChoices(draft, answers, validation, enabled, preview, onEdit)
                    for (i in poll.indices) if (i in details && i != poll.question && i !in answers) key(i) {
                        DetailField(draft, i, validation[i], enabled, preview, onEdit)
                    }
                }
            }
        }
        Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Done") }
    }
}

@Composable
private fun DetailField(
    draft: ForumDraft, index: Int, issue: String?, enabled: Boolean, preview: Boolean, onEdit: () -> Unit
) {
    val field = draft.form.fields[index]
    val values = draft.fields[index]
    if (preview) {
        val selected = when {
            field.toggle -> if (values.isEmpty()) "Off" else "On"
            field.choices.isNotEmpty() -> field.choices.filter { it.value in values }.joinToString { it.label }
            else -> values.joinToString()
        }
        Column {
            Text(field.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(selected.ifBlank { "None" }, style = MaterialTheme.typography.bodyLarge)
        }
    } else {
        FieldControl(field, values, enabled, issue != null) { draft.option(index, it); onEdit() }
        if (issue != null) Text(issue, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

/** Answer slots refer to indices, since each repeated input has the same name. */
@Composable
private fun PollChoices(
    draft: ForumDraft, answers: List<Int>, validation: Map<Int, String>, enabled: Boolean,
    preview: Boolean, onEdit: () -> Unit
) {
    val values = answers.map { draft.fields[it].firstOrNull().orEmpty() }
    if (preview) {
        values.filter(String::isNotBlank).forEach { choice ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.RadioButtonUnchecked, null, Modifier.size(20.dp))
                Text(choice, style = MaterialTheme.typography.bodyMedium)
            }
        }
        return
    }
    val focus = LocalFocusManager.current
    val fields = answers.map { draft.form.fields[it] }
    val required = maxOf(2, fields.indexOfLast { it.required } + 1).coerceAtMost(answers.size)
    var count by remember(draft, answers) {
        mutableIntStateOf(maxOf(required, values.indexOfLast(String::isNotBlank) + 1))
    }
    val visible = maxOf(count, answers.indexOfLast { it in validation } + 1)
    val removable = visible > required && fields.take(visible).none { it.readOnly }
    for (slot in 0 until visible) key(answers[slot]) {
        val i = answers[slot]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                FieldControl(fields[slot].copy(label = "Choice " + (slot + 1), hint = null),
                    draft.fields[i], enabled, i in validation) {
                    draft.option(i, it.filter(String::isNotEmpty))
                    onEdit()
                }
            }
            if (removable) IconButton(onClick = {
                focus.clearFocus()
                draft.removePollChoice(answers.take(visible), slot)
                count = visible - 1
                onEdit()
            }, enabled = enabled) {
                Icon(Icons.Outlined.RemoveCircleOutline, "Remove choice " + (slot + 1))
            }
        }
        validation[i]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
    }
    if (visible < answers.size) TextButton(onClick = { count = visible + 1 }, enabled = enabled) {
        Icon(Icons.Outlined.Add, null)
        Text("Add choice")
    }
}

/** Move only the repeated answer fields. Keep the server's control order and any hidden defaults intact. */
internal fun ForumDraft.removePollChoice(slots: List<Int>, position: Int) {
    if (slots.size <= 2 || position !in slots.indices || slots.any { form.fields[it].readOnly }) return
    val before = fields
    for (j in position until slots.size) {
        option(slots[j], slots.getOrNull(j + 1)?.let { before[it] }.orEmpty())
    }
}
