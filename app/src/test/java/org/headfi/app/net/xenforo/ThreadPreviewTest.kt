package org.headfi.app.net.xenforo

import org.junit.Assert.*
import org.junit.Test

class ThreadPreviewTest {
    private val rss = ThreadSummary(
        threadId = 15, title = "DAC impressions", url = "${XenForoUrls.BASE}/threads/dac.15/",
        author = "Lee", replyCount = null, viewCount = null, lastPoster = null,
        lastPostTime = null, prefix = null, forumName = null, isSticky = false, isUnread = false
    )
    private val details = rss.copy(
        authorProfileUrl = "${XenForoUrls.BASE}/members/lee.15/",
        authorAvatarUrl = "https://cdn.head-fi.org/avatars/lee.jpg",
        lastPoster = "Maya", lastPosterProfileUrl = "${XenForoUrls.BASE}/members/maya.19/",
        lastPosterAvatarUrl = "https://cdn.head-fi.org/avatars/maya.jpg",
        previewImageUrl = "https://cdn.head-fi.org/gear.jpg"
    )

    @Test fun preservesThePosterFromTheFeed() {
        val result = rss.withPreview(details, null)
        assertEquals(details.authorAvatarUrl, result.authorAvatarUrl)
        assertEquals(details.authorProfileUrl, result.authorProfileUrl)
        assertEquals("Maya", result.lastPoster)
        assertEquals(details.lastPosterAvatarUrl, result.lastPosterAvatarUrl)
        assertEquals(details.previewImageUrl, result.previewImageUrl)
        val recent = rss.copy(author = "Maya").withPreview(details, null)
        assertEquals(details.lastPosterProfileUrl, recent.authorProfileUrl)
        assertEquals(details.lastPosterAvatarUrl, recent.authorAvatarUrl)
    }

    @Test fun neverBorrowsAnUnrelatedAvatarOrCover() {
        assertEquals(rss, rss.withPreview(details.copy(threadId = 16), null))
        assertNull(rss.copy(author = "Jo").withPreview(details, null).authorAvatarUrl)
        val result = rss.copy(previewImageUrl = "https://cdn.head-fi.org/original.jpg").withPreview(details, null)
        assertEquals("https://cdn.head-fi.org/original.jpg", result.previewImageUrl)
    }
}
