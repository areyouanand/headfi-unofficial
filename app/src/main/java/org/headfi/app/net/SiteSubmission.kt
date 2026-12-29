package org.headfi.app.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.xenforo.XenForoMarkup
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.webview.SiteLinks
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

sealed interface Submission {
    data class Accepted(val redirect: String?, val attachmentId: String? = null) : Submission

    /** If the request could already have committed, the editor must guard against duplicates. */
    data class Rejected(val reason: String, val uncertain: Boolean = false) : Submission

    /** A category chooser can return the listing editor. Never submit it automatically. */
    data class NextForm(val url: String, val html: String) : Submission {
        override fun toString() = "NextForm(redacted)"
    }
}

/** Validate destinations independently of the HTML form parser or UI. */
internal object SiteSubmission {
    private val sections = setOf(
        "classifieds", "classified-comments", "classifieds-comments", "members",
        "profile-posts", "profile-post-comments", "conversations", "conversation-messages",
        "direct-messages"
    )
    private val accountActions = setOf(
        "", "account-details", "personal-details", "signature", "avatar", "banner", "preferences", "privacy"
    )
    private val attachmentActions = setOf("upload", "do-upload")
    private const val THREAD = """/threads/(?:[^/]+\.)?[1-9]\d*"""
    private const val FORUM = """/forums/(?:[^/]+\.)?[1-9]\d*"""
    private const val POST = """/posts/[1-9]\d*"""
    private val forumSections = setOf("threads", "forums", "posts", "polls")
    private val createPage = Regex("$FORUM/post-thread/?")
    private val createAction = Regex("$FORUM/(?:post-thread|create-thread)/?")
    private val editPage = Regex("$POST/edit/?")
    private val editAction = Regex("$POST/(?:edit|save)/?")
    private val threadVote = Regex("$THREAD/(?:poll-vote|poll/vote)/?")
    private val pollVote = Regex("""/polls/[1-9]\d*/vote/?""")
    private val replyAction = Regex("$THREAD/add-reply/?")
    private val replyPage = Regex("$THREAD/reply/?")
    private val readThread = Regex("""$THREAD(?:/(?:page-[1-9]\d*|post-[1-9]\d*|unread))?/?""")
    private val readPost = Regex("""/posts/[1-9]\d*/?""")
    private val postAnchor = Regex("""post-[1-9]\d*""")
    private val publicQueries = setOf("/classifieds/filters", "/search/search")
    private val disallowedRedirects = setOf(
        "logout", "delete", "destroy", "react", "watch", "unwatch", "follow", "unfollow",
        "ignore", "unignore", "leave", "mark-read", "mark-unread", "report", "save"
    )

    fun isSupportedAction(url: String): Boolean {
        val target = url.toHttpUrlOrNull() ?: return false
        if (!SiteLinks.isSite(url) || !validPath(target)) return false
        val path = target.pathSegments
        return when (path.first()) {
            "threads" -> isThreadReply(target) || isPollVote(target)
            "forums" -> isCreateThread(target)
            "posts" -> isEditPost(target)
            "polls" -> isPollVote(target)
            "search" -> isPublicQuery(url)
            "account" -> path.getOrElse(1) { "" } in accountActions && path.drop(2).all(String::isEmpty)
            "attachments" -> path.getOrNull(1) in attachmentActions && path.drop(2).all(String::isEmpty)
            else -> path.first() in sections
        }
    }

    /** These two read-only forms are also offered on signed-out pages. */
    fun isPublicQuery(url: String): Boolean = SiteLinks.isSite(url) &&
        url.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') in publicQueries

