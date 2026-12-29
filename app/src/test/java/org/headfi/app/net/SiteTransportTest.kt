package org.headfi.app.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteTransportTest {
    private val site = "https://www.head-fi.org"
    private val source = "$site/conversations/add?to=member#compose"
    private val target = "$site/conversations/add".toHttpUrl()
    private val csrf = "_xfToken" to "sample-token"

    @Test fun repeatedFieldsRemainOrderedAndPrivate() {
        val request = requireNotNull(siteRequest(
            source, target, listOf(
                csrf, "recipients[]" to "Alice", "recipients[]" to "Bob",
                "message" to "A & B", "_xfResponseType" to "html", "_xfWithData" to "0"
            ), emptyList(), "test-client"
        ))
        assertEquals("POST", request.method)
        assertEquals("test-client", request.header("User-Agent"))
        assertEquals("no-store", request.header("Cache-Control"))
        assertEquals(site, request.header("Origin"))
        assertEquals(target.toString(), request.header("Referer"))
        assertNull(request.header("Cookie"))
        val body = requireNotNull(request.body)
        assertTrue(body.isOneShot())
        val text = Buffer().apply { body.writeTo(this) }.readUtf8()
        assertTrue(text.startsWith("recipients%5B%5D=Alice&recipients%5B%5D=Bob&"))
        assertTrue("message=A%20%26%20B" in text)
        assertTrue("_xfResponseType=json" in text)
        assertTrue("_xfWithData=1" in text)
        assertFalse("html" in text)
        assertFalse("to=member" in text)
    }

    @Test fun csrfIsRequiredAndSentOnlyInTheBody() {
        assertNull(siteRequest(source, target, emptyList(), emptyList(), "user"))
        assertNull(siteRequest(source, target, listOf(csrf, "_xfToken" to "other"), emptyList(), "user"))
        val action = "$target?_xfToken=sample-token&category=1".toHttpUrl()
        val request = requireNotNull(siteRequest(source, action, listOf(csrf), emptyList(), "user"))
        assertEquals("category=1", request.url.query)
        val encoded = Buffer().apply { request.body!!.writeTo(this) }.readUtf8()
        assertEquals(1, Regex("_xfToken=sample-token").findAll(encoded).count())
    }

    @Test fun formDestinationsMustBePermittedSiteRoutes() {
        assertEquals(target, SiteSubmission.actionUrl(source, "/conversations/add"))
        for (action in listOf("/members/lee.2/follow", "/classifieds/categories/amps.4/add",
            "/account/account-details", "/conversation-messages/12/edit", "/attachments/upload?hash=value",
            "/profile-posts/74/comment", "/profile-post-comments/7/delete")) {
            assertNotNull(action, SiteSubmission.actionUrl(source, action))
        }
        for (action in listOf("https://elsewhere.test/conversations/add", "/login/login", "/account/security",
            "/account/password", "/attachments/7/", "/members/a%2Fb", "/logout", "/admin.php", "//cdn.head-fi.org/upload",
            "http://www.head-fi.org/conversations/add", "javascript:void(0)")) {
            assertNull(action, SiteSubmission.actionUrl(source, action))
        }
        assertNull(SiteSubmission.actionUrl("https://elsewhere.test/", target.toString()))
    }

    @Test fun forumActionsRequireTheSameThreadEvenWhenTheSlugChanges() {
        val editor = "$site/threads/amps.27/reply?quote=812"
        val action = "$site/threads/27/add-reply".toHttpUrl()
        for (page in listOf(editor, "$site/threads/27/", "$site/threads/other.27/page-3#post-81",
            "$site/threads/amps.27/post-812", "$site/threads/27/unread")) {
            assertEquals(page, action, SiteSubmission.actionUrl(page, action.toString()))
        }
        assertEquals(action, SiteSubmission.actionUrl("$site/threads/27/reply", "add-reply"))
        for (page in listOf(source, "$site/threads/27/edit", "$site/threads/28/reply",
            "$site/threads/27/add-reply", "$site/threads/27/unknown", "https://elsewhere.test/threads/27/")) {
            assertNull(page, SiteSubmission.actionUrl(page, action.toString()))
        }
        for (url in listOf("/threads/27/reply", "/threads/27/delete", "/threads/27/add-reply/edit",
            "/threads/27/add-reply?thread_id=28", "/threads/0/add-reply", "/threads/no-id/add-reply",
            "/threads/a%2Fb.27/add-reply", "/threads/27/add-reply#post-18", "/posts/81/edit",
            "//other.test/threads/27/add-reply")) {
            assertNull(url, SiteSubmission.actionUrl(editor, url))
        }
        assertNull(SiteSubmission.actionUrl(editor, "/conversations/add"))
        assertNotNull(SiteSubmission.actionUrl(editor, "/attachments/upload?type=post&hash=sample"))
    }

    @Test fun forumReplyPostIsOneShotAndKeepsTheEditorAndAttachmentFields() {
        val editor = "$site/threads/amps.27/reply?quote=812#draft"
        val action = "$site/threads/27/add-reply".toHttpUrl()
        val message = "message" to "[B]Great[/B] & thanks"
        val request = requireNotNull(siteRequest(editor, action,
            listOf(csrf, message, "attachment_hash" to "sample", "last_date" to "123"), emptyList(), "test"))
        assertEquals("POST", request.method)
        assertEquals("$site/threads/amps.27/reply", request.header("Referer"))
        assertEquals(action, request.url)
        val body = requireNotNull(request.body)
        assertTrue(body.isOneShot())
        val raw = Buffer().apply { body.writeTo(this) }.readUtf8()
        assertTrue("message=%5BB%5DGreat%5B%2FB%5D%20%26%20thanks" in raw)
        assertTrue("attachment_hash=sample&last_date=123" in raw)
        assertFalse("quote=812" in raw || "draft" in raw)
        for (fields in listOf(listOf(message), listOf(csrf), listOf(csrf, "message" to "  "),
            listOf(csrf, message, "message_html" to "duplicate"))) {
            assertNull(siteRequest(editor, action, fields, emptyList(), "test"))
        }
    }

    @Test fun guestSearchAndListingFiltersAreReadOnly() {
        val filters = "$site/classifieds/filters".toHttpUrl()
        assertTrue(SiteSubmission.isPublicQuery(filters.toString()))
        assertTrue(SiteSubmission.isPublicQuery("$site/search/search?search_type=hfc_listing"))
        assertFalse(SiteSubmission.isPublicQuery("$site/classifieds/filters/save"))
        assertFalse(SiteSubmission.isPublicQuery("$site/conversations/add"))
        assertFalse(SiteSubmission.isPublicQuery("https://elsewhere.test/search/search"))
        assertNotNull(siteRequest("$site/classifieds/", filters, listOf("min_price" to "20"), emptyList(), "user"))
        val file = FilePart("file", "image.jpg", "image/jpeg", 3) { "abc".byteInputStream() }
        assertNull(siteRequest("$site/classifieds/", filters, listOf(csrf), listOf(file), "user"))
    }

    @Test fun multipartStreamsFilesWhenWrittenAndPreservesMimeAndFormKeys() {
        var reads = 0
        val part = FilePart("upload", "../photo.png", "image/png", 3) {
            reads++
            "abc".byteInputStream()
        }
        val body = requireNotNull(siteRequest(
            source, "$site/attachments/upload?type=conversation_message".toHttpUrl(),
            listOf(csrf, "attachment_hash" to "sample"), listOf(part), "agent"
        )?.body)
        assertEquals(0, reads)
        assertTrue(body.isOneShot())
        assertTrue(body.contentLength() > 3)
        assertEquals(0, reads)
        val contents = Buffer().apply { body.writeTo(this) }.readUtf8()
        assertEquals(1, reads)
        assertTrue("""name="upload"; filename="photo.png"""" in contents)
        assertTrue("""name="attachment_hash"""" in contents)
        assertTrue("Content-Type: image/png" in contents)
        assertTrue("abc" in contents)
    }

    @Test fun attachmentBudgetChecksDeclaredAndActualLength() {
        val budget = UploadBudget(5)
        budget.validate(4)
        assertThrows(AttachmentProblem::class.java) { budget.validate(2) }
        val buffer = Buffer()
        fun write(size: Long, text: String, limit: UploadBudget) {
            PartBody(FilePart("file", "photo.jpg", "image/jpeg", size) { text.byteInputStream() }, limit)
                .writeTo(buffer)
        }
        assertThrows(AttachmentProblem::class.java) { write(4, "abc", UploadBudget()) }
        assertThrows(AttachmentProblem::class.java) { write(2, "abc", UploadBudget()) }
        assertThrows(AttachmentProblem::class.java) { write(-1, "", UploadBudget()) }
        write(-1, "abc", budget)
        assertThrows(AttachmentProblem::class.java) { write(-1, "def", budget) }
    }
}
