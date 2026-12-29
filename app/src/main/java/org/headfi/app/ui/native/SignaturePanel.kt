package org.headfi.app.ui.native

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.headfi.app.net.Submission
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.oceanBackground

/** Keep the session fields and the original body together for the lifetime of the editor. */
internal class SignatureDraft(val form: SiteForm) {
    private val index = form.fields.indexOfFirst { !it.hidden && it.editor }
    private val field = form.fields[index]
    private val html = field.name.endsWith("_html")
    private val parsed = if (html) parseSignatureHtml(field.value) else null
    val original = parsed?.body ?: parseForumBody(field.value)
    val draft = RichDraft(null to original)
    val warning = form.unsupported?.takeUnless { html && it == SiteFormParser.EXISTING_HTML }
    val editable = warning == null && !form.csrf.isNullOrBlank() && parsed?.canEdit != false
    val hasImages = parsed?.hasImages == true
    val changed get() = original != draft.body
    val clearing get() = draft.body.text.isBlank()

    private fun values() = form.initial(emptyMap()).toMutableList().also {
        val value = when {
            clearing -> ""
            html -> draft.body.toForumHtml()
            else -> draft.body.toForumBbCode()
        }
        it[index] = listOf(value)
    }

    fun validation() = form.validate(values())[index]

    fun entries(): List<Pair<String, String>> {
        check(editable && changed && validation() == null)
        val data = values()
        return form.entries(data, form.primary).map {
            // The rich editor already escaped the user's text before applying formatting.
            if (html && it.first == field.name) field.name to data[index].single() else it
        }
    }
}

@Composable
internal fun SignaturePanel(page: FeatureScope, form: SiteForm) = key(form) {
    val signature = remember { SignatureDraft(form) }
    var editing by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    GlassPanel(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        Column(Modifier.padding(18.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Draw, null, tint = colors.primary)
                Text("Current signature", style = MaterialTheme.typography.titleMedium)
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f))
            if (signature.original.text.isNotBlank()) {
                SelectionContainer {
                    Text(signature.original.annotated(colors.primary, page::open), style = MaterialTheme.typography.bodyLarge)
                }
            } else if (signature.editable) {
                Text("Add a signature to show below your forum posts.", color = colors.onSurfaceVariant)
            }
            if (!signature.editable) {
                Text(signature.warning ?: if (signature.hasImages) "Open Head-Fi to see and edit the full signature, including images."
                    else "Open Head-Fi to edit this signature and keep its custom formatting.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Button(
                onClick = { if (signature.editable) editing = true else page.website(page.url) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(if (signature.editable) Icons.Outlined.Edit else Icons.Outlined.Language, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (signature.editable) "Edit signature" else "Edit on Head-Fi")
            }
        }
    }
    if (editing) SignatureEditor(page, form) { editing = false }
}

@Composable
private fun SignatureEditor(page: FeatureScope, form: SiteForm, dismiss: () -> Unit) {
    val sign = remember { SignatureDraft(form) }
    val draft = sign.draft
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var link by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var discard by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val enabled = !busy && !uncertain
    val validation = remember(draft.body) { sign.validation() }
    fun close() {
        if (!busy) {
            if (sign.changed) discard = true else dismiss()
        }
    }
    fun save() {
        if (busy || uncertain || !sign.changed || validation != null) return
        busy = true
        problem = null
        scope.launch {
            try {
                when (val result = page.transport.submit(form.sourceUrl, form.primary.action ?: form.action, sign.entries())) {
                    is Submission.Accepted -> {
                        dismiss()
                        page.refresh()
                    }
                    is Submission.Rejected -> {
                        uncertain = result.uncertain
                        problem = result.reason
                    }
                    is Submission.NextForm -> uncertain = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                uncertain = true
            } finally {
                busy = false
            }
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.imePadding().padding(12.dp).widthIn(max = 520.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.oceanBackground().verticalScroll(rememberScrollState()).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Edit signature", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton({ draft.undo(); problem = null }, enabled = enabled && draft.canUndo) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, "Undo")
                    }
                    IconButton({ draft.redo(); problem = null }, enabled = enabled && draft.canRedo) {
                        Icon(Icons.AutoMirrored.Outlined.Redo, "Redo")
                    }
                }
                GlassPanel(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        RichFormatButtons(draft, enabled, { focus.requestFocus() }, { problem = null }) { link = true }
                    }
                }
                val color = MaterialTheme.colorScheme.primary
                val styled = remember(draft.body, color) { draft.body.annotated(color) }
                OutlinedTextField(draft.input, { draft.update(it); problem = null },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    readOnly = !enabled, isError = validation != null, minLines = 3, maxLines = 7,
                    label = { Text("Signature") },
                    visualTransformation = VisualTransformation {
                        TransformedText(if (styled.text == it.text) styled else it, OffsetMapping.Identity)
                    })
                val error = validation ?: problem ?: if (uncertain) "Check your signature on Head-Fi before trying again." else null
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    TextButton(onClick = ::close, enabled = !busy) { Text("Cancel") }
                    Button(onClick = { if (sign.clearing) clear = true else save() },
                        enabled = enabled && sign.changed && validation == null) {
                        Text(if (busy) "Saving…" else "Save changes")
                    }
                }
            }
        }
    }
    if (link) LinkPanel(draft, { link = false }) { link = false; problem = null; focus.requestFocus() }
    if (discard || clear) {
        fun reset() { discard = false; clear = false }
        AlertDialog(onDismissRequest = ::reset,
            title = { Text(if (clear) "Remove your signature?" else "Discard signature changes?") },
            confirmButton = {
                TextButton({ if (clear) save() else dismiss(); reset() }) {
                    Text(if (clear) "Remove signature" else "Discard")
                }
            }, dismissButton = { TextButton(::reset) { Text("Keep editing") } })
    }
}
