package org.headfi.app.net

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed interface UpdateResult {
    data class Available(val version: String, val url: String) : UpdateResult
    data object UpToDate : UpdateResult
    data object NoRelease : UpdateResult
    data object Error : UpdateResult
}

/** A user-initiated, read-only check. Never share the forum client, cookies or account state. */
object AppUpdates {
    private const val REPO = "areyouanand/headfi-unofficial"
    private const val API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val MAX_BYTES = 256L * 1024

    internal val client by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    internal fun request(): Request = Request.Builder().url(API)
        .header("User-Agent", "HeadFi-Unofficial-Android")
        .header("Accept", "application/vnd.github+json")
        .header("Cache-Control", "no-store")
        .build()

    suspend fun check(currentVersion: String): UpdateResult = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resume(UpdateResult.Error)
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response.use { inspect(it, currentVersion) })
            }
        })
    }

    internal fun inspect(response: Response, currentVersion: String): UpdateResult {
        if (response.request.url.toString() != API) return UpdateResult.Error
        if (response.code == 404) return UpdateResult.NoRelease
        if (response.code != 200) return UpdateResult.Error
        val body = response.body ?: return UpdateResult.Error
        val media = body.contentType() ?: return UpdateResult.Error
        if (media.type != "application" || media.subtype !in setOf("json", "vnd.github+json")) return UpdateResult.Error
        return try {
            // Bound decompressed data even for chunked responses with no Content-Length.
            if (body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1)) return UpdateResult.Error
            val reader = JSONTokener(body.source().readUtf8())
            val json = reader.nextValue() as? JSONObject ?: return UpdateResult.Error
            if (reader.nextClean() != '\u0000') return UpdateResult.Error
            release(json, currentVersion)
        } catch (_: IOException) {
            UpdateResult.Error
        } catch (_: JSONException) {
            UpdateResult.Error
        }
    }

    private fun release(json: JSONObject, currentVersion: String): UpdateResult {
        val draft = json.opt("draft") as? Boolean ?: return UpdateResult.Error
        val preview = json.opt("prerelease") as? Boolean ?: return UpdateResult.Error
        if (draft || preview) return UpdateResult.NoRelease
        val tag = json.opt("tag_name") as? String ?: return UpdateResult.Error
        if (!tag.startsWith('v')) return UpdateResult.Error
        val candidate = ReleaseVersion.parse(tag) ?: return UpdateResult.Error
        if (candidate.preview.isNotEmpty()) return UpdateResult.NoRelease
        val current = ReleaseVersion.parse(currentVersion) ?: return UpdateResult.Error
        // GitHub's release page is the only permitted destination. Ignore all asset URLs.
        val page = "https://github.com/$REPO/releases/tag/$tag"
        if (json.opt("html_url") != page) return UpdateResult.Error
        return if (candidate > current) UpdateResult.Available(tag.drop(1), page) else UpdateResult.UpToDate
    }
}

/** SemVer precedence with an optional Git tag prefix. Build metadata has no precedence. */
internal class ReleaseVersion private constructor(
    private val core: List<String>, val preview: List<String>
) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int {
        for (i in core.indices) {
            val order = numericCompare(core[i], other.core[i])
            if (order != 0) return order
        }
        if (preview.isEmpty() != other.preview.isEmpty()) return if (preview.isEmpty()) 1 else -1
        for (i in 0 until minOf(preview.size, other.preview.size)) {
            val a = preview[i]
            val b = other.preview[i]
            if (a == b) continue
            return when {
                number.matches(a) && number.matches(b) -> numericCompare(a, b)
                number.matches(a) -> -1
                number.matches(b) -> 1
                else -> a.compareTo(b)
            }
        }
        return preview.size.compareTo(other.preview.size)
    }

    private fun numericCompare(a: String, b: String) =
        if (a.length != b.length) a.length.compareTo(b.length) else a.compareTo(b)

    companion object {
        private val number = Regex("[0-9]+")
        private val identifier = Regex("[a-zA-Z0-9-]+")
        private fun normalized(value: String) = value == "0" || !value.startsWith('0')

        fun parse(raw: String): ReleaseVersion? {
            if (raw.length !in 1..128) return null
            val parts = raw.removePrefix("v").split('+', limit = 2)
            if (parts.size == 2 && parts[1].split('.').any { !identifier.matches(it) }) return null
            val core = parts[0].substringBefore('-').split('.')
            if (core.size != 3 || core.any { !number.matches(it) || !normalized(it) }) return null
            val preview = if ('-' in parts[0]) parts[0].substringAfter('-').split('.') else emptyList()
            if (preview.any { !identifier.matches(it) || number.matches(it) && !normalized(it) }) return null
            return ReleaseVersion(core, preview)
        }
    }
}
