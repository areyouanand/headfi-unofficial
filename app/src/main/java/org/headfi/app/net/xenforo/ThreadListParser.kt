package org.headfi.app.net.xenforo

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Parses any XenForo thread listing: a forum view, "What's New", watched
 * threads, or search results.
 *
 * Distinguishes a genuine empty result from a challenge, login form or
 * unfamiliar markup. Search can mix threads, single posts and other content.
 */
object ThreadListParser {

    fun parse(html: String, baseUrl: String = XenForoUrls.BASE): ThreadListPage {
        val document = Jsoup.parse(html, baseUrl)

        val template = XenForoMarkup.meta(html).template
        val main = document.selectFirst(".p-body-pageContent") ?: document
        val isSearch = template == "search_results" ||
            (template == null && XenForoUrls.pathOf(baseUrl).startsWith("/search/"))
        val rows = main.select(if (isSearch) ".structItem--thread, .contentRow" else ".structItem--thread")
        val threads = rows.mapNotNull { row ->
            if (row.hasClass("structItem--thread")) parseRow(row) else parseSearchRow(row)
        }

        if (threads.isEmpty() && (rows.isNotEmpty() || !isEmptyListing(main, template))) {
            throw XenForoParseException("No thread rows found (template=$template)")
        }

        val forumId = XenForoUrls.forumId(baseUrl)
        val createUrl = if (forumId == null) null else document.select("a[href*='/post-thread']")
            .asSequence().mapNotNull { headFiUrl(it) }.firstOrNull {
                XenForoUrls.forumId(it) == forumId &&
                    XenForoUrls.pathOf(it).trimEnd('/').endsWith("/post-thread")
            }

        return ThreadListPage(
            title = document.selectFirst("h1.p-title-value")?.text()?.trim(),
            threads = threads,
            pageNav = PageNavParser.parse(document),
            postThreadUrl = createUrl
        )
    }

    private fun isEmptyListing(main: Element, template: String?): Boolean {
        if (template !in setOf("search_results", "forum_view", "watched_threads", "whats_new_posts", "find_threads_list")) return false
        return main.select(".blockMessage, .block-row, .block-body, .message-body")
            .any { emptyMessage.containsMatchIn(it.text()) }
    }

    private val emptyMessage = Regex(
        """\b(?:no (?:new |unread |watched |matching |search )*(?:posts|threads|results|matches|content)|(?:aren't|are not) (?:currently )?watching any threads|nothing (?:was )?found)\b""",
        RegexOption.IGNORE_CASE
    )

    private fun headFiUrl(link: Element): String? =
        link.absUrl("href").takeIf(XenForoUrls::isSiteUrl)

    private fun parseRow(row: Element): ThreadSummary? {
        val titleLink = row.select(".structItem-title a[href]")
            .firstOrNull { it.attr("href").contains("/threads/") }
            ?: row.selectFirst(".structItem-title a[href]")
            ?: return null

        val title = titleLink.text().trim()
        if (title.isEmpty()) return null

        val href = headFiUrl(titleLink) ?: return null
        val isUnread = row.hasClass("structItem--unread") ||
            row.hasClass("is-unread") ||
            row.selectFirst(".structItem-iconContainer .unread") != null

        val unreadHref = row.select("a[href]")
            .firstOrNull { link ->
                val candidate = link.attr("href")
                candidate.endsWith("/unread") ||
                    candidate.contains("/unread?") ||
                    link.hasClass("unreadLink")
            }
            ?.let(::headFiUrl)

        val author = ThreadMedia.poster(
            row.selectFirst(".structItem-parts"),
            row.selectFirst(".structItem-cell--icon:not(.structItem-cell--iconEnd), .structItem-cell--main .avatar")
                ?: row.select(".structItem-iconContainer").firstOrNull {
                    it.closest(".structItem-cell--iconEnd, .structItem-cell--latest") == null
                },
            row.attr("data-author")
        )
        val latest = row.selectFirst(".structItem-cell--latest")
        val lastPoster = ThreadMedia.poster(latest, row.selectFirst(".structItem-cell--iconEnd") ?: latest)
        return ThreadSummary(
            threadId = XenForoUrls.threadId(href) ?: idFromDataContent(row),
            title = title,
            url = XenForoUrls.absolute(href),
            author = author.name,
            authorAvatarUrl = author.avatar,
            authorProfileUrl = author.profile,
            previewImageUrl = ThreadMedia.preview(row),
            replyCount = stat(row, "Replies", 0),
            viewCount = stat(row, "Views", 1),
            lastPoster = lastPoster.name,
            lastPosterAvatarUrl = lastPoster.avatar,
            lastPosterProfileUrl = lastPoster.profile,
            lastPostedAtEpoch = latest?.selectFirst("time")?.let { time ->
                time.attr("data-timestamp").toLongOrNull() ?: time.attr("data-time").toLongOrNull()
            },
            lastPostTime = row.selectFirst(".structItem-cell--latest time")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            prefix = row.selectFirst(".structItem-title .label")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            forumName = row.selectFirst(".structItem-parts a[href*='/forums/']")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            isSticky = row.hasClass("is-pinned") || row.hasClass("structItem--sticky"),
            isUnread = isUnread,
            unreadUrl = unreadHref?.let(XenForoUrls::absolute)
                ?: if (isUnread) XenForoUrls.firstUnreadUrl(href) else null,
            lastPostUrl = row.select(".structItem-cell--latest a[href]")
                .asSequence().mapNotNull(::headFiUrl).firstOrNull {
                    XenForoUrls.pathOf(it).startsWith("/posts/") ||
                        (XenForoUrls.isThread(it) && XenForoUrls.threadId(it) == XenForoUrls.threadId(href))
                }
        )
    }

