package org.headfi.app.ui.native

import org.headfi.app.net.xenforo.PageNav
import org.headfi.app.net.xenforo.SiteField
import org.headfi.app.net.xenforo.SiteForm
import org.headfi.app.net.xenforo.SiteSubmit
import org.junit.Assert.*
import org.junit.Test

class ReplyControlsTest {
    private val url = "https://www.head-fi.org/conversations/101/"
    private val form = SiteForm(
        url + "add-reply", "Reply", listOf(
            SiteField("message", "", "hidden", listOf("fallback")),
            SiteField("message_html", "Message", "textarea"),
            SiteField("attachment_hash", "", "hidden", listOf("placeholder")),
            SiteField("notify", "", "checkbox", listOf("1"))
        ), listOf(SiteSubmit("Reply")), true, url
    )

    @Test fun blankMessageIgnoresServerDefaults() {
        val blank = form.initial(mapOf("message" to " \n\t "))
        assertFalse(form.protectReply(blank, files = false, pending = false))
        assertFalse(form.protectReply(form.initial(emptyMap()), files = false, pending = false))
    }

    @Test fun protectTextQuotesAndAttachmentsEvenWithoutText() {
        for (value in listOf("New reply", "[QUOTE]Quoted text[/QUOTE]")) {
            val body = form.initial(mapOf("message" to value))
            assertTrue(form.protectReply(body, files = false, pending = false))
        }
        val empty = form.initial(emptyMap())
        assertTrue(form.protectReply(empty, files = true, pending = false))
        assertTrue(form.protectReply(empty, files = false, pending = true))
    }

    @Test fun latestMessageMustReachItsBottomButFooterCanRemainHidden() {
        assertTrue(moreMessagesBelow(5, 4, 490, 500))
        assertTrue(moreMessagesBelow(5, 5, 1300, 500))
        assertTrue(moreMessagesBelow(5, 5, 501, 500))
        assertFalse(moreMessagesBelow(5, 5, 500, 500))
        assertFalse(moreMessagesBelow(5, 6, 800, 500))
    }

    @Test fun latestUsesServerPageBeforeFallingBackToNext() {
        val nav = PageNav(1, 4, nextUrl = url + "page-2", lastUrl = url + "page-4?show=all#old")
        assertEquals(url + "page-4?show=all#latest", nav.latestPageUrl())
        assertEquals(url + "page-2#latest", nav.copy(lastUrl = null).latestPageUrl())
        assertNull(nav.copy(currentPage = 4, nextUrl = null).latestPageUrl())
        assertNull(PageNav().latestPageUrl())
    }
}
