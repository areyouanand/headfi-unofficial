package org.headfi.app.net.xenforo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class XenForoUrlsTest {
    @Test
    fun postLinksAndUnreadRoutesNeverBecomeActionOrPagingBases() {
        val root = "https://www.head-fi.org/threads/a.b.111/"
        for (link in listOf("unread", "post-432", "page-9#post-432", "?foo=bar#post-432")) {
            assertEquals(root + "page-2", XenForoUrls.pageUrl(root + link, 2))
            assertEquals(root + "reply", XenForoUrls.replyUrl(root + link))
            assertEquals(root + "watch", XenForoUrls.watchUrl(root + link))
            assertEquals(root + "unread", XenForoUrls.firstUnreadUrl(root + link))
        }
        assertEquals("https://www.head-fi.org/threads/77/reply", XenForoUrls.replyUrl("/threads/77/"))
    }

    @Test
    fun findsThePostInASearchAlertOrThreadLink() {
        assertEquals(42, XenForoUrls.postId("https://www.head-fi.org/posts/42/"))
        assertEquals(43, XenForoUrls.postId("/threads/slug.42/post-43"))
        assertEquals(44, XenForoUrls.postId("/threads/slug.42/page-2#post-44"))
        assertNull(XenForoUrls.postId("/threads/slug.42/unread"))
        assertNull(XenForoUrls.postId("/search/?url=/posts/45/"))
    }


    @Test
    fun `reads thread and forum ids`() {
        assertEquals(42, XenForoUrls.threadId("https://www.head-fi.org/threads/slug.42/"))
        assertEquals(42, XenForoUrls.threadId("https://www.head-fi.org/threads/slug.42/page-3"))
        assertEquals(4, XenForoUrls.forumId("https://www.head-fi.org/forums/portable.4/"))
        assertNull(XenForoUrls.threadId("https://www.head-fi.org/forums/portable.4/"))
    }

    @Test
    fun `builds the first-unread route`() {
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/unread",
            XenForoUrls.firstUnreadUrl("https://www.head-fi.org/threads/slug.42/")
        )
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/unread",
            XenForoUrls.firstUnreadUrl("https://www.head-fi.org/threads/slug.42/page-7")
        )
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/unread",
            XenForoUrls.firstUnreadUrl("https://www.head-fi.org/threads/slug.42/unread")
        )
        assertNull(XenForoUrls.firstUnreadUrl("https://www.head-fi.org/forums/portable.4/"))
    }

    @Test
    fun `builds page urls for paths`() {
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/",
            XenForoUrls.pageUrl("https://www.head-fi.org/threads/slug.42/page-7", 1)
        )
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/page-5",
            XenForoUrls.pageUrl("https://www.head-fi.org/threads/slug.42/", 5)
        )
        assertEquals(
            "https://www.head-fi.org/forums/portable.4/page-2",
            XenForoUrls.pageUrl("https://www.head-fi.org/forums/portable.4/", 2)
        )
    }

    @Test
    fun `builds page urls for query pagers`() {
        assertEquals(
            "https://www.head-fi.org/search/search?keywords=iem&page=3",
            XenForoUrls.pageUrl("https://www.head-fi.org/search/search?keywords=iem", 3)
        )
        assertEquals(
            "https://www.head-fi.org/search/search?keywords=iem",
            XenForoUrls.pageUrl("https://www.head-fi.org/search/search?keywords=iem&page=3", 1)
        )
    }

    @Test
    fun `builds post, reaction, watch and reply urls`() {
        assertEquals("https://www.head-fi.org/posts/99/", XenForoUrls.postUrl(99))
        assertEquals("https://www.head-fi.org/posts/99/react", XenForoUrls.reactionUrl(99))
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/watch",
            XenForoUrls.watchUrl("https://www.head-fi.org/threads/slug.42/page-2")
        )
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/reply",
            XenForoUrls.replyUrl("https://www.head-fi.org/threads/slug.42/page-2")
        )
    }
}
