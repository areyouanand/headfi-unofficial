package org.headfi.app.data

import android.content.Context
import android.util.AtomicFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.xenforo.ForumWriteParser
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.webview.SiteLinks
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.net.URI
import java.util.concurrent.Executor
import java.util.concurrent.Executors

internal data class SavedForumDraft(
    val id: String,
    val url: String,
    val title: String,
    val body: String,
    val options: Map<String, List<String>> = emptyMap(),
    val attachments: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis(),
    val uncertain: Boolean = false
) {
    override fun toString() = "SavedForumDraft"
}

internal interface ForumDraftDisk {
    fun read(): String?
    fun write(text: String)
    fun delete()
    fun release(candidates: Set<String>?)
}

private class LocalDraftDisk(private val app: Context) : ForumDraftDisk {
    private val file by lazy { AtomicFile(File(app.noBackupFilesDir, "forum-drafts.json")) }

    override fun read(): String? = try {
        file.openRead().bufferedReader().use { it.readText() }
    } catch (_: FileNotFoundException) {
        null
    }

    override fun write(text: String) {
        val output = file.startWrite()
        try {
            output.write(text.toByteArray())
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    override fun delete() = file.delete()
    override fun release(candidates: Set<String>?) = ForumUriGrants.releaseOwned(app, candidates)
}

/**
 * One active account, one ordered disk queue. Closing revokes all outstanding editor references
 * synchronously, then deletes the file after any in-flight write and before the next account loads.
 */
internal class ForumDraftStore internal constructor(
    private val owner: String, private val disk: ForumDraftDisk, private val queue: Executor
) {
    private val items = MutableStateFlow<List<SavedForumDraft>>(emptyList())
    private val loaded = MutableStateFlow(false)
    private val failed = MutableStateFlow(false)
    val drafts: StateFlow<List<SavedForumDraft>> = items.asStateFlow()
    val ready: StateFlow<Boolean> = loaded.asStateFlow()
    val writeFailed: StateFlow<Boolean> = failed.asStateFlow()
    private val pending = mutableMapOf<String, SavedForumDraft?>()
    @Volatile private var active = true
    // Only the IO queue touches this set. Shared attachments remain until the last reference goes.
    private var persistedUris = emptySet<String>()

    init {
        queue.execute {
            val restored = runCatching {
                val text = disk.read() ?: return@runCatching emptyList()
                val saved = decodeDrafts(text, owner)
                if (saved == null) disk.wipe()
                saved.orEmpty()
            }.getOrElse {
                failed.value = true
                emptyList()
            }
            synchronized(this) {
                if (!active) return@execute
                persistedUris = restored.uris()
                items.value = (restored.filterNot { it.id in pending } + pending.values.filterNotNull())
                    .sortedByDescending { it.updatedAt }
                if (pending.isNotEmpty()) persist(items.value)
                pending.clear()
                loaded.value = true
            }
        }
    }

    fun save(draft: SavedForumDraft) {
        val safe = draft.validated() ?: return
        update(safe.id, safe)
    }

    fun remove(id: String) = update(id, null)

    @Synchronized
    private fun update(id: String, draft: SavedForumDraft?) {
        if (!active) return
        val next = (items.value.filterNot { it.id == id } + listOfNotNull(draft)).sortedByDescending { it.updatedAt }
        if (loaded.value && items.value == next && !failed.value) return
        items.value = next
        if (loaded.value) persist(next) else pending[id] = draft
    }

    private fun persist(snapshot: List<SavedForumDraft>) {
        queue.execute {
            if (!active) return@execute
            failed.value = runCatching {
                if (snapshot.isEmpty()) disk.delete() else disk.write(encodeDrafts(snapshot, owner))
                val referenced = snapshot.uris()
                val stale = persistedUris - referenced - items.value.uris()
                if (stale.isNotEmpty()) disk.release(stale)
                persistedUris = referenced
            }.isFailure
        }
    }

    @Synchronized
    internal fun invalidate() {
        active = false
        pending.clear()
        items.value = emptyList()
        loaded.value = false
    }

    companion object {
        private val io = Executors.newSingleThreadExecutor()
        private var current: ForumDraftStore? = null

        @Synchronized
        fun get(context: Context, session: UserSessionState): ForumDraftStore? {
            val account = draftOwner(session) ?: return null
            val old = current
            if (old?.owner == account) return old
            val disk = LocalDraftDisk(context.applicationContext)
            if (old != null) {
                old.invalidate()
                io.execute { disk.wipe() }
            }
            return ForumDraftStore(account, disk, io).also { current = it }
        }

        suspend fun clear(context: Context) {
            val done = CompletableDeferred<Unit>()
            synchronized(this) {
                current?.invalidate()
                current = null
                val disk = LocalDraftDisk(context.applicationContext)
                io.execute {
                    disk.wipe()
                    done.complete(Unit)
                }
            }
            done.await()
        }
    }
}

private fun ForumDraftDisk.wipe() {
    runCatching { delete() }
    runCatching { release(null) }
}

private fun List<SavedForumDraft>.uris() = flatMapTo(mutableSetOf()) { it.attachments }

internal fun draftOwner(session: UserSessionState): String? =
    session.username.trim().lowercase().takeIf { session.isSignedIn && it.isNotBlank() }

private val threadPath = Regex("""/threads/(?:[^/]+\.)?\d+(?:/(?:page-\d+|unread|latest|post-\d+|reply))?/?""")
private val fieldKey = Regex("""\d+:[a-zA-Z0-9_][a-zA-Z0-9_\[\].-]*""")
private val secret = Regex(
    """_xf|token|csrf|cookie|password|session|secret|auth|hash|captcha|redirect|attachment|message_html""",
    RegexOption.IGNORE_CASE
)

/** Only author-entered values cross the disk boundary. Fresh server forms supply hidden controls. */
private fun SavedForumDraft.validated(): SavedForumDraft? {
    if (!SiteLinks.isSite(url)) return null
    val link = url.toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build() ?: return null
    val path = link.encodedPath
    val expected = when {
        ForumWriteParser.isCreate(link.toString()) -> "new-" + XenForoUrls.forumId(path)
        ForumWriteParser.isEdit(link.toString()) -> "post-" + XenForoUrls.postId(path)
        threadPath.matches(path) && link.pathSegments.none { '/' in it || '\\' in it || it.any(Char::isISOControl) } -> {
            if (link.query != null && !(path.trimEnd('/').endsWith("/reply") &&
                    link.querySize == 1 && (link.queryParameter("quote")?.toIntOrNull() ?: 0) > 0)) return null
            "thread-" + (XenForoUrls.threadId(path) ?: return null)
        }
        else -> return null
    }
    if (id != expected) return null
    return copy(
        url = link.toString(),
        options = options.filterKeys { fieldKey.matches(it) && !secret.containsMatchIn(it) }
            .mapValues { it.value.toList() },
        attachments = attachments.distinct().filter {
            val uri = runCatching { URI(it) }.getOrNull()
            uri?.scheme == "content" && !uri.authority.isNullOrBlank() && uri.userInfo == null
        }
    )
}

private fun encodeDrafts(drafts: List<SavedForumDraft>, owner: String): String {
    val rows = JSONArray()
    drafts.forEach { draft ->
        val options = JSONObject()
        draft.options.forEach { (key, values) -> options.put(key, JSONArray(values)) }
        rows.put(JSONObject().put("id", draft.id).put("url", draft.url).put("title", draft.title)
            .put("body", draft.body).put("options", options).put("attachments", JSONArray(draft.attachments))
            .put("updatedAt", draft.updatedAt).put("uncertain", draft.uncertain))
    }
    return JSONObject().put("owner", owner).put("drafts", rows).toString()
}

private fun JSONArray.strings() = List(length()) { getString(it) }

private fun decodeDrafts(text: String, owner: String): List<SavedForumDraft>? {
    val root = JSONObject(text)
    if (root.optString("owner") != owner) return null
    val rows = root.getJSONArray("drafts")
    return (0 until rows.length()).mapNotNull { index ->
        runCatching {
            val row = rows.getJSONObject(index)
            val fields = row.getJSONObject("options")
            SavedForumDraft(
                row.getString("id"), row.getString("url"), row.getString("title"), row.getString("body"),
                fields.keys().asSequence().associateWith { fields.getJSONArray(it).strings() },
                row.getJSONArray("attachments").strings(), row.getLong("updatedAt"), row.optBoolean("uncertain")
            ).validated()
        }.getOrNull()
    }.distinctBy { it.id }
}