    internal fun actionUrl(source: String, action: String): HttpUrl? {
        val origin = source.toHttpUrlOrNull() ?: return null
        if (!SiteLinks.isSite(source) || SiteLinks.needsSession(source) || action.isBlank()) return null
        val target = origin.resolve(action) ?: return null
        if (!isSupportedAction(target.toString())) return null
        // A change of slug is harmless. Crossing from one resource or editor to
        // another would publish in a different place from the user's selection.
        if (target.pathSegments.first() in forumSections || origin.pathSegments.first() in forumSections) {
            if (!validPath(origin)) return null
            val from = origin.encodedPath
            val to = target.encodedPath
            val allowed = when {
                isThreadReply(target) -> (readThread.matches(from) || replyPage.matches(from)) &&
                    XenForoUrls.threadId(from) == XenForoUrls.threadId(to)
                isCreateThread(target) -> createPage.matches(from) &&
                    XenForoUrls.forumId(from) == XenForoUrls.forumId(to)
                isEditPost(target) -> editPage.matches(from) && XenForoUrls.postId(from) == XenForoUrls.postId(to)
                isPollVote(target) -> readThread.matches(from) && XenForoUrls.threadId(from) != null &&
                    (pollVote.matches(to) || XenForoUrls.threadId(from) == XenForoUrls.threadId(to))
                isUpload(target) -> readThread.matches(from) || replyPage.matches(from) ||
                    editPage.matches(from) || createPage.matches(from)
                else -> false
            }
            if (!allowed) return null
        }
        return target
    }

    private fun forumEndpoint(target: HttpUrl, allowPrefix: Boolean = false): Boolean =
        SiteLinks.isSite(target.toString()) && validPath(target) && target.fragment == null &&
            target.queryParameterNames.all { key ->
                key == "_xfToken" || (allowPrefix && key == "prefix_id" &&
                    target.queryParameterValues(key).singleOrNull()?.toIntOrNull()?.let { it >= 0 } == true)
            }

    internal fun isThreadReply(target: HttpUrl): Boolean =
        replyAction.matches(target.encodedPath) && XenForoUrls.threadId(target.encodedPath) != null && forumEndpoint(target)

    internal fun isCreateThread(target: HttpUrl): Boolean =
        createAction.matches(target.encodedPath) && XenForoUrls.forumId(target.encodedPath) != null &&
            forumEndpoint(target, allowPrefix = true)

    internal fun isEditPost(target: HttpUrl): Boolean =
        editAction.matches(target.encodedPath) && XenForoUrls.postId(target.encodedPath) != null && forumEndpoint(target)

    internal fun isPollVote(target: HttpUrl): Boolean =
        (threadVote.matches(target.encodedPath) && XenForoUrls.threadId(target.encodedPath) != null ||
            pollVote.matches(target.encodedPath) && target.pathSegments[1].toIntOrNull() != null) && forumEndpoint(target)

    internal fun isUpload(target: HttpUrl) = target.pathSegments.first() == "attachments" &&
        target.pathSegments.getOrNull(1) in attachmentActions

    private fun validPath(url: HttpUrl) = url.pathSegments.none { segment ->
        segment.contains('/') || segment.contains('\\') || segment.any(Char::isISOControl)
    }

    private const val LOGIN = "Sign in or complete verification on Head-Fi, then reload this form."
    private const val UNCERTAIN = "Head-Fi didn’t confirm the change. Check the page before submitting again."
    private const val UPLOAD_FAILED = "Head-Fi didn’t return an attachment. Check the file type and size."

    internal fun unconfirmed(uploading: Boolean = false) =
        Submission.Rejected(if (uploading) UPLOAD_FAILED else UNCERTAIN, uncertain = true)

