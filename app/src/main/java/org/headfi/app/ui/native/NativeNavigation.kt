package org.headfi.app.ui.native

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.setValue
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.net.xenforo.ForumWriteParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.webview.SiteLinks

/**
 * A screen the app renders natively. Anything not listed here stays in the
 * website. Authentication and site-specific features remain accessible there.
 */
sealed interface NativeDestination {
    val url: String

    data class Market(override val url: String) : NativeDestination
    data class Member(override val url: String) : NativeDestination
    data class Messages(override val url: String) : NativeDestination
    data class Form(override val url: String, val prefill: Map<String, String> = emptyMap()) : NativeDestination

    data class Home(
        override val url: String = XenForoUrls.BASE + "/"
    ) : NativeDestination

    data class Forums(
        override val url: String = "${XenForoUrls.BASE}/forums/"
    ) : NativeDestination

    /** A forum view, "What's New", watched threads or search results. */
    data class ThreadList(
        override val url: String,
        val title: String = ""
    ) : NativeDestination

    data class Thread(
        override val url: String,
        val title: String = "",
        val starterProfile: String? = null,
        /** A live update should land on the first new post on the returned page. */
        val afterPostId: Int? = null
    ) : NativeDestination

    /** Only the form GET and display context belong in navigation, never the draft or token. */
    data class ForumReply(
        override val url: String,
        val title: String = "",
        val participants: List<String> = emptyList()
    ) : NativeDestination {
        override fun toString() = "ForumReply"
    }

    data class Alerts(
        override val url: String = "${XenForoUrls.BASE}/account/alerts"
    ) : NativeDestination
}

/**
 * Maps a Head-Fi URL onto a native screen, or returns `null` when the page needs
 * the WebView.
 *
 * Unknown forms and pages without native renderers remain on the website.
 */
private val marketplace = setOf("classifieds", "classified-comments", "classifieds-comments")
private val profiles = setOf("members", "profile-posts", "profile-post-comments")
private val conversations = setOf("conversations", "direct-messages", "conversation-messages")
private val accountEditors = setOf("account-details", "personal-details", "avatar", "banner", "signature")
private val formActions = setOf(
    "add", "post", "create", "start", "edit", "edit-title", "edit-listing", "add-listing", "post-listing",
    "edit-message", "reply", "quote", "add-reply", "add-comment", "comment", "post-comment", "post-reply",
    "filters", "delete", "undelete", "close", "reopen", "bump", "mark-sold", "mark-closed", "mark-available",
    "watch", "unwatch", "report", "react", "bookmark", "follow", "unfollow", "ignore", "unignore",
    "star", "unstar", "toggle-star", "mark-read", "mark-unread", "read", "unread-toggle", "leave",
    "invite", "invite-users", "mute", "unmute", "like", "add-participants", "lock", "unlock", "upload", "edit-avatar", "edit-banner", "give-feedback"
)
private val threadPath = Regex("""/threads/(?:[^/]+\.)?\d+(?:/(?:page-\d+|unread|latest|post-\d+))?""")
private val replyPath = Regex("""/threads/(?:[^/]+\.)?\d+/reply""")
private val forumPath = Regex("""/forums/(?:[^/]+\.)?\d+(?:/page-\d+)?""")
private val postPath = Regex("""/posts/\d+""")
private val searchPath = Regex("""/search/(?:search|\d+)""")
private val alertsPath = Regex("""/account/alerts(?:/page-\d+)?""")
private val watchedPath = Regex("""/watched/threads(?:/page-\d+)?""")
private val latestPath = Regex("""/whats-new/posts(?:/\d+)?(?:/page-\d+)?""")

