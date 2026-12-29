package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Read both the original link and the final URL after XenForo's post/unread redirects. */
object ThreadPostsParser {
    fun parse(
        html: String,
        baseUrl: String = XenForoUrls.BASE,
        requestedUrl: String = baseUrl
    ): ThreadPostsPage {
        val doc = Jsoup.parse(html, baseUrl)
        val meta = XenForoMarkup.meta(html)
        val messages = doc.select(".message--post").ifEmpty { doc.select(".message") }
        val canonical = doc.selectFirst("link[rel=canonical]")?.siteHref()
        val root = sequenceOf(
            baseUrl, canonical, requestedUrl,
            doc.selectFirst(".message-attribution a[href*='/threads/']")?.siteHref(),
            doc.selectFirst(".pageNav a[href*='/threads/']")?.siteHref(),
            doc.selectFirst(".p-title-pageAction a[href*='/threads/']")?.siteHref()
        ).filterNotNull().mapNotNull(XenForoUrls::threadRoot).firstOrNull()
        val pager = PageNavParser.parse(doc)
        val current = if (doc.selectFirst(".pageNav-page--current") != null) pager.currentPage else {
            sequenceOf(baseUrl, canonical, requestedUrl).filterNotNull()
                .mapNotNull { PAGE.find(it)?.groupValues?.get(1)?.toIntOrNull() }
                .firstOrNull() ?: 1
        }
        val pageUrl = root?.let { XenForoUrls.pageUrl(it, current) }
        val nav = pager.copy(
            currentPage = current,
            pageCount = maxOf(pager.pageCount, current, if (pager.hasNext) current + 1 else current),
            firstUrl = root ?: pager.firstUrl,
            lastUrl = if (pager.pageCount <= current) null else pager.lastUrl
        )
        val loggedIn = doc.selectFirst("html")?.attr("data-logged-in") == "true"
        val locked = ForumReplyParser.isLocked(doc)
        val canReply = loggedIn && !locked
        val reactions = ReactionCatalog.read(doc, loggedIn)
        val posts = messages.mapNotNull { parsePost(it, root, canReply, reactions) }
        if (posts.isEmpty()) {
            throw XenForoParseException("No posts found (template=${meta.template})")
        }

        // Don't confuse the nav's "Watched threads" link or URLs inside a member's post
        // with controls rendered for the current thread.
        val watch = doc.select("a[href*='/watch'], a[href*='/unwatch']").firstOrNull { anchor ->
            val href = anchor.siteHref() ?: return@firstOrNull false
            anchor.closest(".message") == null &&
                root != null && XenForoUrls.threadRoot(href) == root &&
                XenForoUrls.pathOf(href).trimEnd('/').substringAfterLast('/') in setOf("watch", "unwatch")
        }
        val endpoint = root?.let(XenForoUrls::watchUrl)
        val explicitId = XenForoUrls.postId(requestedUrl) ?: XenForoUrls.postId(baseUrl)
        val target = explicitId ?: when (XenForoUrls.pathOf(requestedUrl).trimEnd('/').substringAfterLast('/')) {
            "unread" -> posts.firstOrNull { it.isUnread }?.postId
            "latest" -> posts.lastOrNull()?.postId
            else -> null
        }

        return ThreadPostsPage(
            title = title(doc),
            posts = posts,
            pageNav = nav,
            csrfToken = meta.csrf,
            isWatching = watch?.let {
                it.attr("href").contains("/unwatch") || it.text().contains("Unwatch", true)
            } == true,
            watchUrl = endpoint,
            unwatchUrl = endpoint,
            pageUrl = pageUrl,
            targetPostId = target,
            loggedIn = loggedIn,
            poll = pageUrl?.let { parseThreadPoll(doc, it) },
            pollTitle = doc.select(".block--poll .block-header, .pollBlock, .pollResult")
                .firstOrNull { it.closest(SiteFormParser.USER_CONTENT + ", .message, .message--post, .p-body-sidebar") == null }
                ?.text()?.take(120)?.ifBlank { "Thread poll" },
            replyLocked = locked,
            replyUrl = if (canReply && pageUrl != null) {
                ForumReplyParser.discover(doc, pageUrl, posts)
            } else null
        )
    }

    private fun title(document: Document): String? =
        document.selectFirst("h1.p-title-value")?.text()?.trim()?.ifBlank { null }
            ?: document.title().substringBefore(" | ").trim().ifBlank { null }