    internal fun result(
        action: HttpUrl,
        code: Int,
        location: String?,
        body: String,
        uploading: Boolean,
        source: String? = null,
        pollId: Int? = null
    ): Submission {
        val forum = action.pathSegments.first() in forumSections
        if (forum && (uploading || !isSupportedAction(action.toString()))) return unconfirmed(uploading)
        val vote = isPollVote(action)
        if (forum && source != null && actionUrl(source, action.toString()) == null) return unconfirmed()
        val expectedThread = XenForoUrls.threadId(action.encodedPath) ?: if (vote) source?.let(XenForoUrls::threadId) else null
        val addressedPoll = if (action.pathSegments.first() == "polls") action.pathSegments[1].toIntOrNull() else null
        if (addressedPoll != null && pollId != null && addressedPoll != pollId) return unconfirmed()
        val expectedPoll = if (vote) addressedPoll ?: pollId else null
        if (code == 401 || code == 419) return Submission.Rejected(LOGIN)
        if (code == 413) return Submission.Rejected("Head-Fi says this attachment is too large.")
        if (code == 429) return Submission.Rejected("Head-Fi is limiting requests. Please wait before trying again.")
        if (code in 300..399) {
            // Only accept redirects that finish a POST. A 307/308 would replay it.
            if (code !in 301..303 || location.isNullOrBlank()) return unconfirmed(uploading)
            return redirect(action, location, uploading, expectedThread, expectedPoll)
        }
        if (XenForoMarkup.isChallengePage(body, action.toString()) || XenForoMarkup.meta(body).isLoginPage) {
            return Submission.Rejected(LOGIN)
        }
        val text = body.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
        val json = if (text.startsWith('{')) runCatching { JSONObject(text) }.getOrNull() else null
        if (json != null) {
            val error = errorMessage(json.opt("errors")) ?: errorMessage(json.opt("error"))
            if (error != null) return Submission.Rejected(error)
        }
        if (code == 403) return Submission.Rejected("You don’t have permission for that action. Check your sign-in.")
        if (code !in 200..299) return unconfirmed(uploading)
        if (json != null) {
            val status = json.value("status")
            if ((status != null && !status.equals("ok", true) && !status.equals("success", true)) ||
                json.opt("success") == false || json.has("exception")
            ) return errorMessage(json.opt("message"))?.let { Submission.Rejected(it) } ?: unconfirmed(uploading)
            val target = json.value("redirect") ?: json.value("redirectUrl") ?: json.optJSONObject("data")?.value("redirect")
            val html = json.optJSONObject("html")?.value("content") ?: json.value("html")
            val page = html?.let { Jsoup.parse(it, action.toString()) }
            if (page != null) {
                inspect(page, allowNextForm = !forum && !uploading && target == null)?.let { return it }
            }
            if (forum) return forumResult(action, json, target, page, expectedThread, expectedPoll)
            if (target != null) return redirect(action, target, uploading)
            if (uploading) {
                val id = attachmentId(json) ?: page?.let(::attachmentId)
                return if (id != null) Submission.Accepted(null, id) else unconfirmed(uploading)
            }
            if (status != null || json.opt("success") == true) return Submission.Accepted(null)
        }
        if (text.startsWith('<')) {
            val page = Jsoup.parse(text, action.toString())
            inspect(page, allowNextForm = !forum && !uploading)?.let { return it }
            if (forum) return unconfirmed()
            if (uploading) attachmentId(page)?.let { return Submission.Accepted(null, it) }
            if (!uploading && page.selectFirst(".blockMessage--success, .message--success") != null) {
                return Submission.Accepted(null)
            }
        }
        if (!forum && !uploading && code == 204) return Submission.Accepted(null)
        return unconfirmed(uploading)
    }

