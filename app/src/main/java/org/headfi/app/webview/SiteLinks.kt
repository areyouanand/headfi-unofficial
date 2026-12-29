package org.headfi.app.webview

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Explicit trust boundaries for navigation, session reporting and downloads. */
internal object SiteLinks {
    const val HOME = "https://www.head-fi.org/"
    val origins = setOf("https://head-fi.org", "https://www.head-fi.org")

    fun isSite(url: String?): Boolean {
        val parsed = url?.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.port == 443 && parsed.username.isEmpty() &&
            parsed.password.isEmpty() && (parsed.host == "head-fi.org" || parsed.host == "www.head-fi.org")
    }

    fun internalUrl(url: String?): String? {
        val parsed = url?.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        if (parsed.host != "head-fi.org" && !parsed.host.endsWith(".head-fi.org")) return null
        if (parsed.port != (if (parsed.isHttps) 443 else 80)) return null
        return if (parsed.isHttps) url else parsed.newBuilder().scheme("https").port(443).build().toString()
    }

    fun isVerification(url: String?): Boolean =
        isSite(url) && url?.toHttpUrlOrNull()?.encodedPath?.trimEnd('/') == "/bot/challenge"

    fun needsSession(url: String?): Boolean {
        if (!isSite(url)) return false
        return url?.toHttpUrlOrNull()?.pathSegments?.firstOrNull() in
            setOf("login", "two-step", "register", "lost-password", "bot")
    }

    /** Do not repeat actions, form submissions or token URLs during sign-in recovery. */
    fun returnPage(url: String?): String? {
        if (!isSite(url) || needsSession(url)) return null
        val page = url?.toHttpUrlOrNull() ?: return null
        if (page.queryParameterNames.any { it.startsWith("_xf") || it == "token" }) return null
        val segments = page.pathSegments
        if (segments.first() in setOf("direct-messages", "conversation-messages", "conversations")) return null
        if (segments.first() !in setOf(
                "threads", "posts", "forums", "account", "watched",
                "whats-new", "search", "classifieds", "showcase", "members", "articles", "media"
            )
        ) return null
        if (segments.any { it in actions }) return null
        return url
    }

    private val actions = setOf(
        "add", "edit", "reply", "create", "post-listing", "add-listing", "logout", "watch", "unwatch", "react", "delete", "confirm", "report", "ignore",
        "unignore", "follow", "unfollow", "mark-read", "mark-unread", "dismiss", "save"
    )
}

/**
 * After verification or sign-in, the website may send the reader to Home. Keep
 * the original read URL available for an explicit return, never retry a POST.
 */
internal class SessionReturn(initialUrl: String) {
    private var lastPage = SiteLinks.returnPage(initialUrl)
    var destination: String? = null
        private set

    fun visit(url: String) {
        if (SiteLinks.needsSession(url)) {
            destination = lastPage
        } else if (SiteLinks.isSite(url)) {
            if (url.toHttpUrlOrNull()?.encodedPath != "/") destination = null
            lastPage = SiteLinks.returnPage(url)
        }
    }

    fun dismiss() {
        destination = null
    }
}
