package org.headfi.app.ui.native

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.headfi.app.net.Submission
import org.headfi.app.net.UploadFile
import org.headfi.app.net.xenforo.SiteForm
import org.headfi.app.net.xenforo.SiteFormPage
import org.headfi.app.net.xenforo.SiteFormParser
import org.headfi.app.net.xenforo.SiteSubmit
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.components.SheetLink
import org.headfi.app.ui.theme.GlassPanel

@Composable
internal fun SiteFormScreen(page: FeatureScope) {
    val state = page.load { html, url -> SiteFormParser.page(html, url, page.url) }
    val ready = state as? Loadable.Ready
    val signature = XenForoUrls.pathOf(page.url).trimEnd('/') == "/account/signature"
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(bottom = LocalDockInset.current + 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        NativeHeader(if (signature) "Signature" else ready?.value?.title ?: "Head-Fi",
            onBack = if (page.canGoBack) page::back else null,
            onOpenBrowser = { page.website(page.url) })
        when (state) {
            is Loadable.Loading -> LoadingState("Loading form…", requestedUrl = page.url)
            is Loadable.Verification -> VerificationState({ page.website(page.url) }, page.url, page::refresh)
            is Loadable.Error -> ErrorState(state.message, page::refresh, { page.website(page.url) })
            is Loadable.Ready -> {
                state.refreshError?.let { RefreshErrorBanner(it, page::refresh) }
                val data = state.value
                data.notice?.let {
                    Text(it, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium)
                }
                when {
                    signature && data.form != null -> SignaturePanel(page, data.form)
                    data.form != null -> Box(Modifier.padding(horizontal = 16.dp)) {
                        SiteFormEditor(page, data.form, page.prefill, onSuccess = page::complete)
                    }
                    data.categories.isNotEmpty() -> CategoryLinks(page, data)
                    else -> GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        if (data.notice == null) {
                            Text("Head-Fi didn’t provide an editable form for this account.",
                                Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        }
                        SheetLink("View on Head-Fi", Icons.Outlined.Language) { page.website(page.url) }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryLinks(page: FeatureScope, data: SiteFormPage) {
    GlassPanel(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
        data.categories.forEach { category ->
            SheetLink(category.label, Icons.Outlined.FolderOpen) { page.form(category.value, page.prefill) }
        }
    }
}

@Composable
internal fun SiteFormEditor(
    page: FeatureScope,
    form: SiteForm,
    prefill: Map<String, String> = emptyMap(),
    reply: ReplyDraft? = null,
    onSuccess: (String?) -> Unit
) {
    // No draft or recipient names in saved instance state. A later step gets
    // a new editor and must be confirmed by the user independently.
    var next by remember(form.action, form.sourceUrl) { mutableStateOf<SiteFormPage?>(null) }
    val step = next
    if (step != null && step.form == null) {
        CategoryLinks(page, step)
        return
    }
    val active = step?.form ?: form
    val controls = remember(active) { active.fields.map { it.name to it.type } }
    key(active.sourceUrl, active.action, controls, step) {
        EditorBody(page, active, if (step == null) prefill else emptyMap(),
            if (step == null) reply else null, onSuccess, onNext = { next = it })
    }
}

@Composable
private fun EditorBody(
    page: FeatureScope,
    form: SiteForm,
    prefill: Map<String, String>,
    reply: ReplyDraft?,
    onSuccess: (String?) -> Unit,
    onNext: (SiteFormPage) -> Unit
) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var fields by remember { mutableStateOf(form.initial(prefill)) }
    val files = remember { mutableStateMapOf<Int, List<Uri>>() }
    val uploaded = remember { mutableStateMapOf<Uri, String>() }
    var selecting by remember { mutableIntStateOf(-1) }
    var validation by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var confirmation by remember { mutableStateOf<SiteSubmit?>(null) }
    val enabled = busy == null && form.unsupported == null

    fun change(index: Int, values: List<String>) {
        fields = fields.toMutableList().also { it[index] = values }
        validation = validation - index
        problem = null
    }

    if (reply != null) {
        val pending = busy != null || selecting >= 0 || confirmation != null
        val hasFiles = files.values.any { it.isNotEmpty() }
        val protect = form.protectReply(fields, hasFiles, pending)
        SideEffect { reply.hasContent = protect }
        val append = reply.pendingQuote
        LaunchedEffect(append) {
            if (append == null) return@LaunchedEffect
            val index = form.fields.indexOfFirst { it.isReplyBody }
            if (index >= 0) {
                val value = fields[index].firstOrNull().orEmpty()
                change(index, listOf(if (value.isBlank()) append else value.trimEnd() + "\n\n" + append))
                reply.hasContent = true
            }
            // Allow another swipe to quote the same message after editing it out.
            reply.pendingQuote = null
        }
    }
    fun selectedFiles(uris: List<Uri>) {
        val index = selecting
        selecting = -1
        val field = form.fields.getOrNull(index)
        if (field != null && uris.isNotEmpty()) {
            val selected = uris.filter { it.scheme == "content" }
            if (selected.isEmpty()) {
                problem = "Choose a file from the Android document picker."
            } else {
                files[index] = if (field.multiple) (files[index].orEmpty() + selected).distinct() else selected.take(1)
                validation = validation - index
                problem = null
            }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), ::selectedFiles)
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        selectedFiles(listOfNotNull(it))
    }

    fun submit(button: SiteSubmit) {
        if (busy != null || form.unsupported != null) return
        focus.clearFocus()
        validation = form.validate(fields, files.filterValues { it.isNotEmpty() }.keys)
        if (validation.isNotEmpty()) {
            problem = "Check " + validation.keys.joinToString(", ") { form.fields[it].label }
            return
        }
        if (!(button.post ?: form.post)) {
            onSuccess(form.query(fields, button))
            return
        }
        val entries = form.entries(fields, button)
        val selected = files.flatMap { (index, items) ->
            if (form.active(index, fields)) items.map { UploadFile(form.fields[index].name, it) } else emptyList()
        }
        problem = null
        busy = "Submitting…"
        scope.launch {
            try {
                // Upload only after the user presses the submit button. A rejected
                // form keeps successful uploads bound to the same attachment hash.
                val upload = form.uploadUrl
                if (upload != null) {
                    val headers = entries.filter { (name, _) ->
                        name in setOf("_xfToken", "attachment_hash", "hash", "type") || name.startsWith("context[")
                    }
                    for ((index, file) in selected.withIndex()) {
                        if (file.uri in uploaded) continue
                        busy = "Uploading ${index + 1} of ${selected.size}…"
                        val result = page.transport.upload(form.sourceUrl, upload, headers, file)
                        if (result is Submission.Accepted && result.attachmentId != null) {
                            uploaded[file.uri] = result.attachmentId
                        } else {
                            problem = (result as? Submission.Rejected)?.reason ?: "Head-Fi couldn't attach this file."
                            return@launch
                        }
                    }
                }
                busy = "Submitting…"
                val result = page.transport.submit(
                    form.sourceUrl, button.action ?: form.action, entries,
                    if (upload == null) selected else emptyList()
                )
                when (result) {
                    is Submission.Accepted -> onSuccess(result.redirect)
                    is Submission.Rejected -> problem = result.reason
                    is Submission.NextForm -> {
                        val step = withContext(Dispatchers.Default) {
                            SiteFormParser.page(result.html, result.url)
                        }
                        if (step.form != null || step.categories.isNotEmpty()) onNext(step)
                        else problem = step.notice ?: "Continue this step on Head-Fi."
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                problem = "Head-Fi didn’t confirm the change. Check the page before submitting again."
            } finally {
                busy = null
            }
        }
    }

    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            form.instructions?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (form.unsupported == null) {
                form.fields.forEachIndexed { i, field ->
                    if (field.hidden || !form.active(i, fields)) return@forEachIndexed
                    key(i, field.name) {
                        if (field.file) {
                            FileField(field, files[i].orEmpty(), uploaded.keys, enabled, onPick = {
                                selecting = i
                                runCatching {
                                    val types = field.accept.ifEmpty { listOf("*/*") }.toTypedArray()
                                    if (field.multiple) picker.launch(types) else single.launch(types)
                                }.onFailure {
                                    selecting = -1
                                    problem = "No document picker is available."
                                }
                            }, onRemove = { files[i] = files[i].orEmpty() - it })
                        } else {
                            FieldControl(field, fields[i], enabled, validation[i] != null) { change(i, it) }
                        }
                        validation[i]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.error) }
                    }
                }
            }
            (form.unsupported ?: problem)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error)
                OutlinedButton(onClick = { page.website(form.sourceUrl) }) { Text("View on Head-Fi") }
            }
            if (busy != null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Text(busy.orEmpty(), style = MaterialTheme.typography.labelLarge)
                }
            } else if (form.unsupported == null) {
                for (button in form.submitters) {
                    val destructive = form.destructive(button)
                    val onClick = {
                        if (destructive) confirmation = button else submit(button)
                    }
                    if (button == form.primary) {
                        Button(
                            onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            colors = if (destructive) ButtonDefaults.buttonColors(
                                containerColor = colors.error, contentColor = colors.onError
                            ) else ButtonDefaults.buttonColors()
                        ) { Text(button.label) }
                    } else OutlinedButton(onClick, Modifier.fillMaxWidth()) { Text(button.label) }
                }
            }
        }
    }
    confirmation?.let { button ->
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text(form.title) },
            text = { Text(form.instructions ?: "Confirm this change on Head-Fi.") },
            confirmButton = {
                TextButton(onClick = { confirmation = null; submit(button) }) {
                    Text(button.label, color = colors.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Cancel") } }
        )
    }
}
