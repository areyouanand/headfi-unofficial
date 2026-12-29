package org.headfi.app.ui.native

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.headfi.app.data.ContentRepository
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.SiteTransport
import org.headfi.app.net.Submission
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass

@Composable
internal fun ForumReplyScreen(
    destination: NativeDestination.ForumReply,
    repository: ContentRepository,
    session: UserSessionState,
    loadImages: Boolean,
    onCancel: () -> Unit,
    onWebsite: (String) -> Unit,
    onPosted: (String?) -> Unit
) = key(destination) {
    var reload by remember { mutableIntStateOf(0) }
    val url = destination.url
    val mode = remember(url) { WritingMode.forUrl(url) }
    val store = LocalForumWriting.current?.store
    val loaded = store?.ready?.collectAsState()?.value ?: true
    val loading = rememberContent(url, reload) {
        repository.livePage(url) { html, final ->
            if (mode == WritingMode.REPLY) ForumReplyParser.parse(html, final, url)
            else ForumWriteParser.parse(html, final, url)
        }
    }
    val form = (loading as? Loadable.Ready)?.value
    if (form != null && form.unsupported == null && loaded) {
        ReplyEditor(destination, form, repository, session, loadImages, onCancel, onPosted,
            onUnconfirmed = repository::invalidateAll)
    } else {
        BackHandler(onBack = onCancel)
        val site = if (mode != WritingMode.REPLY || XenForoUrls.pathOf(url).trimEnd('/').endsWith("/reply")) url
            else XenForoUrls.replyUrl(url)
        val openSite = { onWebsite(site) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ReplyHeader(destination.title, false, onCancel, false, null, mode = mode)
            when {
                loading is Loadable.Loading || !loaded -> LoadingState("Opening editor…", requestedUrl = site)
                loading is Loadable.Verification -> VerificationState(openSite, site, { reload++ })
                else -> GlassPanel(Modifier.fillMaxWidth().padding(16.dp)) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(mode.heading + " unavailable", style = MaterialTheme.typography.titleLarge)
                        Text(form?.unsupported ?: (loading as? Loadable.Error)?.message
                            ?: "Sign in and check whether Head-Fi allows you to post here.")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { reload++ }) { Text("Retry") }
                            Button(onClick = openSite) { Text("Open Head-Fi") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyHeader(
    title: String, preview: Boolean, close: () -> Unit,
    busy: Boolean, post: (() -> Unit)?, canPost: Boolean = false, mode: WritingMode,
    minimize: (() -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        IconButton(close, enabled = !busy, modifier = Modifier.glass(26.dp)) {
            Icon(Icons.Outlined.Close, if (mode == WritingMode.REPLY) "Close reply" else "Close editor")
        }
        Column(Modifier.weight(1f)) {
            Text(if (preview) "Preview" else mode.heading, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(title.ifBlank { "Forum thread" }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (minimize != null) FilledTonalIconButton(onClick = minimize, enabled = !busy) {
            Icon(Icons.Outlined.KeyboardArrowDown, "Minimize and save draft")
        }
        if (post != null) Button(
            post, enabled = canPost, contentPadding = PaddingValues(horizontal = 18.dp),
            modifier = Modifier.heightIn(min = 46.dp)
        ) {
            Text(if (mode == WritingMode.EDIT) "Save" else "Post", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(7.dp))
            Icon(if (mode == WritingMode.EDIT) Icons.Outlined.Check else Icons.AutoMirrored.Outlined.Send,
                null, Modifier.size(18.dp))
        }
    }
}

@Composable
private fun ReplyEditor(
    destination: NativeDestination.ForumReply, form: SiteForm, repository: ContentRepository,
    session: UserSessionState, loadImages: Boolean,
    cancel: () -> Unit, posted: (String?) -> Unit, onUnconfirmed: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val editorFocus = remember { FocusRequester() }
    val transport = remember { SiteTransport(context.applicationContext) }
    val editor = rememberForumEditor(destination, form, repository)
    val draft = editor.draft
    val mode = editor.mode
    val subtitle = destination.title.ifBlank {
        when (mode) {
            WritingMode.EDIT -> "Post #" + XenForoUrls.postId(destination.url)
            WritingMode.THREAD -> "Forum #" + XenForoUrls.forumId(destination.url)
            WritingMode.REPLY -> form.title
        }
    }
    val attachments = editor.attachments
    val diskFailure = editor.writing?.store?.writeFailed?.collectAsState()?.value == true
    val options = remember(form) {
        form.fields.indices.filter { it != draft.editor && !form.fields[it].hidden && !form.fields[it].file }
    }
    var preview by remember { mutableStateOf(false) }
    var detailsFocused by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }
    var validation by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var problem by remember { mutableStateOf<String?>(null) }
    val uncertain = editor.uncertain
    val pending = busy != null || attachments.picking || editor.initializing
    val canEdit = !pending && !uncertain
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    fun edit() {
        validation = emptyMap()
        problem = null
        editor.warning = null
    }
    fun minimize() {
        if (pending) return
        focus.clearFocus()
        if (editor.minimize()) cancel()
        else problem = "Couldn’t save the draft. Keep the editor open and try again."
    }
    fun close() {
        if (busy != null || attachments.picking) return
        focus.clearFocus()
        when {
            editor.initializing -> cancel()
            preview -> preview = false
            editor.hasWork -> discard = true
            else -> cancel()
        }
    }
    fun togglePreview() {
        focus.clearFocus()
        preview = !preview
    }
    BackHandler(enabled = !discard, onBack = ::close)

    fun post() {
        if (busy != null || !editor.canSubmit || attachments.picking) return
        focus.clearFocus()
        validation = draft.validate(attachments.fileFields)
        if (validation.isNotEmpty()) {
            preview = false
            problem = validation[draft.editor] ?: options.firstNotNullOfOrNull { validation[it] }
                ?: "Check your attachments."
            return
        }
        val entries = draft.entries()
        problem = null
        busy = if (mode == WritingMode.EDIT) "Saving changes…" else "Preparing post…"
        editor.beginSubmit()
        scope.launch {
            val result = try {
                attachments.submit(transport, entries) { busy = it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Submission.Rejected("Head-Fi didn’t confirm this submission.", uncertain = true)
            }
            when (result) {
                is Submission.Accepted -> {
                    editor.remove()
                    Toast.makeText(context, when (mode) {
                        WritingMode.EDIT -> "Changes saved"
                        WritingMode.THREAD -> "Thread posted"
                        WritingMode.REPLY -> "Reply posted"
                    }, Toast.LENGTH_SHORT).show()
                    posted(result.redirect)
                }
                is Submission.Rejected -> {
                    editor.rejected(result.uncertain)
                    if (result.uncertain) onUnconfirmed()
                    problem = result.reason
                    busy = null
                }
                is Submission.NextForm -> {
                    editor.rejected(true)
                    onUnconfirmed()
                    problem = "Head-Fi requested an additional step. Check the thread before posting again."
                    busy = null
                }
            }
        }
    }

    // Enter once per document. The live form and keyboard stay mounted during edits.
    val entrance = remember(draft) { Animatable(0f) }
    LaunchedEffect(entrance) { entrance.animateTo(1f, tween(220, easing = LinearOutSlowInEasing)) }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
        translationY = (1f - entrance.value) * 26.dp.toPx()
        alpha = entrance.value
    }) {
        val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val compact = maxHeight < 410.dp || imeVisible && maxHeight < 510.dp
        // Some landscape keyboards leave less than 100 dp. Keep the same focused
        // field mounted, with one way to dismiss the keyboard and restore the tools.
        val typingOnly = maxHeight < (if (mode == WritingMode.REPLY) 195.dp else 244.dp) && !preview && canEdit
        val name = session.username.ifBlank { "You" }
        Column(Modifier.fillMaxSize().padding(bottom = if (compact) 3.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)) {
            if (!typingOnly) ReplyHeader(subtitle, preview, ::close, pending,
                ::post, canEdit && editor.canSubmit, mode, if (editor.canMinimize && !diskFailure) ::minimize else null)
            // Keep the selected field in composition as a landscape IME opens.
            if (mode != WritingMode.REPLY && (!typingOnly || detailsFocused)) {
                ForumDetails(draft, options, validation, canEdit, compact, preview, ::edit) { detailsFocused = it }
            }
            GlassPanel(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), radius = 24.dp) {
                if (!compact) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Avatar(session.avatarUrl.takeIf { loadImages }, name, 34.dp)
                        Column(Modifier.weight(1f)) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            if (editor.canMinimize && !diskFailure) Text("Autosave on", color = colors.primary,
                                style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = ::togglePreview, enabled = busy == null) {
                            Icon(if (preview) Icons.Outlined.Edit else Icons.Outlined.Visibility, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (preview) "Edit" else "Preview")
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant.copy(.5f))
                }
                ReplyDocument(
                    draft, attachments, mode, editorFocus, preview, canEdit, compact, typingOnly,
                    onEdit = ::edit, modifier = Modifier.weight(1f).fillMaxWidth()
                )
                if (!typingOnly && !preview && (attachments.hasFiles || attachments.problem != null)) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                        ForumAttachmentStrip(attachments, canEdit, draft, ::edit)
                    }
                }
            }
            val status = busy ?: problem ?: when {
                editor.initializing -> "Preparing editor…"
                diskFailure -> "Unable to save drafts on this device."
                else -> editor.warning
            }
            if (status != null && !typingOnly) {
                Surface(color = if (problem != null || uncertain || diskFailure) colors.errorContainer else colors.secondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth(), shape = MaterialTheme.shapes.large) {
                    Column(Modifier.heightIn(max = if (compact) 84.dp else 160.dp)
                        .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                        if (busy != null || editor.initializing) {
                            val bar = Modifier.fillMaxWidth().padding(top = 8.dp)
                            val progress = attachments.progress
                            if (progress == null) LinearProgressIndicator(bar)
                            else LinearProgressIndicator(progress = { progress }, modifier = bar)
                        }
                        if (uncertain) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(draft.asBbCode()))
                                cancel()
                            }) { Text("Copy text and go back") }
                        }
                    }
                }
            }
            if (!typingOnly && (canEdit || attachments.picking)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (compact) FilledTonalIconButton(onClick = ::togglePreview) {
                        Icon(if (preview) Icons.Outlined.Edit else Icons.Outlined.Visibility,
                            if (preview) "Edit" else "Preview")
                    }
                    if (!preview) Box(Modifier.weight(1f)) {
                        ForumEditorTools(draft, attachments, destination.participants,
                            if (mode == WritingMode.REPLY) options else emptyList(), validation, canEdit, compact || imeVisible,
                            focus = { editorFocus.requestFocus(); keyboard?.show() }, onEdit = ::edit)
                    } else if (!compact) {
                        Text("Only you can see this preview.", Modifier.padding(start = 6.dp, bottom = 4.dp),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (discard) AlertDialog(
        onDismissRequest = { discard = false },
        title = { Text(if (editor.canMinimize) "Keep this draft?" else "Discard changes?") },
        text = { Text(when {
            uncertain -> "Check Head-Fi before posting again. Discarding removes your local copy."
            editor.canMinimize -> "Resume from Profile → Forum drafts on this device."
            else -> "Your changes and selected attachments will be lost."
        }) },
        confirmButton = {
            if (editor.canMinimize && !diskFailure) Button({ discard = false; minimize() }) { Text("Save draft") }
            else TextButton(onClick = { discard = false }) { Text("Keep writing") }
        },
        dismissButton = { TextButton(onClick = { discard = false; editor.remove(); cancel() }) {
            Text("Discard", color = colors.error)
        } }
    )
}

@Composable
private fun ReplyDocument(
    draft: ForumDraft, attachments: ForumAttachments, mode: WritingMode, focus: FocusRequester,
    preview: Boolean, enabled: Boolean, compact: Boolean, typingOnly: Boolean,
    onEdit: () -> Unit, modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val body = draft.body
    val styled = remember(body, colors.primary) { body.annotated(colors.primary) }
    val editing = remember(styled, attachments.files, colors.primary) { attachments.annotate(styled, colors.primary) }
    val style = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, lineHeight = 25.sp)
    val focusManager = LocalFocusManager.current
    BoxWithConstraints(modifier) {
        val reading = preview || !enabled
        val showLimit = draft.limit != null && !typingOnly && !reading
        val bodyHeight = maxHeight
        key(preview) {
            // Keep the editor bounded so BasicTextField owns scrolling and follows
            // its caret. The read-only preview scrolls as one continuous document.
            val scroll = if (reading) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Column(Modifier.fillMaxSize().padding(end = if (typingOnly) 44.dp else 0.dp,
                bottom = if (showLimit) 24.dp else 0.dp)
                .then(scroll)
                .padding(horizontal = 16.dp, vertical = if (compact) 6.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!typingOnly && draft.quotes.isNotEmpty()) {
                    val quoteBounds = if (reading) Modifier else Modifier.heightIn(max = bodyHeight * .48f)
                        .verticalScroll(rememberScrollState())
                    Column(quoteBounds, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        draft.quotes.forEachIndexed { index, quote ->
                            SourceQuote(quote, preview, enabled, compact || bodyHeight < 240.dp,
                                moveUp = if (index == 0) null else ({ draft.moveQuote(index, index - 1); onEdit() })) {
                                draft.removeQuote(index)
                                onEdit()
                            }
                        }
                    }
                }
                if (reading) {
                    ForumAttachmentPreview(attachments, styled, style)
                } else {
                    BasicTextField(
                        value = draft.input,
                        onValueChange = { draft.update(it); onEdit() },
                        modifier = Modifier.weight(1f).fillMaxWidth()
                            .focusRequester(focus).semantics {
                                contentDescription = if (mode == WritingMode.REPLY) "Reply text" else "Post text"
                            },
                        textStyle = style,
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        visualTransformation = VisualTransformation {
                            TransformedText(if (it.text == styled.text) editing else it, OffsetMapping.Identity)
                        },
                        decorationBox = { text ->
                            Box {
                                if (body.text.isEmpty()) Text(if (mode == WritingMode.REPLY) "Write your reply…" else "Write your post…", style = style,
                                    color = colors.onSurfaceVariant.copy(alpha = .82f))
                                text()
                            }
                        }
                    )
                }
            }
        }
        if (typingOnly) IconButton({ focusManager.clearFocus() }, Modifier.align(Alignment.CenterEnd)) {
            Icon(Icons.Outlined.KeyboardHide, "Hide keyboard")
        }
        if (showLimit) draft.limit?.let {
            Text(body.text.length.toString() + " / " + it, Modifier.align(Alignment.BottomEnd).padding(10.dp),
                color = if (body.text.length > it) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SourceQuote(quote: ForumQuote, preview: Boolean, enabled: Boolean, compact: Boolean,
    moveUp: (() -> Unit)?, remove: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(quote) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
        .background(colors.primaryContainer.copy(alpha = .6f)).clickable { expanded = !expanded }
        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 10.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.FormatQuote, null, Modifier.size(20.dp), tint = colors.primary)
                Text(quote.author, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall, color = colors.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (quote.attachments > 0) {
                    Icon(Icons.Outlined.AttachFile, "Attachments", Modifier.size(16.dp), tint = colors.primary)
                    Text(quote.attachments.toString(), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
            Text(remember(quote, colors.primary) { quote.content.annotated(colors.primary) },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded || preview) Int.MAX_VALUE else if (compact) 1 else 3, overflow = TextOverflow.Ellipsis)
        }
        if (!preview && enabled && moveUp != null) IconButton(moveUp) {
            Icon(Icons.Outlined.ArrowUpward, "Move quote up", Modifier.size(19.dp))
        }
        if (!preview && enabled) IconButton(remove) {
            Icon(Icons.Outlined.Close, "Remove quote", Modifier.size(19.dp))
        }
    }
}
