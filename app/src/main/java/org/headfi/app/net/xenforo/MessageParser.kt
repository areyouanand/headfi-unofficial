package org.headfi.app.net.xenforo

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Consume the conversation page and its own controls, never action links inside message bodies. */
internal object MessageParser {
    private const val BASE = "/(?:conversations|direct-messages)"
    private const val NUMBER = "(?:[^/]+\\.)?(\\d+)"
    private val inbox = Regex("$BASE(?:/page-\\d+)?/?")
    private val conversation = Regex("$BASE/$NUMBER(?:/.*)?")
    private val read = Regex("$BASE/$NUMBER(?:/(?:page-\\d+|unread|latest|message-\\d+|last))?/?")
    private val create = Regex("$BASE/(?:add|start)/?")
    private val message = Regex("(?:$BASE/messages?|/conversation-messages)/$NUMBER(?:/.*)?")
    private val anchor = Regex("""(?:conv(?:ersation)?[-_]?message|message|dm)[-_:](\d+)""", RegexOption.IGNORE_CASE)
    private val empty = Regex(
        """(?:no (?:new |unread |starred |matching |direct |private )*(?:conversations|messages|results)|(?:do not|don't) have any (?:conversations|messages)|nothing to display)""",
        RegexOption.IGNORE_CASE
    )
    private val actionLabels = mapOf(
        "star" to "Star", "unstar" to "Unstar", "toggle-star" to "Star",
        "invite" to "Invite members", "invite-users" to "Invite members", "add-participants" to "Invite members",
        "leave" to "Leave conversation", "edit" to "Edit conversation", "edit-title" to "Edit title",
        "mark-unread" to "Mark unread", "mark-read" to "Mark read", "unread-toggle" to "Mark unread",
        "lock" to "Lock", "unlock" to "Unlock", "mute" to "Mute", "unmute" to "Unmute"
    )
    private val entryLabels = mapOf(
        "edit" to "Edit message", "edit-message" to "Edit message", "report" to "Report message", "delete" to "Delete message",
        "react" to "React", "like" to "Like", "bookmark" to "Bookmark"
    )
    private val inlineActions = setOf("star", "unstar", "toggle-star", "mark-read", "mark-unread", "unread-toggle", "mute", "unmute")
    private const val MESSAGE_ROWS = ".message--conversationMessage, .message--conversation, " +
        ".message--directMessage, article.message[data-author], .message[data-content^=conversation-message-]"

    fun parse(
        html: String,
        finalUrl: String,
        requestedUrl: String = finalUrl,
        username: String = ""
    ): MessagePage {
        val path = XenForoUrls.pathOf(finalUrl)
        if (!XenForoUrls.isSiteUrl(finalUrl)) invalid()
        val doc = Jsoup.parse(html, finalUrl)
        val root = doc.selectFirst(".p-body-pageContent") ?: doc
        val who = doc.selectFirst(".p-navgroup-link--user .p-navgroup-linkText").nameOrNull() ?: username
        val template = doc.selectFirst("html")?.attr("data-template").orEmpty()
        if (template in setOf("login", "error", "hfbot_challenge_widget") ||
            doc.selectFirst("html[data-logged-in=false]") != null) invalid()
        val nav = navigation(doc, path)
        return when {
            inbox.matches(path) -> parseInbox(doc, root, nav, finalUrl, who, template)
            read.matches(path) || message.matches(path) -> parseThread(doc, root, nav, finalUrl, requestedUrl, who)
            else -> invalid()
        }
    }

