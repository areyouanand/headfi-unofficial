package org.headfi.app.net.xenforo

import org.jsoup.nodes.Document
import org.headfi.app.webview.SiteLinks

/** Site URLs and the small amount of URL arithmetic the parsers need. */
object XenForoUrls {

    const val BASE = "https://www.head-fi.org"

    /** Head-Fi's curated editorial front page (`hfh_homepage`). */
    const val HOME = "$BASE/"

    private val THREAD_ID = Regex("""/threads/(?:[^/]+\.)?(\d+)(?:/|$)""")
    private val FORUM_ID = Regex("""/forums/(?:[^/]+\.)?(\d+)(?:/|$)""")
    private val POST = Regex("""(?:/posts/|[/#]post-)(\d+)(?=[/?#]|$)""")
    private val THREAD_ROOT = Regex("""^/threads/(?:[^/]+\.)?\d+(?=/|$)""")

    fun threadId(url: String): Int? = THREAD_ID.find(pathOf(url))?.groupValues?.get(1)?.toIntOrNull()

    fun forumId(url: String): Int? = FORUM_ID.find(url)?.groupValues?.get(1)?.toIntOrNull()

    fun isThread(url: String): Boolean = pathOf(url).startsWith("/threads/")

    fun postId(url: String): Int? {
        val anchor = url.substringAfter('#', "")
        val match = POST.matchEntire("#$anchor") ?: POST.find(pathOf(url))
        return match?.groupValues?.get(1)?.toIntOrNull()
    }

    /** Use the real thread path for actions even when opening /unread, /post-N or /page-N. */
    fun threadRoot(url: String): String? {
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val root = THREAD_ROOT.find(uri.rawPath ?: return null)?.value ?: return null
        return "$BASE$root/"
    }

    /** Form actions and private pages may only target Head-Fi itself. */
    fun isSiteUrl(url: String): Boolean = SiteLinks.isSite(url)

    /** `/forums/<slug>.<id>/` — a single forum, not the index. */
    fun isForum(url: String): Boolean = forumId(url) != null

    fun isForumsIndex(url: String): Boolean {
        val path = pathOf(url)
        return path == "/forums" || path == "/forums/"
    }

    /**
     * RSS mirror of a forum page, e.g. `/forums/portable-headphones.4/` →
     * `/forums/portable-headphones.4/index.rss`.
     *
     * Head-Fi does not put these feeds behind Cloudflare's bot challenge, so they
     * are the fallback when the HTML page needs verification. Only real forum
     * pages have one; search, What's New and watched threads do not.
     */
    fun rssFor(url: String): String? {
        if (!isForum(url)) return null
        val forum = Regex("""^(/forums/[^/]+)""").find(pathOf(url))
            ?.groupValues
            ?.get(1)
            ?: return null
        return "$BASE$forum/index.rss"
    }

    /** Latest threads across the whole board; public, no challenge. */
    const val LATEST_THREADS_FEED = "https://www.head-fi.org/forums/-/index.rss"

    /** Canonical permalink for a single post. */
    fun postUrl(postId: Int): String = "$BASE/posts/$postId/"

    /** XenForo's reaction endpoint for a post. */
    fun reactionUrl(postId: Int): String = "$BASE/posts/$postId/react"

    /** `/threads/<slug>.<id>/watch` for the given thread URL. */
    fun watchUrl(threadUrl: String): String = threadAction(threadUrl, "watch")

    /**
     * XenForo's "first unread" route for a thread:
     * `/threads/<slug>.<id>/unread`. Returns null for non-thread URLs.
     */
    fun firstUnreadUrl(threadUrl: String): String? {
        return threadRoot(threadUrl)?.plus("unread")
    }

    /**
     * Builds the URL for an arbitrary page of a list.
     *
     * Query pagers (search) use `?page=N`; everything else uses `/page-N`, which
     * is how XenForo renders forum, thread and alert pagination.
     */
    fun pageUrl(url: String, page: Int): String {
        val target = page.coerceAtLeast(1)
        val cleanUrl = url.substringBefore('#')
        val query = cleanUrl.substringAfter('?', "")
        val root = threadRoot(cleanUrl)
        if (root != null && !query.contains("page=")) {
            return if (target == 1) root else "${root}page-$target"
        }
        if (query.isNotEmpty()) {
            val base = cleanUrl.substringBefore('?')
            val params = query.split('&')
                .filter { it.isNotBlank() && !it.startsWith("page=") }
            val withPage = if (target <= 1) params else params + "page=$target"
            return base + if (withPage.isEmpty()) "" else "?" + withPage.joinToString("&")
        }

        val clean = url.substringBefore('#').substringBefore('?')
            .replace(Regex("""/page-\d+/?$"""), "/")
            .trimEnd('/')
        return if (target <= 1) "$clean/" else "$clean/page-$target"
    }

