package org.headfi.app.net.xenforo

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser

/**
 * Parses XenForo's RSS thread feeds.
 *
 * These feeds are important for one reason: **Head-Fi's RSS endpoints are not
 * behind the Cloudflare bot challenge**, while the HTML pages are. On a fresh
 * install with no `cf_clearance` cookie the app can therefore still fill a forum
 * with its latest threads instead of showing an empty "verify" screen.
 *
 * The trade-off is a summary: the 30–50 newest threads, no stickies, no
 * pagination. [ThreadListPage.isPartial] marks it so the UI can say so.
 */
object RssThreadListParser {

    fun parse(xml: String, baseUrl: String): ThreadListPage {
        val document = Jsoup.parse(xml, baseUrl, Parser.xmlParser())

        val threads = document.select("item, entry").mapNotNull(::parseItem)
        if (threads.isEmpty()) {
            throw XenForoParseException("No items in RSS feed")
        }

        return ThreadListPage(
            title = document.selectFirst("channel > title, feed > title")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            threads = threads,
            pageNav = PageNav(),
            isPartial = true
        )
    }

    private fun parseItem(item: Element): ThreadSummary? {
        val link = item.selectFirst("link")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: item.selectFirst("link[rel=alternate][href], link[href]:not([rel])")?.absUrl("href")
            ?: return null
        val title = item.selectFirst("title")?.text()?.trim() ?: return null
        if (title.isEmpty() || link.isEmpty()) return null

        val absolute = XenForoUrls.absolute(link)
        val author = item.selectFirst("author")
        val profile = author?.selectFirst("uri")?.text()
            ?: item.selectFirst("author[href], dc|creator[href]")?.attr("href")
        val avatar = author?.selectFirst("avatar, img")

        return ThreadSummary(
            threadId = threadId(item, absolute),
            title = title,
            url = absolute,
            author = creator(item),
            authorProfileUrl = ThreadMedia.profile(profile),
            authorAvatarUrl = avatar?.takeIf { ThreadMedia.visible(it, avatar = true) }?.let {
                ThreadMedia.image(it.absUrl("src").ifBlank { it.absUrl("url") }.ifBlank { it.text() }, avatar = true)
            },
            previewImageUrl = preview(item, absolute),
            replyCount = null,
            viewCount = null,
            lastPoster = null,
            lastPostTime = item.selectFirst("pubDate, published, updated")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            prefix = null,
            forumName = item.selectFirst("category")
                ?.text()
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            isSticky = false,
            isUnread = false
        )
    }

    private fun preview(item: Element, baseUrl: String): String? {
        // RSS may carry XML media elements, escaped HTML, CDATA, or Atom XHTML.
        // Only inspect this item. An image from another entry would be misleading.
        for (media in item.select("media|thumbnail[url], media|content[url], enclosure[url], link[rel=enclosure][href]")) {
            if (!ThreadMedia.visible(media)) continue
            val type = media.attr("type").lowercase()
            if (type.isNotEmpty() && !type.startsWith("image/")) continue
            val medium = media.attr("medium")
            if (medium.isNotEmpty() && medium != "image") continue
            val url = media.absUrl("url").ifBlank { media.absUrl("href") }
            if (type.isEmpty() && medium.isEmpty() && media.normalName() != "media:thumbnail" &&
                !imageFile.containsMatchIn(url)) continue
            ThreadMedia.image(url)?.let { return it }
        }
        for (tag in listOf("content:encoded", "content", "description", "summary")) {
            val body = item.children().firstOrNull { it.normalName() == tag } ?: continue
            if (body.childrenSize() > 0) {
                ThreadMedia.preview(body)?.let { return it }
            } else {
                val html = body.wholeText()
                if (html.contains("<img", ignoreCase = true)) {
                    ThreadMedia.preview(Jsoup.parseBodyFragment(html, baseUrl))?.let { return it }
                }
            }
        }
        return null
    }

    private val imageFile = Regex("""\.(jpe?g|png|webp|avif|gif)(?:[?#]|$)""", RegexOption.IGNORE_CASE)

    private fun creator(item: Element): String? {
        // XenForo writes both `<dc:creator>Name</dc:creator>` and an RSS
        // `<author>email@example.com (Name)</author>`.
        item.selectFirst("dc|creator")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        item.selectFirst("author > name")?.text()?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }

        val author = item.selectFirst("author")?.ownText()?.trim().orEmpty()
        return Regex("""\(([^)]+)\)\s*$""").find(author)
            ?.groupValues
            ?.get(1)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: author.takeIf { it.isNotEmpty() && '@' !in it }
    }

    private fun threadId(item: Element, url: String): Int? =
        Regex("""urn:xenforo:thread:(\d+)""")
            .find(item.selectFirst("guid")?.text().orEmpty())
            ?.groupValues
            ?.get(1)
            ?.toIntOrNull()
            ?: XenForoUrls.threadId(url)
}