    private fun parsePost(element: Element, root: String?, canReply: Boolean, reactions: ReactionCatalog): ForumPost? {
        val author = element.attr("data-author").trim()
            .ifBlank { element.selectFirst(".message-name .username")?.text()?.trim().orEmpty() }
        if (author.isEmpty()) return null

        val header = element.selectFirst(".message-header, .message-attribution")
        val links = header?.select("a[href]").orEmpty().filter {
            it.siteHref()?.let(XenForoUrls::postId) != null
        }
        val permalink = links.firstOrNull { NUMBER.containsMatchIn(it.text()) } ?: links.firstOrNull()
        val postId = sequenceOf(
            element.attr("data-content"), element.id(),
            element.selectFirst(".message-anchor[id]")?.id()
        ).filterNotNull().mapNotNull { POST.find(it)?.groupValues?.get(1)?.toIntOrNull() }
            .firstOrNull() ?: permalink?.siteHref()?.let(XenForoUrls::postId)
        val postNumber = header?.let { NUMBER.find(it.text())?.value }
        val body = element.selectFirst(".message-content .bbWrapper") ?: element.selectFirst(".bbWrapper")
        val actions = element.select(
            ".message-actionBar a[href], .actionBar a[href], .message-attribution a[href], " +
                ".reactionsBar a[href], .message-footer a[href], a.actionBar-action--reply[href]"
        ).mapNotNull { anchor ->
            val url = anchor.siteHref() ?: return@mapNotNull null
            if (anchor.closest(SiteFormParser.USER_CONTENT) != null) return@mapNotNull null
            anchor to url
        }
        val postPath = "/posts/$postId/"
        val reaction = reactions.forPost(element, postId, actions)
        // A post ID alone does not imply permission to quote it. Use the
        // supplied reply action, allowing slugless links to the same thread.
        val threadId = root?.let(XenForoUrls::threadId)
        val quoteUrl = if (canReply && threadId != null) actions.firstNotNullOfOrNull { (anchor, url) ->
            val link = url.toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
            if (!REPLY.matches(link.encodedPath) || XenForoUrls.threadId(url) != threadId) {
                return@firstNotNullOfOrNull null
            }
            if (link.queryParameterNames.any { it.startsWith("_xf", true) || it.equals("token", true) }) {
                return@firstNotNullOfOrNull null
            }
            val targets = link.queryParameterValues("quote")
            val target = targets.singleOrNull()?.toIntOrNull()
            when {
                target != null && target > 0 && (postId == null || target == postId) -> url
                targets.isEmpty() && postId != null && anchor.hasClass("actionBar-action--reply") ->
                    link.newBuilder().addQueryParameter("quote", postId.toString()).build().toString()
                else -> null
            }
        } else null
        val siteActions = buildMap {
            for ((anchor, url) in actions) {
                val path = XenForoUrls.pathOf(url).trimEnd('/')
                val label = when (path) {
                    postPath + "edit" -> "Edit post"
                    postPath + "reactions" -> "View reactions"
                    postPath + "report" -> "Report post"
                    postPath + "bookmark" -> anchor.attr("title").ifBlank { "Bookmark" }
                    else -> continue
                }
                put(label, url)
            }
        }
        // The custom mobile header uses text plus schema.org metadata, not <time>.
        // Don't pick up a member's "last seen" or a timestamp inside a quote.
        val time = header?.selectFirst("time") ?: element.select("time").firstOrNull {
            it.closest(".message-cell--user, .bbWrapper, .uaLastSeenBlock") == null
        }
        val published = element.selectFirst("meta[itemprop=datePublished], meta[itemprop=dateCreated]")
            ?.attr("content")?.trim()
        val dateText = time?.text()?.trim()?.ifBlank { null }
            ?: header?.selectFirst("a")?.text()?.trim()?.takeIf {
                it.isNotEmpty() && it.length <= 80 && !NUMBER.containsMatchIn(it) && it.any(Char::isDigit)
            }
        val summary = element.select(".reactionsBar .reactionsBar-link")
            .firstOrNull { it.closest(SiteFormParser.USER_CONTENT) == null }?.text()?.trim()
        val blocks = PostBodyParser.parse(body).toMutableList()
        if (element.selectFirst(".attachmentList, .message-attachments, .attachment, .attachments") != null) {
            blocks += PostBlock.SiteContent("View attachments on Head-Fi")
        }
        return ForumPost(
            postId = postId,
            author = author,
            avatarUrl = element.selectFirst(".message-cell--user img.avatar, .message-avatar img")
                ?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }
                ?.takeIf { it.startsWith("https://") },
            authorTitle = element.selectFirst(".message-userTitle")?.text()?.trim()?.ifBlank { null },
            timestamp = dateText,
            postNumber = postNumber,
            permalink = permalink?.siteHref() ?: postId?.let(XenForoUrls::postUrl),
            isFirstPost = element.hasClass("message--firstPost") || postNumber == "#1",
            blocks = blocks,
            reactionUrl = reaction?.url,
            reactionId = reaction?.primary?.id,
            reactionLabel = reaction?.primary?.label,
            reactionChoices = reaction?.choices.orEmpty(),
            viewerReactionId = reaction?.selectedId,
            hasReacted = reaction?.active == true || summary?.let { YOU.containsMatchIn(it) } == true,
            reactionCount = ReactionSummary.countFrom(summary),
            postedAtEpoch = time?.attr("data-timestamp")?.toLongOrNull()
                ?: time?.attr("data-time")?.toLongOrNull()
                ?: time?.attr("datetime")?.let(::parseDateTime)
                ?: published?.let(::parseDateTime),
            quoteUrl = quoteUrl,
            profileUrl = element.selectFirst(
                ".message-name a[href*='/members/'], .message-cell--user a[href*='/members/']"
            )?.siteHref(),
            isUnread = element.hasClass("is-unread") || element.hasClass("message--unread") ||
                element.selectFirst(".message-newIndicator, .message-attribution .is-unread") != null,
            siteActions = siteActions
        )
    }

    private fun Element.siteHref(): String? = absUrl("href").takeIf(XenForoUrls::isSiteUrl)

    private fun parseDateTime(raw: String): Long? {
        val normalized = raw.replace(Regex("""([+-]\d{2})(\d{2})$"""), "$1:$2")
        return runCatching { java.time.OffsetDateTime.parse(normalized).toEpochSecond() }.getOrNull()
    }

    private val NUMBER = Regex("""#[0-9][0-9,]*""")
    private val POST = Regex("""post-(\d+)""")
    private val REPLY = Regex("""/threads/(?:[^/]+\.)?\d+/reply/?""")
    private val PAGE = Regex("""/page-(\d+)(?:[/?#]|$)""")
    private val YOU = Regex("""\bYou\b""")
}