    /**
     * XenForo's "Stop watching" posts `stop=1` to the same `/watch` route; there
     * is no `/unwatch` endpoint (verified against the live switch-overlay control).
     */
    fun unwatchUrl(threadUrl: String): String = watchUrl(threadUrl)

    private fun threadAction(url: String, action: String): String {
        return threadRoot(url)?.plus(action) ?: "$BASE/threads/"
    }

    fun pathOf(url: String): String = runCatching {
        java.net.URI(url).path.orEmpty()
    }.getOrDefault(url)

    /** `/threads/<slug>.<id>/reply` for the given thread URL. */
    fun replyUrl(threadUrl: String): String = threadAction(threadUrl, "reply")

    fun absolute(url: String): String = when {
        url.isBlank() -> BASE
        url.startsWith("//") -> "https:$url"
        url.startsWith("http://") || url.startsWith("https://") -> url
        url.startsWith("/") -> BASE + url
        else -> "$BASE/$url"
    }
}

/** Pagination for any XenForo list, read from the rendered pager. */
data class PageNav(
    val currentPage: Int = 1,
    val pageCount: Int = 1,
    val previousUrl: String? = null,
    val nextUrl: String? = null,
    val firstUrl: String? = null,
    val lastUrl: String? = null
) {
    val hasPrevious: Boolean get() = previousUrl != null
    val hasNext: Boolean get() = nextUrl != null
    val hasFirst: Boolean get() = firstUrl != null && currentPage > 1
    val hasLast: Boolean get() = lastUrl != null && currentPage < pageCount
}

object PageNavParser {

    fun parse(document: Document): PageNav {
        val current = document.selectFirst(".pageNav-page--current")
            ?.text()
            ?.trim()
            ?.toIntOrNull()
            ?: 1

        val highestVisible = document.select(".pageNav-page")
            .mapNotNull { it.text().trim().toIntOrNull() }
            .maxOrNull()
            ?: current

        val pageCount = maxOf(highestVisible, current)

        // The pager renders "1 … 12 13 14 … 213", so the first and last page
        // links are normally present even when the middle is collapsed.
        val pageLinks = document.select(".pageNav-page a[href]")
            .mapNotNull { link ->
                val number = link.text().trim().toIntOrNull() ?: return@mapNotNull null
                number to absoluteHref(link)
            }
            .toMap()

        val base = baseUrl(document.baseUri())

        val firstUrl = pageLinks[1] ?: base
        val lastUrl = when {
            pageCount <= 1 -> firstUrl
            pageLinks[pageCount] != null -> pageLinks[pageCount]
            // Query-based pagers (search) cannot be rebuilt by appending a path.
            !base.contains('?') -> "${base}page-$pageCount"
            else -> null
        }

        return PageNav(
            currentPage = current,
            pageCount = pageCount,
            previousUrl = link(document, "a.pageNav-jump--prev[href]"),
            nextUrl = link(document, "a.pageNav-jump--next[href]"),
            firstUrl = firstUrl,
            lastUrl = lastUrl
        )
    }

    private fun link(document: Document, selector: String): String? =
        document.selectFirst(selector)
            ?.absUrl("href")
            ?.takeIf { it.isNotBlank() }
            ?: document.selectFirst(selector)
                ?.attr("href")
                ?.takeIf { it.isNotBlank() }
                ?.let(XenForoUrls::absolute)

    private fun absoluteHref(link: org.jsoup.nodes.Element): String =
        XenForoUrls.absolute(
            link.absUrl("href").ifBlank { link.attr("href") }
        )

    /** Strips `/page-N` and any query so a first/last page can be rebuilt. */
    private fun baseUrl(url: String): String {
        if (url.isBlank()) return XenForoUrls.BASE + "/"
        XenForoUrls.threadRoot(url)?.let { return it }
        val path = url.substringBefore('#').substringBefore('?').replace(Regex("""/page-\d+/?$"""), "/")
        return if (path.endsWith("/")) path else "$path/"
    }
}
