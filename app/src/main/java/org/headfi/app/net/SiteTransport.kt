package org.headfi.app.net

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import org.headfi.app.util.DownloadAndShareHelper
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** The name is the part name supplied by the form, never a local file path. */
data class UploadFile(val name: String, val uri: Uri)

/** One user action, one POST. A response can offer a new page but is never followed here. */
class SiteTransport(context: Context) {
    private val app = context.applicationContext
    private val client = HeadFiHttpClient.get(app).newBuilder()
        .cache(null)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    suspend fun submit(
        sourceUrl: String,
        action: String,
        fields: List<Pair<String, String>>,
        files: List<UploadFile> = emptyList()
    ): Submission = send(sourceUrl, action, fields, files, uploading = false)

    suspend fun upload(
        sourceUrl: String,
        action: String,
        fields: List<Pair<String, String>>,
        file: UploadFile
    ): Submission = send(sourceUrl, action, fields, listOf(file), uploading = true)

    private suspend fun send(
        sourceUrl: String,
        action: String,
        fields: List<Pair<String, String>>,
        files: List<UploadFile>,
        uploading: Boolean
    ): Submission = withContext(Dispatchers.IO) {
        val target = SiteSubmission.actionUrl(sourceUrl, action)
            ?: return@withContext Submission.Rejected("This action must be completed on Head-Fi.")
        if (uploading && !SiteSubmission.isUpload(target)) {
            return@withContext Submission.Rejected("This page has no supported attachment uploader.")
        }
        if (!SiteSubmission.isPublicQuery(target.toString()) && client.cookieJar.loadForRequest(target).none {
                it.name in setOf("xf_session", "xf_user") && it.value.isNotBlank()
            }
        ) return@withContext Submission.Rejected("Sign in on Head-Fi, then reload this form.")

        try {
            val request = siteRequest(
                sourceUrl, target, fields, files.map(::describe), HeadFiUserAgent.mobile(app)
            ) ?: return@withContext Submission.Rejected("This form is incomplete. Reload it before submitting.")
            execute(request, uploading, fields.firstOrNull { it.first == "poll_id" }?.second?.toIntOrNull())
        } catch (e: CancellationException) {
            throw e
        } catch (e: AttachmentProblem) {
            Submission.Rejected(e.message ?: READ_FAILURE)
        } catch (_: Exception) {
            // Provider errors can include a local path. Don't log or display them.
            if (files.isEmpty()) SiteSubmission.unconfirmed(uploading) else Submission.Rejected(READ_FAILURE)
        }
    }

    private suspend fun execute(request: Request, uploading: Boolean, pollId: Int?): Submission =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    val failure = if (e is AttachmentProblem) Submission.Rejected(e.message ?: READ_FAILURE)
                        else SiteSubmission.unconfirmed(uploading)
                    continuation.resume(failure)
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use {
                            val body = it.body
                            // Avoid buffering an unexpectedly large response. A redirect is
                            // classified from the headers, regardless of its body size.
                            val content = when {
                                it.code in 300..399 || body == null -> ""
                                body.source().request(MAX_RESPONSE_BYTES + 1) -> ""
                                else -> body.string()
                            }
                            SiteSubmission.result(request.url, it.code, it.header("Location"), content, uploading,
                                request.header("Referer"), pollId)
                        }
                    } catch (_: Exception) {
                        SiteSubmission.unconfirmed(uploading)
                    }
                    continuation.resume(result)
                }
            })
        }

    private fun describe(file: UploadFile): FilePart {
        if (file.uri.scheme != ContentResolver.SCHEME_CONTENT || file.uri.authority.isNullOrBlank()) {
            throw AttachmentProblem(READ_FAILURE)
        }
        val resolver = app.contentResolver
        var name: String? = null
        var size = -1L
        // Virtual documents can be readable even when the provider omits metadata.
        runCatching {
            resolver.query(
                file.uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { name = cursor.getString(it) }
                    cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }
                        ?.let { size = cursor.getLong(it).coerceAtLeast(-1L) }
                }
            }
        }
        val types = MimeTypeMap.getSingleton()
        val mime = resolver.getType(file.uri)
            ?: types.getMimeTypeFromExtension(name.orEmpty().substringAfterLast('.', "").lowercase())
            ?: "application/octet-stream"
        val filename = name?.takeIf(String::isNotBlank)
            ?: ("attachment" + types.getExtensionFromMimeType(mime)?.let { ".$it" }.orEmpty())
        return FilePart(file.name, filename, mime, size) { resolver.openInputStream(file.uri) }
    }

    private companion object {
        const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
    }
}

internal class FilePart(
    val field: String,
    val filename: String,
    val mime: String,
    val size: Long,
    val open: () -> InputStream?
)

internal class AttachmentProblem(message: String) : IOException(message)
private const val READ_FAILURE = "Couldn’t read the attachment. Choose the file again."
private const val FILE_LIMIT = 256L * 1024 * 1024
private const val SIZE_FAILURE = "Choose files totalling 256 MB or less."

private val voteFields = setOf("responses", "response_id", "response_ids", "poll_response_id", "poll_response_ids")

/** XenForo may post the vote to a separate poll resource. The parser carries
 * the displayed poll ID into the request so that endpoint can be checked too. */
