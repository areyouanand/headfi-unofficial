package org.headfi.app

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.headfi.app.data.RecentThread
import org.headfi.app.data.record
import org.headfi.app.model.BottomBarItem
import org.headfi.app.net.xenforo.XenForoUrls.BASE
import org.headfi.app.ui.components.fitHomeTitle
import org.headfi.app.ui.components.searchTarget
import org.headfi.app.ui.components.visibleDockHeight
import org.headfi.app.ui.native.NativeDestination
import org.headfi.app.ui.native.NativeNavigator
import org.headfi.app.ui.native.nativeDestinationFor
import org.junit.Assert.*
import org.junit.Test

class NavigationTest {
    @Test fun titleFitsActualGlyphWidthsAndKeepsTheLargestFittingSize() {
        assertEquals(24, fitHomeTitle(488) { it * 15 })
        assertEquals(24, fitHomeTitle(360) { it * 15 })
        assertEquals(23, fitHomeTitle(359) { it * 15 })
    }

    @Test fun narrowHeadersKeepTheNameAtLargeTextScales() {
        assertEquals(16, fitHomeTitle(328) { it * 20 })
        assertEquals(10, fitHomeTitle(130) { it * 20 })
    }

    @Test fun reselectDistinguishesRootsFromNestedPagesAndActions() {
        assertTrue(BottomBarItem.HOME.isRootPage(BASE))
        assertTrue(BottomBarItem.FORUMS.isRootPage("$BASE/forums/#start"))
        assertTrue(BottomBarItem.CLASSIFIEDS.isRootPage("$BASE/classifieds/"))
        assertTrue(BottomBarItem.CONVERSATIONS.isRootPage("$BASE/conversations"))
        assertFalse(BottomBarItem.FORUMS.isRootPage("$BASE/threads/best.10/"))
        assertFalse(BottomBarItem.CLASSIFIEDS.isRootPage("$BASE/classifieds/?order=price"))
        assertFalse(BottomBarItem.CONVERSATIONS.isRootPage("$BASE/conversations/test.63/"))
        assertFalse(BottomBarItem.REFRESH.isRootPage(BASE))
    }

    @Test fun dockSpacingTracksVisiblePixels() {
        assertEquals(0, visibleDockHeight(324, 0f))
        assertEquals(162, visibleDockHeight(324, .5f))
        assertEquals(324, visibleDockHeight(324, 1f))
        assertEquals(370, visibleDockHeight(370, 1f))
        assertEquals(0, visibleDockHeight(0, 1f))
    }

    @Test fun readingRoutes() {
        listOf("/threads/amp.71/", "/threads/71/page-2#post-300", "/posts/300/",
            "/threads/amp.71/unread", "/threads/amp.71/post-300").forEach {
            assertEquals(it, NativeDestination.Thread(BASE + it), nativeDestinationFor(BASE + it))
        }
        assertTrue(nativeDestinationFor("$BASE/forums/") is NativeDestination.Forums)
        assertTrue(nativeDestinationFor("$BASE/forums/amps.3/page-2") is NativeDestination.ThreadList)
        assertTrue(nativeDestinationFor("$BASE/search/200/?page=2") is NativeDestination.ThreadList)
        assertTrue(nativeDestinationFor("$BASE/account/alerts/page-2") is NativeDestination.Alerts)
    }

    @Test fun nativeWriteRoutesOnlyAcceptSafeFormLinks() {
        listOf("/forums/amp.32/post-thread", "/forums/amp.32/post-thread?prefix_id=4", "/posts/3/edit").forEach {
            assertEquals(NativeDestination.ForumReply(BASE + it), nativeDestinationFor(BASE + it))
        }
    }

    @Test fun formsAndUnknownPagesStayOnSite() {
        listOf("/threads/amp.71/add-reply", "/threads/amp.71/reply?quote=-2", "/posts/3/edit?_xfToken=bad", "/posts/4/delete",
            "/threads/amp.71/watch", "/threads/amp.71/vote", "/threads/amp.71/?_xfToken=abc",
            "/forums/amp.32/post-thread?_xfToken=bad", "/forums/amp.32/mark-read", "/search/", "/search/search",
            "/register/", "/account/alerts/mark-read", "/account/bookmarks",
            "/showcase/", "/account/preferences", "/articles/",
            "/whats-new/", "/help/", "/unknown/")
            .forEach { assertNull(it, nativeDestinationFor(BASE + it)) }
    }

