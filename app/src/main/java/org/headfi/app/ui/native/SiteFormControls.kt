package org.headfi.app.ui.native

import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.headfi.app.net.xenforo.SiteField

private val SiteField.caption get() = label + if (required) " *" else ""

@Composable
internal fun FieldControl(
    field: SiteField,
    current: List<String>,
    enabled: Boolean,
    invalid: Boolean,
    onChange: (List<String>) -> Unit
) {
    val editable = enabled && !field.readOnly
    when {
        field.toggle -> {
            val checked = current.isNotEmpty()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                    .toggleable(checked, editable, Role.Checkbox) {
                        onChange(if (it) listOf(field.choices.first().value) else emptyList())
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Checkbox(checked, onCheckedChange = null, enabled = editable)
                Text(field.caption, style = MaterialTheme.typography.bodyMedium)
            }
        }
        field.type in setOf("select", "radio") -> Options(field, current, editable, onChange)
        else -> {
            val text = current.firstOrNull().orEmpty()
            var edit by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
            // An external quote append should move the cursor to its end, while
            // ordinary input must retain selection and keyboard composition.
            if (text != edit.text) {
                SideEffect { edit = TextFieldValue(text, TextRange(text.length)) }
            }
            fun update(next: TextFieldValue) {
                edit = next
                onChange(listOf(next.text))
            }
            val multiline = field.type == "textarea"
            Column(Modifier.fillMaxWidth()) {
                if (field.editor && !field.readOnly) FormatBar(edit, editable, !field.name.endsWith("_html"), ::update)
                OutlinedTextField(
                    value = edit,
                    onValueChange = ::update,
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    label = { Text(field.caption, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    readOnly = field.readOnly, enabled = enabled, isError = invalid,
                    minLines = if (multiline) 4 else 1,
                    maxLines = if (multiline) 12 else 1,
                    singleLine = !multiline,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = when (field.type) {
                            "number", "range" -> KeyboardType.Decimal
                            "email" -> KeyboardType.Email
                            "tel" -> KeyboardType.Phone
                            "url" -> KeyboardType.Uri
                            else -> KeyboardType.Text
                        }
                    )
                )
                field.limit?.let {
                    Text("${edit.text.length}/$it", Modifier.align(Alignment.End),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    field.hint?.let {
        Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun FormatBar(text: TextFieldValue, enabled: Boolean, showLink: Boolean, update: (TextFieldValue) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
        @Composable
        fun tool(icon: ImageVector, title: String, tag: String) {
            IconButton(onClick = {
                val first = text.selection.min
                val last = text.selection.max
                val selected = text.text.substring(first, last)
                val start = first + tag.length + 2
                update(TextFieldValue(
                    text.text.replaceRange(first, last, "[$tag]$selected[/$tag]"),
                    TextRange(start, start + selected.length)
                ))
            }, enabled = enabled) {
                Icon(icon, title, Modifier.size(21.dp), tint = colors.primary)
            }
        }
        tool(Icons.Outlined.FormatBold, "Bold", "B")
        tool(Icons.Outlined.FormatItalic, "Italic", "I")
        tool(Icons.Outlined.FormatUnderlined, "Underline", "U")
        if (showLink) tool(Icons.Outlined.Link, "Link", "URL")
        tool(Icons.Outlined.FormatQuote, "Quote", "QUOTE")
    }
}

@Composable
private fun Options(field: SiteField, values: List<String>, enabled: Boolean, onChange: (List<String>) -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val colors = MaterialTheme.colorScheme
    val rows = field.choices
    @Composable
    fun options() {
        rows.filter { it.label.contains(search.trim(), ignoreCase = true) }.forEach { option ->
            val checked = option.value in values
            val select = if (field.multiple) {
                Modifier.toggleable(checked, enabled, Role.Checkbox) {
                    onChange(if (it) values + option.value else values - option.value)
                }
            } else {
                Modifier.selectable(checked, enabled, Role.RadioButton) {
                    onChange(listOf(option.value))
                    dialog = false
                    search = ""
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small).then(select),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (field.multiple) Checkbox(checked, onCheckedChange = null, enabled = enabled)
                else RadioButton(checked, onClick = null, enabled = enabled)
                Text(option.label.ifBlank { "None" }, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (field.type == "radio" && rows.size <= 5) {
        Column {
            Text(field.caption, style = MaterialTheme.typography.titleSmall)
            options()
        }
    } else {
        OutlinedCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = { dialog = true },
            enabled = enabled
        ) {
            Row(
                Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(field.caption, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                    Text(rows.filter { it.value in values }.joinToString(", ") { it.label }.ifBlank { "Choose" },
                        style = MaterialTheme.typography.bodyLarge)
                }
                Icon(Icons.Outlined.UnfoldMore, "Choose ${field.label}")
            }
        }
    }
    if (dialog) {
        val close = { dialog = false; search = "" }
        AlertDialog(
            onDismissRequest = close, title = { Text(field.caption) },
            text = {
                Column {
                    if (rows.size > 12) OutlinedTextField(search, { search = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Find an option") })
                    Column(Modifier.verticalScroll(rememberScrollState())) { options() }
                }
            },
            confirmButton = { TextButton(close) { Text("Done") } }
        )
    }
}

@Composable
internal fun FileField(
    field: SiteField, files: List<Uri>, uploaded: Set<Uri>, enabled: Boolean,
    onPick: () -> Unit, onRemove: (Uri) -> Unit
) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    OutlinedButton(onClick = onPick, enabled = enabled && (field.multiple || files.none { it in uploaded }),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Outlined.AttachFile, null)
        Spacer(Modifier.width(6.dp))
        Text(if (field.label == "Attachments") "Attach photos or files" else field.caption)
    }
    files.forEachIndexed { index, uri ->
        val metadata by produceState("Attachment ${index + 1}" to false, uri) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                    (name ?: "Attachment ${index + 1}") to (resolver.getType(uri)?.startsWith("image/") == true)
                }.getOrNull()
            }?.let { value = it }
        }
        val (name, image) = metadata
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (image) {
                val preview = remember(context, uri) {
                    ImageRequest.Builder(context)
                        .data(uri)
                        .memoryCachePolicy(CachePolicy.DISABLED)
                        .diskCachePolicy(CachePolicy.DISABLED)
                        .networkCachePolicy(CachePolicy.DISABLED)
                        .build()
                }
                AsyncImage(preview, null, Modifier.size(56.dp).clip(MaterialTheme.shapes.small),
                    contentScale = ContentScale.Crop)
            } else Icon(Icons.Outlined.AttachFile, null, tint = MaterialTheme.colorScheme.primary)
            Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (uri in uploaded) {
                Icon(Icons.Outlined.CheckCircle, "Uploaded", tint = MaterialTheme.colorScheme.primary)
            } else IconButton(onClick = { onRemove(uri) }, enabled = enabled) {
                Icon(Icons.Outlined.Close, "Remove $name")
            }
        }
    }
    if (files.isNotEmpty()) {
        Text(if (files.any { it in uploaded }) "Checked files are already attached to this draft."
            else "Files upload when you submit this form.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