    /** Match returned resource IDs against both the submitted action and the destination. */
    private fun forumResult(
        action: HttpUrl, json: JSONObject, target: String?, page: Document?, expectedThread: Int?, expectedPoll: Int?
    ): Submission {
        val data = json.optJSONObject("data")
        val post = json.optJSONObject("post") ?: data?.optJSONObject("post")
        val thread = json.optJSONObject("thread") ?: data?.optJSONObject("thread")
        val poll = json.optJSONObject("poll") ?: data?.optJSONObject("poll")
        val parts = listOfNotNull(json, data, post, thread, poll)
        val postId = XenForoUrls.postId(action.encodedPath)
        val forumId = XenForoUrls.forumId(action.encodedPath)
        var reportedPost: Int? = null
        var reportedThread: Int? = null
        var voteRecorded = false
        for (part in parts) {
            val error = errorMessage(part.opt("errors")) ?: errorMessage(part.opt("error"))
            if (error != null) return Submission.Rejected(error)
            if (part.opt("success") == false || part.has("exception")) return unconfirmed()
            for (key in part.keys()) {
                // A bare "id" only has meaning inside its named resource.
                val field = if (key != "id") key else when {
                    part === thread -> "thread_id"
                    part === post -> "post_id"
                    part === poll -> "poll_id"
                    else -> continue
                }
                fun id() = part.opt(key)?.toString()?.toIntOrNull()?.takeIf { it > 0 }
                when (field) {
                    "thread_id", "threadId" -> {
                        val value = id() ?: return unconfirmed()
                        if (expectedThread != null && value != expectedThread) return unconfirmed()
                        if (reportedThread != null && value != reportedThread) return unconfirmed()
                        reportedThread = value
                    }
                    "post_id", "postId" -> {
                        val value = id() ?: return unconfirmed()
                        if (postId != null && value != postId) return unconfirmed()
                        if (reportedPost != null && value != reportedPost) return unconfirmed()
                        reportedPost = value
                    }
                    "poll_id", "pollId" -> if (expectedPoll != null && id() != expectedPoll) return unconfirmed()
                    "node_id", "nodeId", "forum_id", "forumId" ->
                        if (forumId != null && id() != forumId) return unconfirmed()
                    "voted", "hasVoted", "has_voted" -> if (isPollVote(action)) {
                        if (part.opt(key) != true) return unconfirmed()
                        voteRecorded = true
                    }
                }
            }
        }
        if (target != null) {
            val result = redirect(action, target, false, expectedThread ?: reportedThread, expectedPoll)
            val linkedPost = (result as? Submission.Accepted)?.redirect?.let(XenForoUrls::postId)
            return if (linkedPost != null && reportedPost != null && linkedPost != reportedPost) unconfirmed() else result
        }
        if (json.value("status") == null && json.opt("success") != true) return unconfirmed()
        if (isCreateThread(action)) {
            val id = reportedThread ?: return unconfirmed()
            return Submission.Accepted("${XenForoUrls.BASE}/threads/$id/")
        }
        if (isPollVote(action)) {
            if (voteRecorded || page != null && confirmedPoll(page, expectedPoll)) return Submission.Accepted(null)
            return unconfirmed()
        }
        val id = reportedPost ?: page?.let { fragmentPostId(it, expectedThread ?: reportedThread) } ?: return unconfirmed()
        if (postId != null && postId != id) return unconfirmed()
        return Submission.Accepted(XenForoUrls.postUrl(id))
    }

    private fun confirmedPoll(page: Document, expectedPoll: Int?): Boolean {
        val block = page.select(".block--poll").singleOrNull() ?: return false
        if (block.closest(".bbWrapper, .message--post, blockquote, .js-userContent") != null) return false
        val id = block.attr("data-poll-id").ifBlank { block.id().removePrefix("poll-") }
        if (expectedPoll != null && id.toIntOrNull() != expectedPoll) return false
        return block.selectFirst(".pollResult.is-voted, .pollResult-voted, .pollResult [data-voted=true]") != null
    }

    /** XenForo quick reply can return the rendered post in html.content instead of a redirect. */
    private fun fragmentPostId(page: Document, threadId: Int?): Int? {
        if (page.selectFirst("html[data-template], .p-body, .p-nav, form[action*='/add-reply']") != null) return null
        val post = page.select(".message--post").singleOrNull() ?: return null
        if (post.closest(".bbWrapper, blockquote, .message-body, .message-signature, .js-userContent") != null) return null
        if (threadId != null && post.hasAttr("data-thread-id") && post.attr("data-thread-id").toIntOrNull() != threadId) return null
        return sequenceOf(post.attr("data-content"), post.id().removePrefix("js-"))
            .filter { postAnchor.matches(it) }.map { it.removePrefix("post-") }
            .plus(post.attr("data-post-id")).mapNotNull { it.toIntOrNull()?.takeIf { id -> id > 0 } }
            .distinct().singleOrNull()
    }

    private fun inspect(page: Document, allowNextForm: Boolean): Submission? {
        val template = page.selectFirst("html")?.attr("data-template")
        if (template in setOf("login", "login_two_step", "hfbot_challenge_widget") ||
            page.selectFirst("form[action*='/login/'] input[type=password], #challenge-form") != null
        ) return Submission.Rejected(LOGIN)
        val error = page.selectFirst(".blockMessage--error, .formRow--error .formRow-explain, .input-error, .js-error:not(:empty)")
        if (error != null || template == "error") {
            return Submission.Rejected(error?.text()?.take(260)?.ifBlank { null } ?: "Head-Fi rejected this form.")
        }
        if (!allowNextForm) return null
        // Ignore navigation, searches, and generic lists with a reply box. Only
        // a dedicated, supported follow-up form can continue the flow.
        val form = page.select("form[action]").firstOrNull {
            it.attr("method").equals("post", true) && isSupportedAction(it.absUrl("action")) &&
                it.closest(".bbWrapper, blockquote, .message-body, .profilePost-body, .js-userContent, " +
                    ".message-signature, .p-nav, .p-footer, .p-body-sidebar") == null
        }
        if (form != null && page.selectFirst(".message--post, .message--conversationMessage") == null) {
            return Submission.NextForm(page.baseUri(), page.outerHtml())
        }
        return null
    }