    @Test fun onlyReplyGetsAndSinglePostQuotesOpenTheEditor() {
        val url = "$BASE/threads/amp.71/reply"
        for (link in listOf(url, "$url?quote=3", "$BASE/threads/71/reply/")) {
            assertEquals(NativeDestination.ForumReply(link), nativeDestinationFor(link))
        }
        for (query in listOf("quote=0", "quote=2&quote=3", "_xfToken=x", "quote=x", "other=3")) {
            assertNull(nativeDestinationFor("$url?$query"))
        }
    }

    @Test fun completedAndCancelledRepliesNeverReappearViaHistory() {
        val thread = NativeDestination.Thread("$BASE/threads/amp.71/")
        val editor = NativeDestination.ForumReply(thread.url, "Test thread")
        val nav = NativeNavigator(thread)
        nav.open(editor)
        nav.completeForm(null)
        assertEquals(thread, nav.current)
        assertFalse(nav.canGoForward)
        val post = NativeDestination.Thread(thread.url + "post-300")
        nav.open(editor)
        nav.completeForm(post)
        assertEquals(post, nav.current)
        assertTrue(nav.back())
        assertEquals(thread, nav.current)
        assertTrue(nav.forward())
        assertEquals(post, nav.current)
    }

    @Test fun routeMemberActivityAndListingSearch() {
        listOf("/classifieds/", "/classifieds/categories/full-size.2", "/classifieds/dac.33/",
            "/classifieds/comments/401", "/search/931/?q=amp&t=hfc_listing").forEach {
            assertTrue(it, nativeDestinationFor(BASE + it) is NativeDestination.Market)
        }
        listOf("/members/", "/members/sam.10/about", "/members/sam.10/classifieds-feedback",
            "/classifieds/member-feedback/sam.10", "/profile-posts/122/").forEach {
            assertTrue(it, nativeDestinationFor(BASE + it) is NativeDestination.Member)
        }
        listOf("/conversations/", "/conversations/test.11/unread", "/direct-messages/21/",
            "/conversations/messages/12", "/conversation-messages/4").forEach {
            assertTrue(it, nativeDestinationFor(BASE + it) is NativeDestination.Messages)
        }
        listOf("/members/name.50/follow", "/conversations/add?to=Sam&title=IEM",
            "/conversations/1/invite", "/classifieds/filters", "/classifieds/listing.32/edit",
            "/account/avatar").forEach {
            assertTrue(it, nativeDestinationFor(BASE + it) is NativeDestination.Form)
        }
        assertNull(nativeDestinationFor("$BASE/conversations/add?_xfToken=hidden"))
    }

    @Test fun externalPagesCannotBecomeNative() {
        listOf("https://elsewhere.test/threads/amp.71/", "http://www.head-fi.org/forums/",
            "https://head-fi.org.test/forums/", "https://www.head-fi.org@elsewhere.test/",
            "file:///threads/123/", "javascript:void(0)").forEach { assertNull(it, nativeDestinationFor(it)) }
    }

    @Test fun searchRoundTrip() {
        val term = "Écouteurs A&B + #4"
        val url = searchTarget("  $term  ", true).toHttpUrl()
        assertEquals(term, url.queryParameter("keywords"))
        assertEquals("1", url.queryParameter("c[title_only]"))
        assertTrue(nativeDestinationFor(url.toString()) is NativeDestination.ThreadList)
        assertEquals("$BASE/search/", searchTarget(" ", false))
        assertEquals("$BASE/posts/2/", searchTarget("$BASE/posts/2/", false))
        assertEquals("www.head-fi.org", searchTarget("https://other.test", false).toHttpUrl().host)
    }

    @Test fun progressFollowsThreadAcrossPagesAndIsBounded() {
        var history = emptyList<RecentThread>()
        repeat(15) { i -> history = history.record(RecentThread("$BASE/threads/gear.$i/#post-3", "Topic $i")) }
        val newest = RecentThread("$BASE/threads/gear.9/page-3#post-45", "New name")
        history = history.record(newest)
        assertEquals(12, history.size)
        assertEquals(newest, history.first())
        assertEquals(1, history.count { it.url.contains("gear.9/") })
        assertEquals(history, history.record(RecentThread("$BASE/threads/gear.9/unread", "Old")))
        assertEquals(history, history.record(RecentThread("https://test.invalid/threads/gear.20/#post-2", "Bad")))
    }
}
