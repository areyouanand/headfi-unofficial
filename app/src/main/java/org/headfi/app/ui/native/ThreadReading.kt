package org.headfi.app.ui.native

import org.headfi.app.data.RecentThread
import org.headfi.app.net.xenforo.ForumPost
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.net.xenforo.ThreadSummary
import org.headfi.app.net.xenforo.XenForoUrls

/** Only ordinary thread rows resume. A post, search hit, page or menu choice is an explicit target. */
internal fun ThreadSummary.readingTarget(history: List<RecentThread>): String {
    val root = XenForoUrls.threadRoot(url) ?: return url
    if (!XenForoUrls.isSiteUrl(url) || '#' in url || '?' in url) return url
    val path = XenForoUrls.pathOf(url).trimEnd('/')
    val base = XenForoUrls.pathOf(root).trimEnd('/')
    if (path != base && path != "$base/unread") return url
    return history.lastReadIn(root)?.url ?: unreadUrl ?: url
}

internal fun List<RecentThread>.lastReadIn(threadUrl: String): RecentThread? {
    val id = XenForoUrls.threadId(threadUrl) ?: return null
    return firstOrNull { item ->
        XenForoUrls.threadId(item.url) == id && XenForoUrls.postId(item.url) != null &&
            nativeDestinationFor(item.url) is NativeDestination.Thread
    }
}

/** Hold the boundary still for this visit, even as the reader advances its local bookmark. */
internal fun ThreadPostsPage.firstUnreadIndex(previous: Int?): Int {
    val reported = posts.indexOfFirst { it.isUnread }
    if (reported >= 0) return reported
    if (previous == null) return -1
    return posts.indexOfFirst { (it.postId ?: 0) > previous }
}

internal fun ThreadPostsPage.initialPost(afterPostId: Int?): Int? {
    if (afterPostId != null) {
        posts.firstOrNull { (it.postId ?: 0) > afterPostId }?.postId?.let { return it }
    }
    return targetPostId
}

internal fun ForumPost.isStarter(starterProfile: String?): Boolean {
    if (isFirstPost) return true
    fun String.memberId() = XenForoUrls.pathOf(this).trimEnd('/').substringAfterLast('/').substringAfterLast('.').toLongOrNull()
    val starter = starterProfile?.memberId() ?: return false
    return starter > 0 && starter == profileUrl?.memberId()
}

/** The gesture is add-only, and only available where the server actually offered a Like. */
internal fun ForumPost.canDoubleTapLike(signedIn: Boolean, reacted: Boolean): Boolean {
    val url = reactionUrl ?: return false
    return signedIn && postId != null && !reacted && XenForoUrls.isSiteUrl(url) &&
        XenForoUrls.pathOf(url).trimEnd('/') == "/posts/$postId/react" && (reactionId == null || reactionId == 1)
}