    private fun parseInbox(
        doc: Document, root: Element, nav: PageNav, url: String, who: String, template: String
    ): MessagePage.Inbox {
        val rows = root.select(".structItem--conversation, .structItem--directMessage, .structItem[data-content^=conversation-]")
        val conversations = rows.mapNotNull { row ->
            val title = row.selectFirst(".structItem-title") ?: return@mapNotNull null
            val subject = title.select("a[href]").firstOrNull { it.path()?.let(read::matches) == true }
                .nameOrNull() ?: title.nameOrNull() ?: return@mapNotNull null
            val destination = inboxTarget(row, title) ?: return@mapNotNull null
            val id = threadId(destination) ?: return@mapNotNull null
            val unreadLink = row.select("a[href]").mapNotNull { it.site() }.firstOrNull {
                threadId(it) == id && XenForoUrls.pathOf(it).trimEnd('/').endsWith("/unread")
            }
            val star = threadActions(row, id).firstOrNull { it.label == "Star" || it.label == "Unstar" }
            val starred = row.hasClass("is-starred") || star?.label == "Unstar" ||
                row.selectFirst(".structItem-status--starred, .is-starred, .structItem-status--star.is-active, [aria-pressed=true][href*='/star']") != null
            val latest = row.selectFirst(".structItem-cell--latest")
            val recipients = people(row, ".structItem-parts .username, .structItem-parts a[href*='/members/'], .structItem-cell--main .username")
                .filterNot { it.name.equals(who, true) }
            val fallback = row.attr("data-author").takeIf { it.isNotBlank() && !it.equals(who, true) }
            val participants = recipients.ifEmpty {
                listOfNotNull(fallback?.let { person(row, it) })
            }
            val replies = row.selectFirst(".structItem-cell--meta .pairs dd, .structItem-cell--meta dd")
                .nameOrNull()
            ConversationRow(
                subject = subject,
                url = unreadLink ?: destination,
                people = participants,
                snippet = row.selectFirst(".structItem-snippet, .structItem-description, .contentRow-snippet").nameOrNull(),
                lastAuthor = latest?.selectFirst(".username, a[href*='/members/']").nameOrNull(),
                lastTime = date(latest?.selectFirst("time") ?: row.selectFirst("time")),
                replies = replies,
                unread = row.hasClass("is-unread") || row.hasClass("structItem--unread") ||
                    row.selectFirst(".structItem-status--unread, .unreadLink") != null || unreadLink != null,
                starred = starred,
                starAction = star?.named(if (starred) "Unstar" else "Star")
            )
        }.distinctBy { threadId(it.url) }

        // A new theme or a permission page must not look like an empty inbox.
        if (conversations.isEmpty() && (rows.isNotEmpty() ||
                template !in setOf("conversation_list", "direct_message_list", "conversation_user_list") ||
                root.select(".blockMessage, .block-row, .block-body, .message-body").none { empty.containsMatchIn(it.text()) })
        ) invalid()
        val links = doc.select("a[href]").filterNot { it.inContent() }
        val compose = links.firstOrNull { it.path()?.let(create::matches) == true }?.site()
        val actions = links.mapNotNull { a ->
            val href = a.site() ?: return@mapNotNull null
            when (XenForoUrls.pathOf(href).trimEnd('/')) {
                "/conversations/mark-read", "/direct-messages/mark-read" -> a.action("Mark all read", href)
                else -> null
            }
        }.distinctBy { it.url }
        return MessagePage.Inbox(url, nav, compose, conversations, actions)
    }

    /**
     * The mobile view can use the title itself as an anchor or put the link
     * on a wrapping element, the row, or the start date. Never open an action
     * such as leave/star in place of a conversation.
     */
    private fun inboxTarget(row: Element, title: Element): String? {
        val candidates = sequence {
            yield(title)
            yieldAll(title.select("[href], [data-href]"))
            title.parents().takeWhile { it != row }.forEach { yield(it) }
            yield(row)
            yieldAll(row.select(".structItem-cell--main a[href], .structItem-startDate a[href]"))
            yieldAll(row.select("a[href], [data-href]"))
        }
        return candidates.filterNot { it.inContent() }
            .flatMap { e -> sequenceOf(e.absUrl("href"), e.absUrl("data-href")) }
            .firstOrNull { XenForoUrls.isSiteUrl(it) && read.matches(XenForoUrls.pathOf(it)) }
    }

