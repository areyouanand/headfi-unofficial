package org.headfi.app.data

import org.headfi.app.net.xenforo.ThreadListPage
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.net.xenforo.XenForoUrls

/** Compare the activity row for this discussion, never its title, position or rounded reply count. */
internal fun ThreadListPage.newerPostFor(page: ThreadPostsPage): String? {
    val root = page.pageUrl?.let(XenForoUrls::threadRoot) ?: return null
    val id = XenForoUrls.threadId(root) ?: return null
    val row = threads.firstOrNull { it.threadId == id && XenForoUrls.threadId(it.url) == id } ?: return null
    val latest = row.lastPostUrl?.takeIf(XenForoUrls::isSiteUrl) ?: return null
    val last = page.posts.lastOrNull() ?: return null
    if (XenForoUrls.threadId(latest) != id) return null
    val explicit = XenForoUrls.postId(latest)
    if (explicit != null) {
        return if (explicit > (last.postId ?: return null)) root + "post-$explicit" else null
    }
    val from = last.postedAtEpoch ?: return null
    val to = row.lastPostedAtEpoch ?: return null
    return if (XenForoUrls.pathOf(latest).trimEnd('/').endsWith("/latest") && to > from && from > 0)
        root + "latest" else null
}
