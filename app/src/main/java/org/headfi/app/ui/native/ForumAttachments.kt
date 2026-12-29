package org.headfi.app.ui.native

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import org.headfi.app.data.ForumUriGrants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.headfi.app.net.SiteTransport
import org.headfi.app.net.Submission
import org.headfi.app.net.UploadFile
import org.headfi.app.net.xenforo.SiteForm

@Composable
internal fun rememberForumAttachments(form: SiteForm): ForumAttachments {
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val attachments = remember(form) {
        ForumAttachments(form) { uri ->
            scope.launch(Dispatchers.IO) { ForumUriGrants.releaseOwned(app, setOf(uri.toString())) }
        }
    }
    val select: (List<Uri>) -> Unit = { files ->
        scope.launch { attachments.selected(app, files) }
    }
    val multiple = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), select)
    val single = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        select(listOfNotNull(it))
    }
    SideEffect {
        attachments.openPicker = { many, types ->
            if (many) multiple.launch(types) else single.launch(types)
        }
    }
    return attachments
}

internal class ForumFile(val uri: Uri, val name: String, val isImage: Boolean) {
    var persisted = false
    var freshGrant = false
    val marker = "⟦Photo " + ForumUriGrants.key(uri.toString()).take(12) + "⟧"
}

internal val photoMarker = Regex("""⟦Photo [0-9a-f]{12}⟧""")

/** Bind markers to the selected image, independent of tray position. Never submit a local token. */
internal fun resolveForumImages(
    fields: List<Pair<String, String>>, ids: Map<String, String>
): List<Pair<String, String>>? = fields.map { (key, value) ->
    if (key != "message" && key != "message_html") key to value else {
        var unresolved = false
        val body = photoMarker.replace(value) { match ->
            val id = ids[match.value]?.toLongOrNull()
            if (id != null && id > 0L) "[ATTACH=full]$id[/ATTACH]" else {
                unresolved = true
                ""
            }
        }
        if (unresolved || "⟦Photo" in body || "⟧" in body) return null
        key to body
    }
}

/** Only durable document grants can resume. Upload receipts belong to a single live form. */
internal class ForumAttachments(
    private val form: SiteForm,
    private val release: (Uri) -> Unit = {}
) {
    private val index = form.fields.indexOfFirst { it.file && !it.readOnly }
    private val input = form.fields.getOrNull(index)
    private val receipts = mutableStateMapOf<ForumFile, String>()
    private var posting by mutableStateOf(false)
    internal var openPicker: ((Boolean, Array<String>) -> Unit)? = null
    var picking by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    var files by mutableStateOf(emptyList<ForumFile>())
        private set
    val supported = input != null && form.unsupported == null && form.active(index, form.initial(emptyMap()))
    val hasFiles get() = files.isNotEmpty()
    val canPick get() = supported && !picking && !posting && (input?.multiple == true || !hasFiles)
    val fileFields get() = if (hasFiles) setOf(index) else emptySet()
    val hasUploads get() = receipts.isNotEmpty()
    fun uploaded(file: ForumFile) = file in receipts

    val persistedUris get() = files.filter { it.persisted }.map { it.uri }
    val canInsert get() = form.uploadUrl != null
    val progress: Float? get() = if (posting && canInsert && hasFiles && receipts.size < files.size) {
        receipts.size.toFloat() / files.size
    } else null
    var uploading by mutableStateOf<ForumFile?>(null)
        private set

    fun move(file: ForumFile, delta: Int) {
        val index = files.indexOf(file)
        if (posting || picking || hasUploads || index < 0 || index + delta !in files.indices) return
        files = files.toMutableList().apply { add(index + delta, removeAt(index)) }
    }

    /** Keep source IDs stable through reordering, but show the current one-based tray positions.
     * Nonprinting padding preserves the editor's original UTF-16 selection offsets. */
    fun annotate(styled: AnnotatedString, accent: Color): AnnotatedString = buildAnnotatedString {
        var cursor = 0
        for (token in photoMarker.findAll(styled.text)) {
            append(styled.subSequence(cursor, token.range.first))
            val position = files.indexOfFirst { it.marker == token.value } + 1
            val label = if (position > 0) "⟦Photo $position⟧" else "⟦Missing photo⟧"
            append(label.padEnd(token.value.length, '\u2060'))
            cursor = token.range.last + 1
            addStyle(SpanStyle(color = accent, background = accent.copy(alpha = .12f)), token.range.first, cursor)
        }
        append(styled.subSequence(cursor, styled.length))
    }

    suspend fun restore(resolver: ContentResolver, uris: List<Uri>) {
        if (uris.isEmpty() || picking || posting || hasFiles) return
        if (!supported || input == null) {
            problem = "This thread no longer allows file attachments."
            return
        }
        picking = true
        try {
            files = withContext(Dispatchers.IO) {
                val readable = runCatching { resolver.persistedUriPermissions.filter { it.isReadPermission }
                    .map { it.uri }.toSet() }.getOrDefault(emptySet())
                val restore = if (input.multiple) uris.distinct() else uris.take(1)
                restore.filter { it in readable }.mapNotNull { uri ->
                    resolver.describeForumFile(uri, input.accept)?.apply { persisted = true }
                }
            }
            if (files.size != uris.size) problem = "Some files are unavailable. Reattach them or remove their photo markers."
        } finally {
            picking = false
        }
    }

    fun pick() {
        val field = input ?: return
        val launch = openPicker ?: return
        if (!canPick) return
        picking = true
        problem = null
        try {
            launch(field.multiple, field.accept.ifEmpty { listOf("*/*") }.toTypedArray())
        } catch (_: RuntimeException) {
            picking = false
            problem = "Couldn’t open the Android file picker. Try again or use Head-Fi."
        }
    }

    internal suspend fun selected(context: Context, uris: List<Uri>) {
        if (!picking || input == null) return
        try {
            val requested = if (input.multiple) uris.distinct() else uris.take(1)
            val existing = files.map { it.uri }.toSet()
            val additions = requested.filterNot { it in existing }
            val accepted = withContext(Dispatchers.IO) {
                val resolver = context.contentResolver
                val grants = runCatching { resolver.persistedUriPermissions.filter { it.isReadPermission }
                    .map { it.uri }.toSet() }.getOrDefault(emptySet())
                additions.mapNotNull { uri ->
                    resolver.describeForumFile(uri, input.accept)?.apply {
                        freshGrant = runCatching { ForumUriGrants.acquire(context, uri) }.getOrDefault(false)
                        persisted = freshGrant || uri in grants
                    }
                }
            }
            files = files + accepted
            problem = when {
                additions.size != accepted.size -> "Choose readable files of a type this thread accepts."
                requested.isNotEmpty() && additions.isEmpty() -> "Already attached to this reply."
                else -> null
            }
        } finally {
            picking = false
        }
    }

    fun remove(file: ForumFile) {
        if (posting || picking || uploaded(file)) return
        if (file.freshGrant && file in files) release(file.uri)
        files = files - file
        problem = null
    }

    suspend fun submit(
        transport: SiteTransport, entries: List<Pair<String, String>>, onProgress: (String) -> Unit
    ): Submission {
        if (posting || picking) return Submission.Rejected("Wait for the current action to finish.")
        val markers = if (canInsert) files.filter { it.isImage }.associateBy { it.marker } else emptyMap()
        val missing = Submission.Rejected("An inline photo is missing. Reattach it or remove its marker.")
        // Validate before any network request, including partially edited or restored markers.
        if (resolveForumImages(entries, markers.mapValues { "1" }) == null) return missing
        posting = true
        try {
            fun part(file: ForumFile) = UploadFile(requireNotNull(input).name, file.uri)
            return postWithAttachments(form, entries, files, receipts, onProgress,
                upload = { url, fields, file ->
                    uploading = file
                    try { transport.upload(form.sourceUrl, url, fields, part(file)) }
                    finally { uploading = null }
                },
                post = { url, parts ->
                    val fields = resolveForumImages(entries, markers.mapValues { receipts[it.value].orEmpty() })
                    if (fields == null) missing else transport.submit(form.sourceUrl, url, fields, parts.map(::part))
                }
            )
        } finally {
            posting = false
        }
    }
}

