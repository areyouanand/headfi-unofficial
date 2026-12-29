package org.headfi.app.net

import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class ForumSubmissionTest {
    private val base = "https://www.head-fi.org"
    private val create = "/forums/amps.7/post-thread"
    private val edit = "/posts/31/edit"
    private val thread = "/threads/listening.83/page-2"
    private val vote = "/threads/83/poll-vote"
    private val token = "_xfToken" to "sample"
    private val message = "message" to "[B]Listening[/B]"
    private val title = "title" to "Comparing amps"
    private val choice = "responses[]" to "7"
    private val poll = "poll_id" to "6"

    private fun request(from: String, action: String, vararg fields: Pair<String, String>) =
        siteRequest(base + from, (base + action).toHttpUrl(), fields.toList(), emptyList(), "test")

    private fun result(action: String, json: String = "", redirect: String? = null, source: String? = null) =
        SiteSubmission.result((base + action).toHttpUrl(), if (redirect == null) 200 else 303,
            redirect, json, uploading = false, source = source?.let { base + it })

    @Test fun newThreadNeedsTheChosenForumAndNonemptyTitleAndMessage() {
        val alternate = "/forums/7/create-thread"
        val ok = requireNotNull(request("$create?prefix_id=3", alternate, token, title, message))
        assertTrue(ok.body!!.isOneShot())
        assertEquals(base + create, ok.header("Referer"))
        assertNotNull(request(create, create, token, title, message))
        assertNull(request(create, alternate, title, message))
        assertNull(request(create, create, token, message))
        assertNull(request(create, create, token, "title" to " ", message))
        assertNull(request(create, create, token, title, "message" to ""))
        for (invalid in listOf("/forums/8/post-thread", "/forums/7/post-thread/edit",
            "/forums/7/create-thread?redirect=bad", "/forums/7/delete", "/forums/7/mark-read", edit, vote)) {
            assertNull(invalid, request(create, invalid, token, title, message))
        }
        assertNull(request("/forums/7/", create, token, title, message))
        assertNotNull(request(create, "/attachments/upload?type=post", token))
    }

    @Test fun editRequiresAnEditPageForTheSamePost() {
        assertNotNull(request(edit, edit, token, message))
        assertNotNull(request(edit, "/posts/31/save", token, "message_html" to "<b>Edited</b>"))
        assertNotNull(request(edit, "/attachments/do-upload?hash=hash", token))
        assertNull(request(edit, edit, message))
        assertNull(request(edit, edit, token))
        for (action in listOf("/posts/32/edit", "/posts/32/save", "/posts/31/delete",
            "/posts/31/edit/extra", "/posts/31/edit?post_id=32", "/members/7/follow")) {
            assertNull(action, request(edit, action, token, message))
        }
        assertNull(request(thread, edit, token, message))
        assertNull(request("/posts/31/", edit, token, message))
        assertNull(request("/posts/32/edit#post-31", edit, token, message))
    }

    @Test fun votesRequireTheDisplayedPollAndOrderedDistinctChoices() {
        assertNotNull(request(thread, "/threads/83/poll/vote", token, "responses[]" to "12"))
        assertNull(request(thread, "/threads/84/poll/vote", token, "responses[]" to "12"))
        assertNull(request(thread, "/threads/83/poll/results", token, "responses[]" to "12"))
        val endpoint = "/polls/6/vote"
        val ok = requireNotNull(request(thread, endpoint, token, poll, choice, "responses[]" to "3"))
        val raw = Buffer().apply { ok.body!!.writeTo(this) }.readUtf8()
        assertTrue(raw.contains("responses%5B%5D=7&responses%5B%5D=3"))
        assertTrue(ok.body!!.isOneShot())
        assertNotNull(request(thread, vote, token, "response_id" to "4"))
        assertNull(request(thread, endpoint, token, choice))
        assertNull(request(thread, "/polls/32/vote", token, poll, choice))
        assertNull(request(thread, "/threads/84/poll-vote", token, choice))
        assertNull(request(thread, "/threads/83/poll-edit", token, choice))
        assertNull(request("/threads/83/reply", vote, token, choice))
        assertNull(request(thread, vote, choice))
        assertNull(request(thread, vote, token, poll))
        assertNull(request(thread, vote, token, choice, choice))
        assertNull(request(thread, vote, token, choice, message))
        assertNull(request(thread, vote, token, "responses[]" to "-1"))
        val part = FilePart("upload", "test.jpg", "image/jpeg", 1) { null }
        assertNull(siteRequest(base + thread, (base + vote).toHttpUrl(), listOf(token, choice), listOf(part), "test"))
    }

    @Test fun creationNeedsANewThreadAndConsistentForumAndThreadIds() {
        assertEquals(Submission.Accepted(base + "/threads/new.83/"), result(create, redirect = "/threads/new.83/"))
        assertEquals(Submission.Accepted("$base/threads/83/"),
            result(create, """{"status":"ok","thread":{"thread_id":83,"node_id":7}}"""))
        for (body in listOf("""{"status":"ok","node_id":9,"thread_id":83}""",
            """{"status":"ok","thread_id":84,"redirect":"/threads/83/"}""",
            """{"status":"ok","post_id":31}""")) {
            assertTrue(body, (result(create, body) as Submission.Rejected).uncertain)
        }
        assertTrue(result(create, redirect = "/forums/7/") is Submission.Rejected)
    }

    @Test fun editingMustConfirmTheExactPost() {
        assertEquals(Submission.Accepted("$base/posts/31/"), result(edit, """{"status":"ok","post_id":31}"""))
        assertEquals(Submission.Accepted("$base/posts/31/"), result(edit,
            """{"status":"ok","html":{"content":"<article class='message--post' data-content='post-31'></article>"}}"""))
        for (path in listOf("/posts/31/", "$thread#post-31", "/threads/83/post-31")) {
            assertEquals(Submission.Accepted(base + path), result(edit, redirect = path))
        }
        for (path in listOf("/posts/32/", "/posts/32/#post-31", thread, "$thread#post-32", "/posts/31/edit")) {
            assertTrue(path, (result(edit, redirect = path) as Submission.Rejected).uncertain)
        }
        assertTrue((result(edit, """{"status":"ok","post_id":32}""") as Submission.Rejected).uncertain)
    }

    @Test fun pollResponseMustConfirmAVoteOrReturnToTheSourceDiscussion() {
        val endpoint = "/polls/6/vote"
        assertEquals(Submission.Accepted(null), result(vote, """{"status":"ok","voted":true}"""))
        assertEquals(Submission.Accepted(base + thread), result(endpoint, redirect = thread, source = thread))
        assertEquals(Submission.Accepted(null), result(endpoint,
            """{"status":"ok","html":"<div class='block--poll' data-poll-id='6'><div class='pollResult is-voted'></div></div>"}""",
            source = thread))
        assertTrue(result(endpoint, redirect = "/threads/84/", source = thread) is Submission.Rejected)
        assertTrue(result(endpoint, redirect = thread) is Submission.Rejected)
        assertTrue(result(endpoint, """{"status":"ok","poll_id":7,"voted":true}""", source = thread) is Submission.Rejected)
        assertTrue(result(vote, """{"status":"ok","voted":false,"redirect":"$thread"}""") is Submission.Rejected)
        assertTrue(result(vote, """{"status":"ok","thread_id":84,"voted":true}""") is Submission.Rejected)
        assertTrue(result(vote, redirect = "/threads/84/") is Submission.Rejected)
        assertTrue(result(vote, redirect = "/posts/31/") is Submission.Rejected)
    }

    @Test fun ambiguousResultsStayUnconfirmedAndErrorsKeepTheirReason() {
        for (action in listOf(create, edit, vote)) {
            assertTrue((result(action, """{"status":"ok"}""") as Submission.Rejected).uncertain)
            assertTrue((result(action, """<div class="blockMessage--success">Saved</div>""") as Submission.Rejected).uncertain)
            assertTrue(result(action, redirect = "/login/") is Submission.Rejected)
            assertEquals(Submission.Rejected("Expired"), result(action, """{"errors":["Expired"]}"""))
        }
    }
}