private fun validVote(target: HttpUrl, fields: List<Pair<String, String>>): Boolean {
    val ids = fields.filter { it.first == "poll_id" }
    val id = ids.singleOrNull()?.second?.toIntOrNull()
    if (ids.isNotEmpty() && (id == null || id <= 0)) return false
    if (target.pathSegments.first() == "polls" && target.pathSegments[1].toIntOrNull() != id) return false
    val choices = fields.filterNot { it.first == "_xfToken" || it.first == "poll_id" }
    val name = choices.firstOrNull()?.first ?: return false
    if (name.removeSuffix("[]") !in voteFields) return false
    val selected = mutableSetOf<Int>()
    return choices.all { (key, value) ->
        val number = value.toIntOrNull()
        key == name && number != null && number > 0 && selected.add(number)
    }
}

/** Keep repeated fields such as recipients[] and selected checkboxes in form order. */
internal fun siteRequest(
    sourceUrl: String,
    target: HttpUrl,
    fields: List<Pair<String, String>>,
    files: List<FilePart>,
    userAgent: String
): Request? {
    if (SiteSubmission.actionUrl(sourceUrl, target.toString()) == null) return null
    if (SiteSubmission.isThreadReply(target) || SiteSubmission.isEditPost(target) || SiteSubmission.isCreateThread(target)) {
        val body = fields.singleOrNull { it.first == "message" || it.first == "message_html" }
        if (body == null || body.second.isBlank()) return null
        if (SiteSubmission.isCreateThread(target) && fields.singleOrNull { it.first == "title" }?.second.isNullOrBlank()) {
            return null
        }
    }
    if (SiteSubmission.isPollVote(target) && (files.isNotEmpty() || !validVote(target, fields))) return null
    val source = sourceUrl.toHttpUrl().newBuilder().query(null).fragment(null).build()
    val query = SiteSubmission.isPublicQuery(target.toString())
    if (query && files.isNotEmpty()) return null
    val tokens = (fields.filter { it.first == "_xfToken" }.map { it.second } +
        target.queryParameterValues("_xfToken").filterNotNull())
        .filter(String::isNotBlank).distinct()
    if (tokens.size > 1 || (!query && tokens.isEmpty())) return null
    val reserved = setOf("_xfToken", "_xfResponseType", "_xfWithData", "_xfRequestUri")
    val action = target.newBuilder().fragment(null).apply {
        reserved.forEach { removeAllQueryParameters(it) }
    }.build()
    val params = fields.filterNot { it.first in reserved } + tokens.map { "_xfToken" to it } + listOf(
        "_xfResponseType" to "json",
        "_xfWithData" to "1",
        "_xfRequestUri" to source.encodedPath
    )
    if ((params.map { it.first } + files.map { it.field }).any { name ->
            name.isBlank() || name.any(Char::isISOControl)
        }
    ) return null
    val body = if (files.isEmpty()) {
        FormBody.Builder().apply { params.forEach { (name, value) -> add(name, value) } }.build()
    } else {
        val budget = UploadBudget()
        MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            params.forEach { (name, value) -> addFormDataPart(name, value) }
            files.forEach { file ->
                budget.validate(file.size)
                addFormDataPart(file.field, DownloadAndShareHelper.safeName(file.filename), PartBody(file, budget))
            }
        }.build()
    }
    val once = object : RequestBody() {
        override fun contentType() = body.contentType()
        override fun contentLength() = body.contentLength()
        override fun writeTo(sink: BufferedSink) = body.writeTo(sink)
        override fun isOneShot() = true
    }
    return Request.Builder().url(action)
        .header("User-Agent", userAgent)
        .header("Origin", "https://${source.host}")
        .header("Referer", source.toString())
        .header("Accept", "application/json, text/javascript, */*; q=0.01")
        .header("Cache-Control", "no-store")
        .header("X-Requested-With", "XMLHttpRequest")
        .post(once).build()
}

/** Catch over-limit selections before connecting, then independently enforce the
 * real byte count for providers with missing or inaccurate SIZE metadata. */
internal class UploadBudget(private val limit: Long = FILE_LIMIT) {
    private var declared = 0L
    private var sent = 0L

    fun validate(bytes: Long) {
        if (bytes == 0L || bytes < -1) throw AttachmentProblem(READ_FAILURE)
        if (bytes > limit - declared) throw AttachmentProblem(SIZE_FAILURE)
        if (bytes > 0) declared += bytes
    }

    fun consume(bytes: Int) {
        if (bytes > limit - sent) throw AttachmentProblem(SIZE_FAILURE)
        sent += bytes
    }
}

internal class PartBody(private val file: FilePart, private val budget: UploadBudget) : RequestBody() {
    override fun contentType() = file.mime.substringBefore(';').toMediaTypeOrNull()
        ?: "application/octet-stream".toMediaType()
    override fun contentLength() = file.size
    override fun isOneShot() = true

    override fun writeTo(sink: BufferedSink) {
        val bytes = ByteArray(16 * 1024)
        var actual = 0L
        val stream = try { file.open() } catch (_: Exception) { null }
        if (stream == null) throw AttachmentProblem(READ_FAILURE)
        stream.use { input ->
            while (true) {
                val count = try { input.read(bytes) } catch (_: Exception) { throw AttachmentProblem(READ_FAILURE) }
                if (count < 0) break
                if (count == 0) throw AttachmentProblem(READ_FAILURE)
                actual += count
                budget.consume(count)
                if (file.size >= 0 && actual > file.size) throw AttachmentProblem(READ_FAILURE)
                sink.write(bytes, 0, count)
            }
        }
        if (actual == 0L || file.size >= 0 && actual != file.size) throw AttachmentProblem(READ_FAILURE)
    }
}
