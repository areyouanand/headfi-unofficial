package org.headfi.app.data

import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.webview.SiteLinks

data class RecentThread(val url: String, val title: String)

/** Store a stable post link, never a session-dependent /unread redirect. */
internal fun List<RecentThread>.record(post: RecentThread): List<RecentThread> {
    val id = XenForoUrls.threadId(post.url) ?: return this
    if (!SiteLinks.isSite(post.url) || XenForoUrls.postId(post.url) == null) return this
    return listOf(post) + filterNot { XenForoUrls.threadId(it.url) == id }.take(11)
}
