package org.headfi.app.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteSubmissionTest {
    private val url = "https://www.head-fi.org/conversations/add".toHttpUrl()
    private fun result(
        body: String = "", code: Int = 200, redirect: String? = null, upload: Boolean = false
    ) = SiteSubmission.result(url, code, redirect, body, upload)

    private val forum = "https://www.head-fi.org/threads/amps.27/add-reply".toHttpUrl()
    private fun reply(body: String = "", code: Int = 200, redirect: String? = null) =
        SiteSubmission.result(forum, code, redirect, body, uploading = false)

    @Test fun replyRedirectsMustFinishAtAPostOrTheChosenThread() {
        for (path in listOf("/threads/27/", "/threads/amps.27/page-4#post-900", "/threads/27/post-900", "/posts/900/")) {
            val expected = Submission.Accepted("https://www.head-fi.org$path")
            assertEquals(expected, reply(code = 303, redirect = path))
            assertEquals(expected, reply("""{"status":"ok","redirect":"$path"}"""))
        }
        for (path in listOf("/login/", "/bot/challenge", "/threads/other.12/#post-900", "/members/27/",
            "/threads/27/reply", "/threads/27/add-reply", "/threads/27/watch", "/posts/900/edit",
            "/posts/0", "https://other.test/posts/900/", "/posts/900/?_xfToken=sample")) {
            assertTrue(path, reply(code = 302, redirect = path) is Submission.Rejected)
            assertTrue(path, reply("""{"status":"ok","redirect":"$path","post_id":900}""") is Submission.Rejected)
        }
        assertTrue(reply(code = 307, redirect = "/threads/27/") is Submission.Rejected)
    }

    @Test fun replyCanBeConfirmedByAnExplicitPostOrTheRenderedQuickReply() {
        val expected = Submission.Accepted("https://www.head-fi.org/posts/900/")
        for (json in listOf(
            """{"status":"ok","post_id":900}""",
            """{"success":true,"data":{"post":{"thread_id":"27","post_id":900}}}""",
            """{"status":"ok","html":{"content":"<article class='message message--post' data-content='post-900'></article>"}}""",
            """{"status":"ok","html":"<article class='message--post' id='js-post-900'></article>"}"""
        )) assertEquals(json, expected, reply(json))
    }

    @Test fun unconfirmedReplyOrUploadRequiresReviewBeforeAnotherAttempt() {
        for (body in listOf(
            """{"status":"ok"}""", """{"success":true,"id":900}""",
            """{"status":"ok","post_id":0}""",
            """{"status":"ok","thread_id":17,"post_id":900}""",
            """{"status":"ok","post_id":900,"redirect":"/posts/901/"}""",
            """{"status":"ok","html":"<article class='message--post' data-thread-id='44' data-content='post-900'></article>"}""",
            """{"status":"ok","html":"<article class='message--post' data-post-id='901' data-content='post-900'></article>"}""",
            """{"status":"ok","html":"<div class='bbWrapper'><article class='message--post' data-content='post-900'></article></div>"}""",
            """{"status":"ok","html":"<html data-template='thread_view'><article class='message--post' data-content='post-900'></article></html>"}""",
            """<form method="post" action="/threads/27/add-reply"><textarea name="message"></textarea></form>""",
            """<div class="blockMessage--success">Saved</div>"""
        )) assertTrue(body, (reply(body) as Submission.Rejected).uncertain)
        assertTrue((reply(code = 204) as Submission.Rejected).uncertain)
        assertTrue((reply(code = 500) as Submission.Rejected).uncertain)
        assertTrue((result("""{"status":"ok"}""", upload = true) as Submission.Rejected).uncertain)
    }

    @Test fun forumErrorsAndAuthenticationTakePrecedenceOverSuccessSignals() {
        assertEquals(Submission.Rejected("Too short"), reply("""{"status":"ok","post_id":900,"errors":["Too short"]}"""))
        assertEquals(Submission.Rejected("Locked"), reply("""{"status":"ok","data":{"post_id":900,"errors":["Locked"]}}"""))
        assertEquals(Submission.Rejected("Closed"), reply("""{"status":"ok","post_id":900,"html":"<div class='blockMessage--error'>Closed</div>"}"""))
        for (status in listOf(401, 403, 419, 429)) {
            assertFalse((reply("""{"status":"ok","post_id":900}""", status) as Submission.Rejected).uncertain)
        }
        assertFalse((reply("""{"status":"ok","redirect":"/posts/900/","html":"<html data-template='login'></html>"}""") as Submission.Rejected).uncertain)
        assertFalse((reply("""<html data-template="hfbot_challenge_widget"></html>""") as Submission.Rejected).uncertain)
    }

    @Test fun acceptsExplicitSuccessWithAnOptionalSafeRedirect() {
        val location = "/conversations/listening.11/#message-22"
        val expected = Submission.Accepted("https://www.head-fi.org$location")
        assertEquals(expected, result(code = 303, redirect = location))
        assertEquals(expected, result("""{"status":"ok","redirect":"$location"}"""))
        assertEquals(Submission.Accepted(null), result("""{"status":"ok","errors":[]}"""))
        assertEquals(Submission.Accepted(null), result(code = 204))
        assertEquals(Submission.Accepted(null), result("""<div class="blockMessage--success">Saved</div>"""))
    }

    @Test fun rejectsRedirectsToLoginActionsOrUntrustedPages() {
        for (location in listOf(
            "/login/", "/bot/challenge", "/two-step", "https://other.test/",
            "//elsewhere.test/", "/members/ana.1/ignore", "/conversations/1/delete",
            "/classifieds/?_xfToken=secret", "file:///tmp/image.jpg"
        )) {
            assertTrue(location, result(code = 302, redirect = location) is Submission.Rejected)
            assertTrue(location, result("""{"status":"ok","redirect":"$location"}""") is Submission.Rejected)
        }
        assertTrue(result(code = 307, redirect = "/conversations/add") is Submission.Rejected)
        assertTrue(result(code = 308, redirect = "/conversations/add") is Submission.Rejected)
    }

    @Test fun httpSuccessDoesNotOverrideFormErrorsOrAnExpiredSession() {
        val invalid = listOf(
            """<html data-template="login"></html>""",
            """<html data-template="hfbot_challenge_widget"></html>""",
            """<h1>Conversation list</h1>""",
            """<div class="blockMessage--error">Title is required.</div>""",
            """{"status":"error","message":"Invalid member."}""",
            """{"status":"ok","errors":["Invalid member."]}""",
            """{"success":false}""", "{}", "unrecognized"
        )
        for (body in invalid) assertTrue(body, result(body) is Submission.Rejected)
        assertTrue(result("""{"status":"ok"}""", 403) is Submission.Rejected)
        assertEquals(Submission.Rejected("Title required"),
            result("""{"errors":{"title":["<b>Title required</b>"]}}""", 422))
    }

    @Test fun stagedListingFormsAreReturnedAsFormsInsteadOfPublishing() {
        val listing = "https://www.head-fi.org/classifieds/add".toHttpUrl()
        val body = """
            <form method="post" action="/classifieds/categories/7/add">
              <input name="_xfToken" value="sample-token">
              <textarea name="message"></textarea>
            </form>
        """
        val stage = SiteSubmission.result(listing, 200, null, body, false) as Submission.NextForm
        assertEquals(listing.toString(), stage.url)
        assertTrue("textarea" in stage.html)
        assertFalse("sample-token" in stage.toString())
        assertTrue(result("""<div class="bbWrapper">$body</div>""") is Submission.Rejected)
    }

    @Test fun uploadRequiresTheActualAttachmentIdentifier() {
        val accepted = Submission.Accepted(null, "311")
        assertEquals(accepted, result("""{"status":"ok","attachment":{"attachment_id":311}}""", upload = true))
        assertEquals(accepted, result("""{"attachments":[{"attachmentId":"311"}]}""", upload = true))
        assertEquals(accepted, result("""{"status":"ok","html":{"content":"<li data-attachment-id='311'></li>"}}""", upload = true))
        assertTrue(result("""{"status":"ok","id":17}""", upload = true) is Submission.Rejected)
        assertTrue(result("""{"attachmentId":0}""", upload = true) is Submission.Rejected)
        assertTrue(result(code = 413, upload = true) is Submission.Rejected)
    }
}