    private fun parseThread(
        doc: Document, root: Element, nav: PageNav, url: String, requested: String, who: String
    ): MessagePage.Conversation {
        val rows = root.select(MESSAGE_ROWS).filterNot { it.inContent() }
        val entries = rows.mapNotNull { parseEntry(it, who) }
        if (entries.isEmpty()) invalid()
        val id = threadId(url) ?: threadId(requested)
            ?: doc.select("link[rel=canonical], .p-title-pageAction a[href]").firstNotNullOfOrNull {
                it.site()?.let(::threadId)
            }
        val controls = threadActions(doc, id)
        // An unrelated members widget in the sidebar must not be mistaken for
        // recipients of private messages.
        val all = people(doc, ".p-description .username, .conversationRecipients .username, " +
            ".conversationParticipants .username, .block--participants .username, .block--recipients .username")
        val sidebar = doc.select(".p-body-sidebar .block").filter { block ->
            val heading = block.selectFirst(".block-header, .block-minorHeader")?.text().orEmpty()
            heading.contains("participants", true) || heading.contains("recipients", true)
        }.flatMap { people(it, ".username") }
        val participants = (all + sidebar + entries.map { it.sender }).distinctBy { it.name.lowercase() }
        val form = root.select("form[action][method=post]").firstOrNull { form ->
            !form.inContent() && form.absUrl("action").let { action ->
                id != null && XenForoUrls.isSiteUrl(action) && threadId(action) == id &&
                    actionName(action) in setOf("reply", "add-reply", "post-reply") &&
                    form.selectFirst("[name=message], [name=message_html]") != null
            }
        }?.let { SiteFormParser.from(it) }
        val reply = doc.select("a[href]").firstOrNull {
            !it.inContent() && id != null && it.site()?.let { href ->
                threadId(href) == id && actionName(href) == "reply" && !href.contains("quote=")
            } == true
        }?.site()
        val target = target(requested) ?: target(url) ?: if (
            XenForoUrls.pathOf(requested).trimEnd('/').endsWith("/unread")
        ) entries.firstOrNull { it.unread }?.id else null
        val locked = root.selectFirst(".blockStatus-message--locked, .message--locked") != null
        return MessagePage.Conversation(
            url = url, navigation = nav, subject = doc.selectFirst("h1.p-title-value, h1").nameOrNull()
                ?: doc.title().substringBefore(" | ").ifBlank { "Conversation" },
            participants = participants, entries = entries, actions = controls,
            reply = form.takeUnless { locked }, replyUrl = reply.takeUnless { locked }, targetId = target, locked = locked
        )
    }

    private fun parseEntry(row: Element, who: String): MessageEntry? {
        val name = row.attr("data-author").trim().ifEmpty {
            row.selectFirst(".message-name .username, .message-name").nameOrNull() ?: return null
        }
        val header = row.selectFirst(".message-attribution, .message-header")
        val id = sequenceOf(row.attr("data-content"), row.id(), row.selectFirst(".u-anchorTarget")?.id())
            .filterNotNull().firstNotNullOfOrNull { anchor.find(it)?.groupValues?.get(1)?.toLongOrNull() }
            ?: header?.select("a[href]")?.firstNotNullOfOrNull { it.site()?.let(::target) }
        val blocks = PostBodyParser.parse(row.selectFirst(".message-content .bbWrapper, .message-body .bbWrapper, .bbWrapper"))
        val files = row.select(".attachmentList a[href], .message-attachments a[href], .attachment a[href], .attachments a[href]")
            .mapNotNull { a ->
                val href = a.site() ?: return@mapNotNull null
                if (!XenForoUrls.pathOf(href).startsWith("/attachments/")) return@mapNotNull null
                MessageFile(a.nameOrNull() ?: a.attr("title").ifBlank { "Attachment" }, href)
            }.distinctBy { it.url }
        val actions = row.select(".message-actionBar a[href], .actionBar a[href], .message-footer a[href], .message-attribution a[href]")
            .filterNot { it.inContent() }.mapNotNull { anchor ->
                val url = anchor.site() ?: return@mapNotNull null
                if (id == null || messageId(url) != id) return@mapNotNull null
                val label = entryLabels[actionName(url)] ?: return@mapNotNull null
                MessageAction(label, url)
            }.distinctBy { it.label }
        return MessageEntry(
            id = id,
            sender = person(row, name),
            mine = who.isNotBlank() && who.equals(name, true),
            unread = row.hasClass("is-unread") || row.selectFirst(".message-newIndicator") != null,
            time = date(header?.selectFirst("time") ?: row.selectFirst("time")) ?: header?.selectFirst("a").nameOrNull(),
            blocks = blocks, attachments = files, actions = actions
        )
    }

    private fun people(root: Element, selector: String): List<MessagePerson> =
        root.select(selector).filterNot { it.inContent() || it.hasClass("avatar") }
            .mapNotNull { link -> link.nameOrNull()?.let { person(root, it, link) } }
            .distinctBy { it.name.lowercase() }

    private fun person(root: Element, name: String, label: Element? = null): MessagePerson {
        val named = label ?: root.select(".message-name .username, a.username").firstOrNull {
            it.text().trim().equals(name, true) && !it.inContent()
        }
        val profile = named?.closest("a[href]")?.site()?.let(ThreadMedia::profile)
        val avatar = root.select("img.avatar, .avatar img, .message-avatar img").firstOrNull { image ->
            if (image.inContent()) return@firstOrNull false
            val owner = image.closest("a[href]")?.site()?.let(ThreadMedia::profile)
            val alt = image.attr("alt").trim()
            if (profile != null && owner != null) profile.trimEnd('/') == owner.trimEnd('/')
            else alt.equals(name, true) || (alt.isEmpty() && root.attr("data-author").equals(name, true))
        }?.let { image -> ThreadMedia.image(image.absUrl("data-src").ifBlank { image.absUrl("src") }, avatar = true) }
        return MessagePerson(name, profile, avatar)
    }

