package org.headfi.app.net.xenforo

import org.headfi.app.net.xenforo.MemberPageParser.action
import org.headfi.app.net.xenforo.MemberPageParser.link
import org.headfi.app.net.xenforo.MemberPageParser.plain
import org.headfi.app.net.xenforo.MemberPageParser.portrait
import org.jsoup.nodes.Element

/** Profile conversations, contributions and activity use different XenForo row templates. */
internal object MemberUpdates {
    private const val POSTS = ".message--simple, .message--profilePost, [data-content^=profile-post-], .js-profilePost"
    private const val COMMENTS = ".comment, .js-comment, [data-content^=profile-post-comment-]"
    private const val ROWS = ".contentRow, .structItem, .newsFeed-item, .activityRow"
    private const val SIGNATURE = ".memberAbout-signature, .message-signature, .signature"

    fun parse(main: Element): List<MemberUpdate> {
        val rows = main.select("$POSTS, $ROWS, $SIGNATURE").filter { row ->
            row.closest(".memberHeader, .p-body-sidebar, .bbWrapper, .comment") == null &&
                row.parent()?.closest("$POSTS, $ROWS, $SIGNATURE") == null
        }
        val updates = rows.mapNotNull { row ->
            when {
                row.`is`(POSTS) -> post(row, false)
                row.`is`(SIGNATURE) -> richSection(row, "Signature")
                else -> activity(row)
            }
        }
        val about = main.select(".memberAbout .bbWrapper, .memberAbout .bbCodeBlock-content, .block-row > .bbWrapper")
            .filter {
                it.closest("$POSTS, $ROWS, $SIGNATURE, dl") == null && it.parent()?.closest(".bbWrapper") == null
            }.mapNotNull {
                val title = it.closest(".block-row")?.selectFirst(".block-textHeader")?.plain()
                    ?: it.closest(".block-container")?.selectFirst(".block-header, .block-minorHeader")?.plain()
                richSection(it, title ?: "About")
            }
        return (updates + about).distinct()
    }

    private fun richSection(element: Element, title: String): MemberUpdate? {
        val blocks = PostBodyParser.parse(element.selectFirst(".bbWrapper") ?: element)
        return if (blocks.isEmpty()) null else MemberUpdate(title, null, null, null, blocks)
    }

    private fun author(row: Element): MemberCard? {
        val name = row.selectFirst(".message-name .username, .comment-user .username, .contentRow-main .username, .username")
        val avatar = row.selectFirst("a.avatar[href]")
        val link = ThreadMedia.profile(name?.closest("a[href]")?.link())
            ?: ThreadMedia.profile(avatar?.link()) ?: return null
        val text = name?.plain() ?: row.attr("data-author").ifBlank { avatar?.attr("title") ?: "" }
        return MemberCard(text.ifBlank { "Member" }, link, portrait(row))
    }

    private fun post(row: Element, comment: Boolean): MemberUpdate? {
        val content = row.selectFirst(".message-body .bbWrapper, .comment-content .bbWrapper, .bbWrapper, .message-body, .comment-content")
        val blocks = PostBodyParser.parse(content)
        val timestamp = row.selectFirst(".message-attribution time, .comment-date time, time")
        val url = timestamp?.closest("a[href]")?.link()
            ?: row.selectFirst(".message-attribution a[href*='/profile-posts/']")?.link()
        val actions = row.select(".actionBar a[href], .comment-actions a[href], .message-footer a[href]")
            .filter { it.closest(".bbWrapper") == null && (comment || it.closest(COMMENTS) == null) }
            .mapNotNull { a ->
                val href = a.link() ?: return@mapNotNull null
                val path = XenForoUrls.pathOf(href)
                when {
                    path.endsWith("/comment") -> MemberLink("Comment", href, form = true)
                    path.endsWith("/comments") -> MemberLink("All comments", href)
                    else -> action(a, url)
                }
            }.distinctBy { it.url }
        val comments = if (comment) emptyList() else row.select(COMMENTS).filter {
            it.parent()?.closest(COMMENTS) == null
        }.mapNotNull { post(it, true) }
        val reply = if (comment) null else row.select("form[action]").firstOrNull {
            val path = XenForoUrls.pathOf(it.absUrl("action")).trimEnd('/')
            path.startsWith("/profile-posts/") && path.endsWith("/comment") && it.closest(".bbWrapper") == null
        }?.let(SiteFormParser::from)
        if (blocks.isEmpty() && comments.isEmpty()) return null
        val feedback = row.hasClass("message--feedback")
        val title = if (feedback) row.select(".message-attribution li").filter {
            it.selectFirst("a, time") == null
        }.mapNotNull { it.plain() }.joinToString(" · ").ifEmpty { null } else null
        val listing = if (feedback) row.select(".message-attribution a[href*='/classifieds/']").firstOrNull {
            it.selectFirst("time") == null
        }?.let { a -> a.link()?.let { MemberLink(a.plain() ?: "Listing", it) } } else null
        return MemberUpdate(
            title, if (feedback) null else url, author(row), timestamp?.plain(), blocks,
            listOfNotNull(listing) + actions, comments, reply
        )
    }

    private fun activity(row: Element): MemberUpdate? {
        val main = row.selectFirst(".contentRow-main, .structItem-cell--main") ?: row
        val heading = main.selectFirst(".contentRow-title, .structItem-title, .newsFeed-itemTitle")
        val title = heading?.plain() ?: main.clone().apply {
            select(".contentRow-snippet, .contentRow-minor, .contentRow-lesser, .bbWrapper, .actionBar, time").remove()
        }.plain()
        val target = (heading ?: main).select("a[href]").firstNotNullOfOrNull { a ->
            a.link()?.takeIf {
                val path = XenForoUrls.pathOf(it)
                path.startsWith("/threads/") || path.startsWith("/posts/") ||
                    path.startsWith("/profile-posts/") || path.startsWith("/classifieds/") ||
                    path.startsWith("/showcase/") || path.startsWith("/articles/")
            }
        }
        val body = main.selectFirst(".contentRow-snippet, .bbWrapper, .contentRow-lesser, .structItem-snippet")
        val blocks = PostBodyParser.parse(body)
        if (title == null && blocks.isEmpty()) return null
        return MemberUpdate(title, target, author(row), row.selectFirst("time")?.plain(), blocks)
    }
}
