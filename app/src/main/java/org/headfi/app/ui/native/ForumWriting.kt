package org.headfi.app.ui.native

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.data.ForumDraftStore
import org.headfi.app.data.SavedForumDraft
import org.headfi.app.net.xenforo.ForumWriteParser
import org.headfi.app.net.xenforo.SiteForm
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.glass

internal enum class WritingMode(val heading: String) {
    THREAD("New thread"), EDIT("Edit post"), REPLY("Reply");

    companion object {
        fun forUrl(url: String) = when {
            ForumWriteParser.isCreate(url) -> THREAD
            ForumWriteParser.isEdit(url) -> EDIT
            else -> REPLY
        }
    }
}

internal fun forumDraftKey(url: String): String? {
    if (!XenForoUrls.isSiteUrl(url)) return null
    return when (WritingMode.forUrl(url)) {
        WritingMode.THREAD -> XenForoUrls.forumId(url)?.let { "new-$it" }
        WritingMode.EDIT -> XenForoUrls.postId(url.substringBefore('#'))?.let { "post-$it" }
        WritingMode.REPLY -> XenForoUrls.threadId(url)?.let { "thread-$it" }
    }
}

/** The stored body owns any quotes. Resuming must never add a quote the writer removed. */
internal fun draftPageUrl(url: String): String {
    val parsed = url.toHttpUrlOrNull() ?: return url
    return parsed.newBuilder().fragment(null).removeAllQueryParameters("quote").build().toString()
}

// Keep options separate from hidden fields. Number occurrences of repeated names
// so a new session's hidden fields cannot shift the user's poll responses.
internal fun SiteForm.draftControls(): Map<String, Int> = buildMap {
    val counts = mutableMapOf<String, Int>()
    for ((i, field) in fields.withIndex()) {
        if (field.hidden || field.readOnly || field.file || field.isReplyBody || field.name.startsWith("_xf", true)) continue
        val count = counts.getOrDefault(field.name, 0)
        put(count.toString() + ":" + field.name, i)
        counts[field.name] = count + 1
    }
}

internal fun ForumDraft.restoreOptions(saved: Map<String, List<String>>) {
    for ((key, index) in form.draftControls()) {
        val values = saved[key] ?: continue
        val field = form.fields[index]
        if (!field.multiple && values.size > 1) continue
        if (field.choices.isNotEmpty() && values.any { value -> field.choices.none { it.value == value } }) continue
        option(index, values)
    }
}

internal val LocalForumWriting = staticCompositionLocalOf<ForumWriting?> { null }

/** Owned by the signed-in navigation session. Only GET links survive page changes. */
internal class ForumWriting(val store: ForumDraftStore?) {
    private val selection = mutableStateMapOf<Int, List<String>>()
    var minimized by mutableStateOf<String?>(null)
        private set

    fun minimize(id: String) { minimized = id }

    fun dismiss(id: String) {
        if (id == minimized) minimized = null
    }

    fun selected(url: String) = XenForoUrls.threadId(url)?.let { selection[it] }.orEmpty()

    fun clear(url: String) {
        XenForoUrls.threadId(url)?.let(selection::remove)
    }

    fun toggle(thread: String, link: String): Boolean {
        val id = XenForoUrls.threadId(thread) ?: return false
        if (id != XenForoUrls.threadId(link) || nativeDestinationFor(link) !is NativeDestination.ForumReply) return false
        val post = link.toHttpUrlOrNull()?.queryParameter("quote") ?: return false
        val existing = selection[id].orEmpty()
        val old = existing.firstOrNull { it.toHttpUrlOrNull()?.queryParameter("quote") == post }
        selection[id] = when {
            old != null -> existing - old
            existing.size < 10 -> existing + link
            else -> return false
        }
        return true
    }
}

@Composable
internal fun MinimizedComposer(
    writing: ForumWriting, visible: Boolean, resume: (SavedForumDraft) -> Unit
) {
    val store = writing.store ?: return
    val drafts by store.drafts.collectAsState()
    val draft = drafts.firstOrNull { it.id == writing.minimized }
    AnimatedVisibility(visible && draft != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        val item = draft ?: return@AnimatedVisibility
        Row(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)
            .glass(26.dp, elevated = true).clickable(onClickLabel = "Resume draft") { resume(item) }
            .padding(start = 16.dp, end = 4.dp).heightIn(min = 50.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.EditNote, null, tint = MaterialTheme.colorScheme.primary)
            Text("Resume", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(item.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            IconButton(onClick = { writing.dismiss(item.id) }) {
                Icon(Icons.Outlined.Close, "Hide saved draft", Modifier.size(20.dp))
            }
        }
    }
}