    private fun threadActions(root: Element, id: Long?): List<MessageAction> {
        if (id == null) return emptyList()
        return root.select("a[href]").filterNot { it.inContent() }.mapNotNull { link ->
            val url = link.site() ?: return@mapNotNull null
            if (threadId(url) != id) return@mapNotNull null
            val action = actionName(url)
            val label = actionLabels[action] ?: return@mapNotNull null
            val hint = listOf(link.text(), link.attr("title"), link.attr("aria-label"))
            val actual = when {
                label == "Star" && hint.any { it.contains("unstar", true) || it.contains("remove star", true) } -> "Unstar"
                action == "unread-toggle" && hint.any { it.contains("mark as read", true) || it.contains("mark read", true) } -> "Mark read"
                else -> label
            }
            link.action(actual, url)
        }.distinctBy { it.label }
    }

    /**
     * A XenForo switch has no form page. Reuse the native form editor for an explicit
     * one-button confirmation only when the server advertises this exact toggle.
     */
    private fun Element.action(label: String, url: String): MessageAction {
        val standard = MessageAction(label, url)
        if (attr("data-xf-click").trim() != "switch" || actionName(url) !in inlineActions ||
            hasAttr("disabled") || attr("aria-disabled") == "true" || closest("form")?.absUrl("action") == url ||
            attr("data-method").let { it.isNotBlank() && !it.equals("post", true) } ||
            (hasAttr("data-url") && absUrl("data-url") != url)
        ) return standard
        val doc = ownerDocument() ?: return standard
        val token = doc.selectFirst("html[data-csrf]")?.attr("data-csrf")?.takeIf(String::isNotBlank)
            ?: return standard
        val form = SiteForm(
            action = url, title = label, sourceUrl = doc.location(), post = true,
            fields = listOf(SiteField("_xfToken", "", "hidden", listOf(token))),
            submitters = listOf(SiteSubmit(label))
        )
        return standard.copy(toggle = form)
    }

    private fun navigation(doc: Document, path: String): PageNav {
        val nav = PageNavParser.parse(doc)
        fun safe(link: String?) = link?.takeIf {
            val target = XenForoUrls.pathOf(it)
            XenForoUrls.isSiteUrl(it) && if (inbox.matches(path)) inbox.matches(target)
            else read.matches(target) && conversation.matchEntire(path)?.groupValues?.get(1) == threadId(it)?.toString()
        }
        return nav.copy(
            firstUrl = safe(nav.firstUrl), previousUrl = safe(nav.previousUrl),
            nextUrl = safe(nav.nextUrl), lastUrl = safe(nav.lastUrl)
        )
    }

    private fun target(url: String): Long? = anchor.find(url.substringAfter('#', ""))?.groupValues?.get(1)?.toLongOrNull()
        ?: messageId(url) ?: anchor.find(XenForoUrls.pathOf(url).substringAfterLast('/'))?.groupValues?.get(1)?.toLongOrNull()

    private fun threadId(url: String) = conversation.matchEntire(XenForoUrls.pathOf(url))?.groupValues?.get(1)?.toLongOrNull()
    private fun messageId(url: String) = message.matchEntire(XenForoUrls.pathOf(url))?.groupValues?.get(1)?.toLongOrNull()
    private fun actionName(url: String) = XenForoUrls.pathOf(url).trimEnd('/').substringAfterLast('/')
    private fun date(time: Element?) = time?.attr("title")?.ifBlank { time.text() }?.trim()?.takeIf { it.isNotBlank() }
    private fun Element?.nameOrNull() = this?.text()?.trim()?.ifEmpty { null }
    private fun Element.site() = absUrl("href").takeIf(XenForoUrls::isSiteUrl)
    private fun Element.path() = site()?.let(XenForoUrls::pathOf)
    private fun Element.inContent() = closest(".bbWrapper, .message-body, .message-userContent, blockquote, .signature, .message-signature") != null
    private fun invalid(): Nothing = throw XenForoParseException("Could not read this conversation page")
}