private fun ContentResolver.describeForumFile(uri: Uri, types: List<String>): ForumFile? {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT || uri.authority.isNullOrBlank()) return null
    val name = runCatching {
        query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
    val label = name ?: "Attachment"
    val mime = runCatching { getType(uri) }.getOrNull()?.substringBefore(';')
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(label.substringAfterLast('.', "").lowercase())
    if (name == null && mime == null) return null
    if (types.isNotEmpty() && types.none {
            it == "*/*" || it.equals(mime, true) ||
                it.endsWith("/*") && mime?.startsWith(it.dropLast(1), ignoreCase = true) == true
        }) return null
    return ForumFile(uri, label, mime?.startsWith("image/", ignoreCase = true) == true)
}

/** Separate uploads bind to the form's hash. Direct multipart forms send each part with the post. */
internal suspend fun <T> postWithAttachments(
    form: SiteForm, entries: List<Pair<String, String>>, files: List<T>, receipts: MutableMap<T, String>,
    onProgress: (String) -> Unit,
    upload: suspend (String, List<Pair<String, String>>, T) -> Submission,
    post: suspend (String, List<T>) -> Submission
): Submission {
    val uploader = form.uploadUrl
    if (uploader != null && files.isNotEmpty()) {
        // No draft text goes to the file endpoint.
        val fields = entries.filter { (name, _) ->
            name in setOf("_xfToken", "attachment_hash", "hash", "type") || name.startsWith("context[")
        }
        for ((i, file) in files.withIndex()) {
            if (file in receipts) continue
            onProgress("Uploading ${i + 1} of ${files.size}…")
            val result = upload(uploader, fields, file)
            if (result is Submission.Rejected) return result
            val id = (result as? Submission.Accepted)?.attachmentId?.takeIf { it.isNotBlank() }
                ?: return Submission.Rejected("Head-Fi didn’t confirm the attachment. Check it before trying again.",
                    uncertain = true)
            receipts[file] = id
        }
    }
    onProgress(when (WritingMode.forUrl(form.sourceUrl)) {
        WritingMode.EDIT -> "Saving changes…"
        WritingMode.THREAD -> "Posting thread…"
        WritingMode.REPLY -> "Posting reply…"
    })
    return post(form.primary.action ?: form.action, if (uploader == null) files else emptyList())
}
