package org.headfi.app.ui.native

import org.headfi.app.data.RecentThread
import org.headfi.app.net.xenforo.*
import org.junit.Assert.*
import org.junit.Test

class ThreadReadingTest {
    private val base = XenForoUrls.BASE
    private val thread = "$base/threads/portable.42/"
    private val saved = "$base/threads/old-title.42/page-3#post-315"
    private val history = listOf(RecentThread(saved, "Portable"))
    private val summary = ThreadSummary(
        42, "Portable", thread, "Kim", 10, null, "Max", null, null, null,
        isSticky = false, isUnread = true, unreadUrl = thread + "unread"
    )
    private fun post(id: Int) = ForumPost(
        id, "Kim", null, null, null, null, null, false, emptyList(),
        reactionUrl = "$base/posts/$id/react?reaction_id=1", reactionId = 1,
        profileUrl = "$base/members/kim.42/"
    )
    private val page = ThreadPostsPage("Portable", listOf(post(300), post(315), post(342), post(359)),
        PageNav(), pageUrl = thread, targetPostId = 359)

    @Test fun listRowsResumeAtTheSavedPostBeforeRequestingUnread() {
        assertEquals(saved, summary.readingTarget(history))
        assertEquals(saved, summary.copy(url = thread + "unread").readingTarget(history))
        assertEquals(summary.unreadUrl, summary.readingTarget(emptyList()))
        assertEquals(thread, summary.copy(unreadUrl = null).readingTarget(emptyList()))
        assertEquals(summary.unreadUrl, summary.readingTarget(listOf(RecentThread(
            "$base/threads/portable.43/#post-23", "Other"))))
        assertEquals(summary.unreadUrl, summary.readingTarget(listOf(RecentThread(
            "https://elsewhere.test/threads/something.42/#post-315", "Other"))))
    }

    @Test fun explicitTargetsWinOverResume() {
        for (url in listOf(thread + "post-55", thread + "#post-912", thread + "page-2",
            thread + "latest", "$base/posts/777/")) {
            assertEquals(url, summary.copy(url = url).readingTarget(history))
        }
        assertTrue(nativeDestinationFor(thread + "latest") is NativeDestination.Thread)
    }

    @Test fun unreadBoundaryPrefersSiteAndFallsBackToLastRead() {
        assertEquals(-1, page.firstUnreadIndex(null))
        assertEquals(-1, page.firstUnreadIndex(359))
        assertEquals(2, page.firstUnreadIndex(315))
        assertEquals(0, page.firstUnreadIndex(290))
        val marked = page.copy(posts = page.posts.map { it.copy(isUnread = it.postId == 342) })
        assertEquals(2, marked.firstUnreadIndex(300))
        assertEquals(2, marked.firstUnreadIndex(null))
    }

    @Test fun updateOpensFirstNewPostEvenWhenMultipleArrive() {
        assertEquals(359, page.initialPost(null))
        assertEquals(342, page.initialPost(315))
        assertEquals(359, page.initialPost(400))
    }

    @Test fun doubleTapRequiresAnEligibleSiteActionAndNeverTogglesOff() {
        val item = post(50)
        assertTrue(item.canDoubleTapLike(true, false))
        assertFalse(item.canDoubleTapLike(false, false))
        assertFalse(item.canDoubleTapLike(true, true))
        assertFalse(item.copy(reactionUrl = null).canDoubleTapLike(true, false))
        assertFalse(item.copy(reactionUrl = "$base/posts/51/react").canDoubleTapLike(true, false))
        assertFalse(item.copy(reactionId = 2).canDoubleTapLike(true, false))
        assertFalse(item.copy(reactionUrl = "https://elsewhere.test/posts/50/react").canDoubleTapLike(true, false))
    }

    @Test fun originalPosterMatchesAccountInsteadOfDisplayName() {
        assertTrue(post(56).isStarter("$base/members/old-name.42/"))
        assertFalse(post(57).isStarter("$base/members/kim.18/"))
        assertFalse(post(58).isStarter(null))
        assertTrue(post(59).copy(isFirstPost = true).isStarter(null))
    }
}
