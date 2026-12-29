package org.headfi.app.ui.native

import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.ContentResult
import org.headfi.app.data.SavedForumDraft
import org.headfi.app.net.xenforo.ForumReplyParser
import org.headfi.app.net.xenforo.SiteForm

private const val RESTORED = "Draft restored"

/** A restored document always sits on a freshly fetched form. Never retain form tokens after leaving. */
internal class ForumEditorSession(
    val destination: NativeDestination.ForumReply,
    val form: SiteForm,
    val writing: ForumWriting?,
    val attachments: ForumAttachments
) {
    val mode = WritingMode.forUrl(destination.url)
    val id = forumDraftKey(destination.url)
    private val store = writing?.store
    private val saved = store?.drafts?.value?.firstOrNull { it.id == id }
    val draft = ForumDraft(form, saved?.body).apply {
        if (saved != null) {
            restoreOptions(saved.options)
            if (!saved.uncertain && destination.url.toHttpUrlOrNull()?.queryParameter("quote") != null) {
                addQuote(form.fields[editor].value)
            }
        }
    }
    val controls = form.draftControls()
    var initializing by mutableStateOf(true)
    var uncertain by mutableStateOf(saved?.uncertain == true)
    var warning by mutableStateOf<String?>(null)
    private var finished = false
    private var inFlight = false
    private var hadLocal = saved != null
    private val changed get() = draft.hasChanges || attachments.hasFiles
    val hasWork get() = uncertain || attachments.hasFiles ||
        if (mode == WritingMode.REPLY) draft.hasDraft else draft.hasChanges
    val canMinimize get() = !initializing && store != null && id != null && hasWork &&
        attachments.files.all { it.persisted } && !attachments.hasUploads && !uncertain
    val canSubmit get() = !initializing && !uncertain && draft.body.text.isNotBlank() &&
        (mode != WritingMode.EDIT || changed)

    suspend fun prepare(context: android.content.Context, repository: ContentRepository) {
        val url = destination.url
        writing?.dismiss(id.orEmpty())
        if (saved != null) {
            attachments.restore(context.contentResolver, saved.attachments.map(Uri::parse))
            warning = if (uncertain) "Head-Fi didn’t confirm the last submission. Check the site before trying again."
                else RESTORED
        }
        if (!uncertain && mode == WritingMode.REPLY && writing != null) {
            val links = writing.selected(url)
            var failed = 0
            for (link in links) {
                val target = link.toHttpUrlOrNull()?.queryParameter("quote")?.toIntOrNull()
                if (target == null || draft.quotes.any { it.postId == target }) continue
                val result = repository.livePage(link) { html, final ->
                    ForumReplyParser.parse(html, final, link).fields.single { it.isReplyBody }.value
                }
                if (result !is ContentResult.Ready || !draft.addQuote(result.value)) failed++
            }
            if (failed == 0) writing.clear(url)
            else warning = "Couldn’t load $failed selected quotes. Check the preview before posting."
        }
        initializing = false
    }

    /** No connection, tap, lifecycle event or retry can issue a POST from this class. */
    fun flush(): Boolean {
        if (finished || initializing || store == null || id == null) return false
        if (!hasWork && !inFlight) {
            if (hadLocal) store.remove(id)
            hadLocal = false
            return false
        }
        val title = form.fields.indexOfFirst { it.name == "title" && !it.hidden }.takeIf { it >= 0 }
            ?.let { draft.fields[it].firstOrNull() }?.takeIf(String::isNotBlank)
            ?: destination.title.ifBlank { form.title.ifBlank { mode.heading } }
        store.save(SavedForumDraft(id, draftPageUrl(destination.url), title.take(200), draft.asBbCode(),
            controls.mapValues { draft.fields[it.value] }, attachments.persistedUris.map(Uri::toString),
            uncertain = uncertain || inFlight))
        hadLocal = true
        return store.drafts.value.any { it.id == id }
    }

    fun minimize(): Boolean {
        if (!canMinimize || !flush()) return false
        writing?.minimize(requireNotNull(id))
        finished = true
        return true
    }

    fun beginSubmit() {
        inFlight = true
        flush()
    }

    fun rejected(ambiguous: Boolean) {
        uncertain = ambiguous
        inFlight = false
        flush()
    }

    fun remove() {
        finished = true
        id?.let {
            store?.remove(it)
            writing?.dismiss(it)
        }
    }
}

@Composable
internal fun rememberForumEditor(
    destination: NativeDestination.ForumReply, form: SiteForm, repository: ContentRepository
): ForumEditorSession {
    val context = LocalContext.current.applicationContext
    val writing = LocalForumWriting.current
    val files = rememberForumAttachments(form)
    val session = remember(destination, form, writing) { ForumEditorSession(destination, form, writing, files) }
    LaunchedEffect(session) {
        session.prepare(context, repository)
        val draft = session.draft
        snapshotFlow { listOf(draft.body, draft.quotes, draft.fields, files.files) }.collectLatest {
            delay(400)
            session.flush()
        }
    }
    LaunchedEffect(session.warning) {
        if (session.warning == RESTORED) {
            delay(2500)
            session.warning = null
        }
    }
    DisposableEffect(session) { onDispose { session.flush() } }
    return session
}