    private fun redirect(
        action: HttpUrl, location: String, uploading: Boolean, expectedThread: Int? = null, expectedPoll: Int? = null
    ): Submission {
        val next = action.resolve(location) ?: return unconfirmed(uploading)
        val url = next.toString()
        if (SiteLinks.needsSession(url)) return Submission.Rejected(LOGIN)
        if (!SiteLinks.isSite(url) || !validPath(next) ||
            next.pathSegments.any { it in disallowedRedirects } ||
            next.queryParameterNames.any { it.startsWith("_xf", true) || it.equals("token", true) }
        ) return unconfirmed(uploading)
        if (uploading) return unconfirmed(uploading)
        if (action.pathSegments.first() in forumSections) {
            if (next.query != null) return unconfirmed()
            val thread = readThread.matches(next.encodedPath)
            if (!thread && !readPost.matches(next.encodedPath)) return unconfirmed()
            if (thread && expectedThread != null && XenForoUrls.threadId(url) != expectedThread) return unconfirmed()
            val anchor = next.fragment
            if (isPollVote(action)) {
                if (!thread || expectedThread == null) return unconfirmed()
                if (anchor != null && anchor != "poll" && (expectedPoll == null || anchor != "poll-$expectedPoll")) {
                    return unconfirmed()
                }
            } else {
                if (isCreateThread(action) && !thread) return unconfirmed()
                if (anchor != null && !postAnchor.matches(anchor)) return unconfirmed()
                val pathPost = XenForoUrls.postId(next.encodedPath)
                if (pathPost != null && pathPost != XenForoUrls.postId(url)) return unconfirmed()
                if (isEditPost(action) && XenForoUrls.postId(url) != XenForoUrls.postId(action.encodedPath)) return unconfirmed()
            }
        }
        return Submission.Accepted(url)
    }

    private fun JSONObject.value(key: String) = (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

    private fun errorMessage(value: Any?, depth: Int = 0): String? {
        if (depth > 3) return "Head-Fi rejected this form."
        return when (value) {
            is String -> Jsoup.parseBodyFragment(value).text().trim().take(260).ifEmpty { null }
            is JSONArray -> (0 until value.length()).firstNotNullOfOrNull { errorMessage(value.opt(it), depth + 1) }
            is JSONObject -> value.keys().asSequence().firstNotNullOfOrNull { errorMessage(value.opt(it), depth + 1) }
            null, false, JSONObject.NULL -> null
            else -> "Head-Fi rejected this form."
        }
    }

    private fun attachmentId(json: JSONObject): String? {
        val data = json.optJSONObject("data")
        val attachment = json.optJSONObject("attachment") ?: json.optJSONArray("attachments")?.optJSONObject(0)
            ?: data?.optJSONObject("attachment")
        return sequenceOf(json, data, attachment).filterNotNull().flatMap {
            sequenceOf(it.opt("attachment_id"), it.opt("attachmentId"))
        }.plus(attachment?.opt("id")).firstNotNullOfOrNull { positiveId(it?.toString()) }
    }

    private fun attachmentId(page: Document): String? {
        val item = page.selectFirst("[data-attachment-id], [data-content^=attachment-], input[name=attachment_id]")
            ?: return null
        return positiveId(item.attr("data-attachment-id"))
            ?: positiveId(item.attr("data-content").removePrefix("attachment-"))
            ?: positiveId(item.attr("value"))
    }

    private fun positiveId(value: String?) = value?.toLongOrNull()?.takeIf { it > 0 }?.toString()
}