fun nativeDestinationFor(url: String): NativeDestination? {
    if (!SiteLinks.isSite(url)) return null
    val http = url.toHttpUrlOrNull() ?: return null
    val path = http.encodedPath.trimEnd('/')
    // Only route pages we can render completely enough for reading. Site forms,
    // filter dialogs, popovers and future URLs remain in the real website.
    if (http.queryParameterNames.any { it.startsWith("_xf") || it == "token" }) return null
    val first = http.pathSegments.first()
    val action = path.substringAfterLast('/')
    if (first in conversations || first in marketplace || first in profiles) {
        if (action in formActions) return NativeDestination.Form(url)
        return when {
            first in conversations -> NativeDestination.Messages(url)
            first in profiles || path.startsWith("/classifieds/member-feedback/") -> NativeDestination.Member(url)
            else -> NativeDestination.Market(url)
        }
    }
    return when {
        path == "/account" || first == "account" && action in accountEditors -> NativeDestination.Form(url)
        path == "/search/member" -> NativeDestination.ThreadList(url, "Member posts")
        path.startsWith("/search/") && (http.queryParameter("search_type") == "hfc_listing" ||
            http.queryParameter("t") == "hfc_listing") -> NativeDestination.Market(url)
        path.isEmpty() && http.query == null -> NativeDestination.Home(url)
        path == "/forums" -> NativeDestination.Forums(url)
        alertsPath.matches(path) -> NativeDestination.Alerts(url)
        ForumWriteParser.isCreate(url) || ForumWriteParser.isEdit(url) -> NativeDestination.ForumReply(url)
        replyPath.matches(path) && http.queryParameterNames.all { it == "quote" } &&
            (http.query == null || http.queryParameterValues("quote").singleOrNull()?.toIntOrNull()?.let { it > 0 } == true) ->
            NativeDestination.ForumReply(url)
        threadPath.matches(path) || postPath.matches(path) -> NativeDestination.Thread(url)
        forumPath.matches(path) -> NativeDestination.ThreadList(url)
        latestPath.matches(path) -> NativeDestination.ThreadList(url, "What's new")
        watchedPath.matches(path) -> NativeDestination.ThreadList(url, "Watched threads")
        searchPath.matches(path) && (path != "/search/search" || !http.queryParameter("keywords").isNullOrBlank()
            || !http.queryParameter("c[users]").isNullOrBlank()) ->
            NativeDestination.ThreadList(url, "Search results")
        else -> null
    }
}

/**
 * Back/forward stack for native screens. Mirrors the WebView's own history so
 * the bottom bar's Back and Forward buttons behave the same in both modes.
 */
@Stable
class NativeNavigator(initial: NativeDestination = NativeDestination.Home()) {

    private val positions = object : LinkedHashMap<String, LazyListState>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LazyListState>?) = size > 32
    }

    fun listState(url: String): LazyListState = positions.getOrPut(url) { LazyListState() }

    private val entries = mutableStateListOf(initial)
    private var index by mutableIntStateOf(0)

    val current: NativeDestination get() = entries[index]

    val canGoBack: Boolean get() = index > 0

    val canGoForward: Boolean get() = index < entries.lastIndex

    fun open(destination: NativeDestination) {
        if (destination == current) return
        // Explicit visits (including "First post") resolve their own target.
        // Back and Forward retain the existing list position.
        if (destination is NativeDestination.Thread) positions.remove(destination.url)
        while (entries.lastIndex > index) {
            entries.removeAt(entries.lastIndex)
        }
        entries.add(destination)
        if (entries.size > 80) entries.removeAt(0)
        index = entries.lastIndex
    }

    /** Submitted editors must not return via Back or Forward. */
    fun completeForm(destination: NativeDestination?) {
        if (current is NativeDestination.Form || current is NativeDestination.ForumReply) {
            while (entries.lastIndex >= index && entries.size > 1) entries.removeAt(entries.lastIndex)
            if (index == 0) entries[0] = NativeDestination.Home() else index--
        }
        if (destination != null && destination.url != current.url) open(destination)
    }

    /** Replaces the whole stack, e.g. when a bottom-bar section is tapped. */
    fun reset(destination: NativeDestination) {
        if (entries.size == 1 && current == destination) return
        entries.clear()
        entries.add(destination)
        index = 0
    }

    fun back(): Boolean {
        if (!canGoBack) return false
        index -= 1
        return true
    }

    fun forward(): Boolean {
        if (!canGoForward) return false
        index += 1
        return true
    }

    /** Returns false when the URL is not a native screen. */
    fun openUrl(url: String): Boolean {
        val destination = nativeDestinationFor(url) ?: return false
        open(destination)
        return true
    }
}