    private fun idFromDataContent(row: Element): Int? =
        Regex("""thread-(\d+)""").find(row.attr("data-content"))?.groupValues?.get(1)?.toIntOrNull()

    /**
     * Search results: `.contentRow` with the thread/post link in the title, the
     * matched text in `.contentRow-snippet`, and the date/forum in the minor row.
     */
    private fun parseSearchRow(row: Element): ThreadSummary? {
        val links = row.select(".contentRow-title a[href]")
        val link = links.firstOrNull {
            val path = XenForoUrls.pathOf(it.attr("href"))
            path.startsWith("/threads/") || path.startsWith("/posts/")
        } ?: links.firstOrNull { !it.hasClass("label") && it.selectFirst(".label") == null }
            ?: return null
        val title = link.text().trim()
        if (title.isEmpty()) return null

        val href = headFiUrl(link) ?: return null
        val snippet = row.selectFirst(".contentRow-snippet")
            ?.text()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        val author = ThreadMedia.poster(
            row.selectFirst(".contentRow-minor:has(.username), .contentRow-minor:has(a[href*='/members/'])"),
            row.selectFirst(".contentRow-figure"),
            row.attr("data-author")
        )
        return ThreadSummary(
            threadId = XenForoUrls.threadId(href),
            title = title,
            url = XenForoUrls.absolute(href),
            author = author.name,
            authorAvatarUrl = author.avatar,
            authorProfileUrl = author.profile,
            previewImageUrl = ThreadMedia.preview(row),
            replyCount = null,
            viewCount = null,
            lastPoster = null,
            lastPostTime = row.selectFirst(".contentRow-minor time, time")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            prefix = row.selectFirst(".contentRow-title .label")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            forumName = row.selectFirst(".contentRow-minor a[href*='/forums/']")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            isSticky = false,
            isUnread = false,
            snippet = snippet
        )
    }

    private fun stat(row: Element, label: String, fallbackIndex: Int): Int? {
        val byLabel = row.select(".structItem-cell--meta .pairs")
            .firstOrNull { it.selectFirst("dt")?.text()?.contains(label, true) == true }
            ?.selectFirst("dd")
            ?.text()
            ?.toCount()

        if (byLabel != null) return byLabel

        return row.select(".structItem-cell--meta dd")
            .getOrNull(fallbackIndex)
            ?.text()
            ?.toCount()
    }

    /**
     * XenForo abbreviates large counts (`1.2K`, `3M`). Returns null for those
     * rather than guessing, so the UI can simply omit the stat.
     */
    private fun String.toCount(): Int? =
        trim().replace(",", "").takeIf { it.all(Char::isDigit) }?.toIntOrNull()
}
