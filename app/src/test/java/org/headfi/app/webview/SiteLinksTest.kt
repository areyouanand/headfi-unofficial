package org.headfi.app.webview

import org.headfi.app.util.DownloadAndShareHelper
import org.junit.Assert.*
import org.junit.Test

class SiteLinksTest {
    @Test fun imageDownloadNamesHandleAttachmentsAndServerTypes() {
        val files = DownloadAndShareHelper
        assertEquals("image/webp", files.imageType("https://www.head-fi.org/attachments/gear.webp"))
        assertEquals("image/jpeg", files.imageType("https://www.head-fi.org/attachments/gear-jpg.456/?full=1"))
        assertNull(files.imageType("https://www.head-fi.org/attachments/doc.pdf"))
        assertEquals("gear.webp", files.typedName("gear.bin", "image/webp"))
        assertEquals("gear.jpg", files.typedName("gear.png", "image/jpeg"))
        assertEquals("photo.jpeg", files.typedName("folder/photo.jpeg", "image/jpeg"))
        assertEquals("doc.pdf", files.typedName("../doc.pdf", "application/pdf"))
    }

    private val page = "https://www.head-fi.org/threads/example.10/page-2#post-35"

    @Test fun sessionUpdatesAreRestrictedToTheMainSite() {
        assertTrue(SiteLinks.isSite(page))
        assertTrue(SiteLinks.isSite("https://head-fi.org/account/"))
        assertFalse(SiteLinks.isSite("https://cdn.head-fi.org/photo.jpg"))
        assertFalse(SiteLinks.isSite("http://www.head-fi.org/"))
        assertFalse(SiteLinks.isSite("https://www.head-fi.org:8443/"))
        assertFalse(SiteLinks.isSite("https://head-fi.org.example/"))
    }

    @Test fun internalNavigationUpgradesOldLinksWithoutLosingThePost() {
        assertEquals(page, SiteLinks.internalUrl(page.replace("https:", "http:")))
        assertEquals(page, SiteLinks.internalUrl(page))
        assertNull(SiteLinks.internalUrl("https://examplehead-fi.org/"))
        assertNull(SiteLinks.internalUrl("https://head-fi.org@example.org/"))
        assertNull(SiteLinks.internalUrl("https://example.org@www.head-fi.org/"))
        assertNull(SiteLinks.internalUrl("file:///photo.jpg"))
        assertNull(SiteLinks.internalUrl("javascript:void(0)"))
    }

    @Test fun verificationKeepsTheOriginalDestinationUntilNavigationFinishes() {
        val recovery = SessionReturn(page)
        recovery.visit("https://www.head-fi.org/bot/challenge?example")
        assertEquals(page, recovery.destination)
        recovery.visit("https://www.head-fi.org/")
        assertEquals(page, recovery.destination)
        recovery.visit(page)
        assertNull(recovery.destination)
    }

    @Test fun embeddedFormsCanReturnAfterTwoStepLoginOrDismissThePrompt() {
        val recovery = SessionReturn(SiteLinks.HOME)
        recovery.visit(page)
        recovery.visit("https://www.head-fi.org/login/")
        recovery.visit("https://www.head-fi.org/login/two-step")
        assertEquals(page, recovery.destination)
        recovery.dismiss()
        assertNull(recovery.destination)
    }

    @Test fun recoverySkipsActionsAndAuthenticationPages() {
        assertNull(SiteLinks.returnPage("https://www.head-fi.org/login/"))
        assertNull(SiteLinks.returnPage("https://www.head-fi.org/threads/example.10/watch"))
        assertNull(SiteLinks.returnPage("https://www.head-fi.org/account/?_xfToken=value"))
        assertNull(SiteLinks.returnPage("https://www.head-fi.org/posts/12/react"))
        assertNull(SiteLinks.returnPage("https://example.org/threads/example.10/"))
    }

    @Test fun downloadNamesAreConfinedToOneFile() {
        assertEquals("review.pdf", DownloadAndShareHelper.safeName("../../review.pdf"))
        assertEquals("image.jpg", DownloadAndShareHelper.safeName("folder\\image.jpg"))
        assertEquals("photo.png", DownloadAndShareHelper.safeName("photo\u202e.png"))
        assertEquals("Head-Fi download", DownloadAndShareHelper.safeName(".."))
    }

    @Test fun originalModeDoesNotRestyleOrHideControls() {
        val original = HeadFiScripts.page(dark = true, black = true, blockAds = true, original = true)
        assertFalse(original.contains("!important"))
        assertFalse(original.contains("remember"))
        assertTrue(original.contains("style.remove()"))
        assertTrue(original.contains("window.top !== window"))
    }
}
