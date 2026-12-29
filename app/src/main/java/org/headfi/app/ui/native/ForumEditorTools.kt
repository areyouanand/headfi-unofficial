package org.headfi.app.ui.native

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.headfi.app.net.xenforo.TextSpan.Kind
import org.headfi.app.net.xenforo.forumLink
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass

private enum class EditorPanel { LINK, EMOJI, MENTION, OPTIONS }

@Composable
private fun EditorTool(icon: ImageVector, label: String, enabled: Boolean, active: Boolean = false, click: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    IconButton(
        onClick = click, enabled = enabled,
        modifier = Modifier.semantics { selected = active },
        colors = IconButtonDefaults.iconButtonColors(
            contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant
        )
    ) {
        Box(Modifier.size(38.dp).then(
            if (active) Modifier.background(colors.primary, CircleShape) else Modifier
        ), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun RichFormatButtons(
    draft: RichDraft, enabled: Boolean, focus: () -> Unit, onEdit: () -> Unit, onLink: () -> Unit
) {
    val styles = draft.styles
    @Composable fun format(kind: Kind, label: String, icon: ImageVector) {
        EditorTool(icon, label, enabled, kind in styles) {
            draft.toggle(kind)
            focus()
            onEdit()
        }
    }
    format(Kind.BOLD, "Bold", Icons.Outlined.FormatBold)
    format(Kind.ITALIC, "Italic", Icons.Outlined.FormatItalic)
    format(Kind.UNDERLINE, "Underline", Icons.Outlined.FormatUnderlined)
    format(Kind.STRIKETHROUGH, "Strikethrough", Icons.Outlined.FormatStrikethrough)
    EditorTool(Icons.Outlined.Link, "Insert link", enabled, Kind.LINK in styles, onLink)
    format(Kind.CODE, "Inline code", Icons.Outlined.Code)
    val selection = draft.input.selection
    val hasFormatting = styles.isNotEmpty() || !selection.collapsed && draft.body.spans.any {
        it.start < selection.max && it.end > selection.min
    }
    EditorTool(Icons.Outlined.FormatClear, "Clear formatting", enabled && hasFormatting) {
        draft.clear()
        focus()
        onEdit()
    }
}

@Composable
internal fun ForumEditorTools(
    draft: ForumDraft, attachments: ForumAttachments, participants: List<String>,
    options: List<Int>, validation: Map<Int, String>, enabled: Boolean, compact: Boolean,
    focus: () -> Unit, onEdit: () -> Unit
) {
    var panel by remember { mutableStateOf<EditorPanel?>(null) }
    val close = { panel = null }
    @Composable fun extras() {
        if (!compact && attachments.supported) EditorTool(Icons.Outlined.AttachFile, "Attach files", enabled && attachments.canPick) {
            attachments.pick()
        }
        EditorTool(Icons.Outlined.SentimentSatisfiedAlt, "Insert emoji", enabled) { panel = EditorPanel.EMOJI }
        EditorTool(Icons.Outlined.AlternateEmail, "Mention a member", enabled) { panel = EditorPanel.MENTION }
        EditorTool(Icons.AutoMirrored.Outlined.Undo, "Undo", enabled && draft.canUndo) {
            draft.undo()
            onEdit()
        }
        EditorTool(Icons.AutoMirrored.Outlined.Redo, "Redo", enabled && draft.canRedo) {
            draft.redo()
            onEdit()
        }
        if (options.isNotEmpty()) EditorTool(Icons.Outlined.Tune, "Reply options", enabled,
            options.any { it in validation }) { panel = EditorPanel.OPTIONS }
    }
    Column(Modifier.fillMaxWidth().glass(28.dp, elevated = true).animateContentSize(tween(155)).padding(4.dp)) {
        val tools = rememberScrollState()
        LaunchedEffect(compact) { tools.scrollTo(0) }
        val shade = MaterialTheme.colorScheme.primary.copy(alpha = .35f)
        Row(Modifier.fillMaxWidth().horizontalScroll(tools),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            if (compact && attachments.supported) {
                EditorTool(Icons.Outlined.AttachFile, "Attach files", enabled && attachments.canPick) { attachments.pick() }
                VerticalDivider(Modifier.height(22.dp), color = shade)
            }
            RichFormatButtons(draft, enabled, focus, onEdit) { panel = EditorPanel.LINK }
            if (compact) {
                VerticalDivider(Modifier.height(22.dp), color = shade)
                extras()
            }
        }
        if (!compact) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(.55f))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.SpaceEvenly) { extras() }
        }
    }

    val insert = {
        close()
        onEdit()
        focus()
    }
    when (panel) {
        EditorPanel.LINK -> LinkPanel(draft, close, insert)
        EditorPanel.EMOJI -> EmojiPanel(close) { draft.insert(it); insert() }
        EditorPanel.MENTION -> MentionPanel(participants, close) { draft.mention(it); insert() }
        EditorPanel.OPTIONS -> AppSheet("Reply options", close) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    for (i in options) if (draft.form.active(i, draft.fields)) {
                        FieldControl(draft.form.fields[i], draft.fields[i], enabled, i in validation) {
                            draft.option(i, it)
                            onEdit()
                        }
                        validation[i]?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
        null -> Unit
    }
}

@Composable
internal fun LinkPanel(draft: RichDraft, close: () -> Unit, inserted: () -> Unit) {
    val link = remember {
        val range = draft.input.selection
        draft.body.spans.firstOrNull {
            it.kind == Kind.LINK && range.min >= it.start && range.max <= it.end
        }
    }
    val selected = draft.selectedText
    var label by remember { mutableStateOf(selected.ifEmpty {
        link?.let { draft.body.text.substring(it.start, it.end) }.orEmpty()
    }) }
    var url by remember { mutableStateOf(link?.url ?: forumLink(selected).orEmpty()) }
    fun selectLink() {
        if (link != null && draft.input.selection.collapsed) {
            draft.update(draft.input.copy(selection = androidx.compose.ui.text.TextRange(link.start, link.end)))
        }
    }
    AppSheet(if (link == null) "Insert link" else "Edit link", close) {
        val target = forumLink(url)
        OutlinedTextField(
            url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Web address") },
            placeholder = { Text("https://") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            isError = url.isNotBlank() && target == null
        )
        OutlinedTextField(label, { label = it }, Modifier.fillMaxWidth(),
            label = { Text("Display text") }, singleLine = true)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (link != null) OutlinedButton(onClick = {
                selectLink()
                draft.toggle(Kind.LINK)
                inserted()
            }) { Text("Unlink") }
            Button(onClick = {
                if (target != null) {
                    selectLink()
                    draft.insert(label.ifBlank { target }, target)
                    inserted()
                }
            }, enabled = target != null, modifier = Modifier.weight(1f)) {
                Text(if (link == null) "Insert link" else "Update link")
            }
        }
    }
}

@Composable
private fun EmojiPanel(close: () -> Unit, choose: (String) -> Unit) {
    AppSheet("Emoji", close) {
        val faces = remember {
            "🎧 🎶 🎵 🔊 🎸 🎤 🎹 🎷 🥁 💿 📀 🔌 😀 😊 😎 😂 🤣 🤔 😉 😍 😅 🥹 😢 🥳 👍 👎 👏 🤝 🙏 🤘 ❤️ 🔥 ✨ 💯 ✅ 👀".split(" ")
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(8.dp)) {
                val count = (maxWidth / 48.dp).toInt().coerceIn(1, 8)
                Column {
                    faces.chunked(count).forEach { row ->
                        Row {
                            row.forEach { face ->
                                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(CircleShape)
                                    .clickable { choose(face) }, contentAlignment = Alignment.Center) {
                                    Text(face, fontSize = 23.sp)
                                }
                            }
                            repeat(count - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MentionPanel(names: List<String>, close: () -> Unit, choose: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val name = query.trim().trimStart('@')
    val matches = names.filter { it.contains(name, ignoreCase = true) }.take(12)
    AppSheet("Mention a member", close) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Username") }, leadingIcon = { Icon(Icons.Outlined.AlternateEmail, null) })
        if (name.isNotBlank() && name.none { it in "[]\r\n" }) Button(
            { choose(name) }, Modifier.fillMaxWidth()
        ) { Text("Insert @$name", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (matches.isNotEmpty()) {
            Text("In this thread", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            GlassPanel(Modifier.fillMaxWidth()) {
                matches.forEach { member ->
                    Row(Modifier.fillMaxWidth().clickable { choose(member) }.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(null, member, 34.dp)
                        Text(member, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
