package org.headfi.app.net

import android.content.Context
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.net.xenforo.XenForoMarkup
import org.headfi.app.net.xenforo.XenForoUrls
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Head-Fi's public forum list links to /threads/<id>/latest. Request that
 * metadata anonymously and stop before the redirect that opens the post. */
internal class PublicThreadUpdates(
    base: OkHttpClient,
    private val now: () -> Long = System::currentTimeMillis,
    private val userAgent: () -> String = { HeadFiUserAgent.MOBILE_FALLBACK }
) {
    constructor(app: Context) : this(HeadFiHttpClient.get(app), userAgent = { HeadFiUserAgent.mobile(app) })

    // Do not read or save WebView cookies or reuse a signed-in cached response.
    private val client = base.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()
    @Volatile private var retryAt = 0L
    @Volatile private var useListingUntil = 0L

    suspend fun newPostsUrl(page: ThreadPostsPage, checkListing: suspend () -> String? = { null }): String? {
        val nav = page.pageNav
        if (nav.hasNext || nav.currentPage != nav.pageCount || nav.currentPage < 1 || now() < retryAt) return null
        val tail = page.posts.lastOrNull()?.postId?.takeIf { it > 0 } ?: return null
        val original = page.pageUrl?.toHttpUrlOrNull() ?: return null
        val route = threadPage.matchEntire(original.encodedPath) ?: return null
        if (!original.trusted() || route.groupValues[2].ifEmpty { "1" }.toIntOrNull() != nav.currentPage) return null
        val id = route.groupValues[1].toIntOrNull() ?: return null
        if (now() < useListingUntil) return checkListing()
        // Neither the thread title nor any query parameters from the current page leave the app.
        val root = XenForoUrls.BASE + "/threads/$id/"
        val request = (root + "latest").toHttpUrl()
        val first = check(request, id) ?: return null
        // XenForo may canonicalize a numeric URL to a public slug first. Follow
        // only one same-origin, same-thread /latest redirect and nothing else.
        val result = first.canonical?.let { check(it, id) } ?: first
        if (result.verification) {
            // Verification isn't proof of a new post. Prefer the existing What's New
            // list for subsequent checks, without following the thread link.
            useListingUntil = now() + TimeUnit.MINUTES.toMillis(30)
            return checkListing()
        }
        val newer = result.postId ?: return null
        if (newer <= tail || page.posts.any { (it.postId ?: 0) >= newer }) return null
        return root + "post-$newer"
    }

    private data class Latest(val postId: Int? = null, val canonical: HttpUrl? = null, val verification: Boolean = false)

    private suspend fun check(url: HttpUrl, thread: Int): Latest? = suspendCancellableCoroutine { result ->
        val request = Request.Builder().url(url)
            .header("User-Agent", userAgent())
            .header("Cache-Control", "no-store, no-cache")
            .header("Accept", "text/html")
            .build()
        val call = client.newCall(request)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { result.resume(null) }

            override fun onResponse(call: Call, response: Response) {
                val latest = try {
                    response.use { if (result.isActive) inspect(it, thread) else null }
                } catch (_: Exception) {
                    null // A challenge, malformed page or interrupted body is not evidence of a new reply.
                }
                result.resume(latest)
            }
        })
    }

    private fun inspect(response: Response, thread: Int): Latest? {
        val source = response.request.url
        if (response.code == 429 || response.code == 503) {
            val time = now()
            val seconds = response.header("Retry-After")?.toLongOrNull()
            val retry = seconds?.let { time + it.coerceIn(0, 86400) * 1000 }
                ?: response.headers.getDate("Retry-After")?.time ?: time
            retryAt = maxOf(time + TimeUnit.MINUTES.toMillis(5), retry)
            return null
        }
        if (response.isRedirect) {
            val target = response.header("Location")?.let(source::resolve) ?: return null
            if (!target.trusted() || target.host != source.host || target.query != null) return null
            if (target.encodedPath.trimEnd('/') == "/bot/challenge") return Latest(verification = true)
            if (target != source && target.fragment == null &&
                latestPath.matchEntire(target.encodedPath)?.groupValues?.get(1)?.toIntOrNull() == thread
            ) return Latest(canonical = target)
            return postId(target, thread)?.let { Latest(postId = it) }
        }
        // Some layouts serve the public last page directly. Cap decoded data,
        // and only accept a permalink from that thread's final post header.
        if (response.code != 200) return null
        val body = response.body ?: return null
        if (body.source().request(1024L * 1024 + 1)) return null
        val html = body.string()
        if (XenForoMarkup.isChallengePage(html, source.toString())) return Latest(verification = true)
        val doc = Jsoup.parse(html, source.toString())
        if (doc.selectFirst("html[data-template=thread_view][data-logged-in=false]") == null) return null
        doc.selectFirst("link[rel=canonical]")?.let { link ->
            val canonical = source.resolve(link.attr("href")) ?: return null
            if (!canonical.trusted() || threadPage.matchEntire(canonical.encodedPath)
                    ?.groupValues?.get(1)?.toIntOrNull() != thread) return null
        }
        val last = doc.select(".message--post").lastOrNull {
            it.closest(USER_CONTENT) == null
        } ?: return null
        val id = last.select(".message-attribution a[href], .message-header a[href]").asSequence()
            .filter { it.closest(USER_CONTENT) == null }
            .mapNotNull { source.resolve(it.attr("href"))?.let { url -> postId(url, thread) } }
            .distinct().singleOrNull() ?: return null
        if (last.hasAttr("data-content") && last.attr("data-content") != "post-$id") return null
        return Latest(postId = id)
    }

    private fun postId(url: HttpUrl, thread: Int): Int? {
        if (!url.trusted() || url.query != null) return null
        val path = threadPost.matchEntire(url.encodedPath) ?: return null
        if (path.groupValues[1].toIntOrNull() != thread) return null
        val anchor = url.fragment?.let { fragment ->
            postAnchor.matchEntire(fragment)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        }
        val id = path.groupValues[2].takeIf { it.isNotEmpty() } ?: return anchor
        return id.toIntOrNull()?.takeIf { anchor == null || anchor == it }
    }

    private fun HttpUrl.trusted() = XenForoUrls.isSiteUrl(toString()) &&
        pathSegments.none { '/' in it || '\\' in it || it.any(Char::isISOControl) }

    private companion object {
        const val THREAD = """/threads/(?:[^/]+\.)?([1-9]\d*)"""
        const val USER_CONTENT = ".bbWrapper, blockquote, .message-body, .message-signature, .js-userContent, template"
        val threadPage = Regex("""$THREAD(?:/page-([1-9]\d*))?/?""")
        val latestPath = Regex("$THREAD/latest/?")
        val threadPost = Regex("""$THREAD(?:/(?:page-[1-9]\d*|post-([1-9]\d*)))?/?""")
        val postAnchor = Regex("""post-([1-9]\d*)""")
    }
}
