package org.headfi.app.net.xenforo

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.SiteSubmission
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Thread pages retain only the address of the editor. Load the actual controls
 * and any existing draft from a fresh, account-specific GET before composing. */
object ForumReplyParser {
    private const val OUTSIDE_THREAD = SiteFormParser.USER_CONTENT + ", .message--post, .p-body-sidebar"
    private val replyPath = Regex("""/threads/(?:[^/]+\.)?[1-9]\d*/reply/?""")
    private val restricted = Regex(
        """not open for (?:further )?replies|(?:insufficient privileges|no permission) to reply|this thread (?:is|has been) (?:closed|locked)""",
        RegexOption.IGNORE_CASE
    )
    private val editorNames = setOf("message", "message_html")
    private val postLabels = setOf(
        "post reply", "post a reply", "reply", "submit reply", "reply to thread", "send reply", "post message", "post", "submit"
    )
    private val quoteStart = Regex("""\[quote(?:=([^\]]*))?]""", RegexOption.IGNORE_CASE)
    private val quotePost = Regex("""\bpost:\s*(\d+)\b""", RegexOption.IGNORE_CASE)

    internal fun isLocked(doc: Document): Boolean =
        doc.select(".blockStatus-message--locked, .threadStatus--locked, .blockStatus-message, .blockMessage, .block-outer-opposite")
            .any { notice ->
                notice.closest(OUTSIDE_THREAD) == null && (notice.hasClass("blockStatus-message--locked") ||
                    notice.hasClass("threadStatus--locked") || restricted.containsMatchIn(notice.text()))
            }

    internal fun discover(doc: Document, page: String, posts: List<ForumPost>): String? {
        if (editor(doc) != null) return page
        val dedicated = doc.select("a[href*=/reply]").firstNotNullOfOrNull { link ->
            if (link.closest(OUTSIDE_THREAD) != null) return@firstNotNullOfOrNull null
            val url = link.absUrl("href")
            val target = editorLink(url) ?: return@firstNotNullOfOrNull null
            if (replyPath.matches(target.encodedPath) && !target.queryParameterNames.contains("quote") &&
                XenForoUrls.threadId(url) == XenForoUrls.threadId(page)
            ) target.newBuilder().fragment(null).build().toString() else null
        }
        // Per-post quote links also establish that the thread has a reply editor.
        return dedicated ?: XenForoUrls.replyUrl(page).takeIf { posts.any { it.quoteUrl != null } }
    }

    fun parse(html: String, finalUrl: String, requestedUrl: String = finalUrl): SiteForm {
        val requested = editorLink(requestedUrl) ?: invalid()
        val resolved = editorLink(finalUrl) ?: invalid()
        val doc = Jsoup.parse(html, finalUrl)
        if (doc.selectFirst("html")?.attr("data-logged-in") != "true" || isLocked(doc)) invalid()
        val form = editor(doc) ?: invalid()
        // The transport validates the final source and the form action. Check
        // the original request too, so a redirect cannot swap discussions.
        if (SiteSubmission.actionUrl(requestedUrl, form.action) == null) invalid()
        val target = requested.queryParameter("quote")?.toIntOrNull()
        if ("quote" in resolved.queryParameterNames && resolved.queryParameter("quote")?.toIntOrNull() != target) invalid()
        if (target != null) {
            val text = form.fields.single { it.name in editorNames }.value
            val start = quoteStart.find(text) ?: invalid()
            val postId = quotePost.find(start.groupValues[1])?.groupValues?.get(1)
            if (postId != null && postId.toIntOrNull() != target) invalid()
            val bodyStart = start.range.last + 1
            val end = text.indexOf("[/quote]", bodyStart, ignoreCase = true)
            if (end < 0 || text.substring(bodyStart, end).isBlank()) invalid()
        }
        return form
    }

    private fun editorLink(url: String): HttpUrl? {
        if (!XenForoUrls.isSiteUrl(url)) return null
        val link = url.toHttpUrlOrNull() ?: return null
        if (link.queryParameterNames.any { it.startsWith("_xf", true) || it.equals("token", true) }) return null
        if ("quote" in link.queryParameterNames) {
            val id = link.queryParameterValues("quote").singleOrNull()?.toIntOrNull() ?: return null
            if (id <= 0 || !replyPath.matches(link.encodedPath)) return null
        }
        return link
    }

    private fun editor(doc: Document): SiteForm? =
        doc.select("form[action][method=post]").firstNotNullOfOrNull { node ->
            val form = SiteFormParser.fromForumReply(node) ?: return@firstNotNullOfOrNull null
            if (form.csrf.isNullOrBlank()) return@firstNotNullOfOrNull null
            val button = form.submitters.firstOrNull {
                it.label.lowercase() in postLabels && it.name !in editorNames && it.name != "_xfToken"
            } ?: return@firstNotNullOfOrNull null
            // Some editors include a second hidden input with the other body
            // representation. Posting both can replace the new text with a blank.
            val fields = form.fields.filterNot { it.hidden && it.name in editorNames }
            val body = fields.singleOrNull { it.name in editorNames } ?: return@firstNotNullOfOrNull null
            if (!body.editor || body.readOnly || body.conditions.isNotEmpty()) return@firstNotNullOfOrNull null
            form.copy(fields = fields, submitters = listOf(button))
        }

    private fun invalid(): Nothing = throw XenForoParseException("No matching signed-in reply editor")
}
