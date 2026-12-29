package org.headfi.app.ui.native

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.runBlocking
import org.headfi.app.data.ForumUriGrants
import org.headfi.app.net.Submission
import org.headfi.app.net.xenforo.RichText
import org.headfi.app.net.xenforo.SiteField
import org.headfi.app.net.xenforo.SiteForm
import org.headfi.app.net.xenforo.SiteSubmit
import org.headfi.app.net.xenforo.toForumBbCode
import org.headfi.app.net.xenforo.toForumHtml
import org.junit.Assert.*
import org.junit.Test

class ForumAttachmentsTest {
    private val url = "https://www.head-fi.org/threads/headphones.500/"
    private val upload = "https://www.head-fi.org/attachments/upload?type=post&hash=sample"
    private val form = SiteForm(
        url + "add-reply", "Reply", listOf(SiteField("upload", "Photos", "file", multiple = true)),
        listOf(SiteSubmit("Post reply")), true, url, uploadUrl = upload
    )
    private val context = listOf("_xfToken" to "test", "attachment_hash" to "sample", "context[thread_id]" to "500")
    private val fields = context + ("message" to "My draft")
    private val first = "⟦Photo 000000000001⟧"
    private val second = "⟦Photo 000000000002⟧"

    @Test fun inlinePhotosResolveByIdentityRatherThanCurrentTrayOrder() {
        val receipt = linkedMapOf(second to "301", first to "302")
        val message = listOf(
            "message" to "$first\n[B]Caption[/B]\n$second\n$first",
            "message_html" to "<b>Caption</b>$second",
            "other" to first
        )
        assertEquals(listOf(
            "message" to "[ATTACH=full]302[/ATTACH]\n[B]Caption[/B]\n[ATTACH=full]301[/ATTACH]\n[ATTACH=full]302[/ATTACH]",
            "message_html" to "<b>Caption</b>[ATTACH=full]301[/ATTACH]",
            "other" to first
        ), resolveForumImages(message, receipt))
    }

    @Test fun missingRemovedOrMalformedInlinePhotoPreventsPosting() {
        val reply = listOf("message" to "A photo $first")
        assertNull(resolveForumImages(reply, emptyMap()))
        assertNull(resolveForumImages(reply, mapOf(first to "0")))
        assertNull(resolveForumImages(reply, mapOf(first to "1[/ATTACH]")))
        assertNull(resolveForumImages(listOf("message" to first.dropLast(1)), emptyMap()))
        assertEquals(fields, resolveForumImages(fields, emptyMap()))
    }

    @Test fun richDraftSerializationRetainsTheTokenUntilTheServerResponds() {
        val body = RichText("Photo\n$first")
        val encoded = listOf("message" to body.toForumBbCode(), "message_html" to body.toForumHtml())
        assertTrue(encoded.all { first in it.second })
        val resolved = requireNotNull(resolveForumImages(encoded, mapOf(first to "42")))
        assertTrue(resolved.all { "[ATTACH=full]42[/ATTACH]" in it.second })
    }

    @Test fun opaqueIdSurvivesDraftRestorationWithoutDocumentIdentifiers() {
        val source = "content://photos/document/345"
        val key = ForumUriGrants.key(source)
        assertEquals(key, ForumUriGrants.key(source))
        assertNotEquals(key, ForumUriGrants.key(source + "1"))
        assertTrue(key.matches(Regex("[a-f0-9]{64}")))
    }

    @Test fun orphanDisplayDoesNotChangeEditorOffsetsOrLeakIds() {
        val body = AnnotatedString("First $first and then $second 🙂")
        val styled = ForumAttachments(form).annotate(body, Color.Blue)
        assertEquals(body.length, styled.length)
        assertEquals(body.text.indexOf("and then"), styled.text.indexOf("and then"))
        assertFalse(styled.text.contains("000000"))
        assertTrue(styled.text.contains("Missing photo"))
    }

    @Test fun pickerRequiresAnAvailableFileField() {
        assertTrue(ForumAttachments(form).canPick)
        assertFalse(ForumAttachments(form.copy(fields = emptyList())).supported)
        assertFalse(ForumAttachments(form.copy(unsupported = "Sign in")).canPick)
        assertFalse(ForumAttachments(form.copy(fields = listOf(form.fields.first().copy(readOnly = true)))).canPick)
    }

    @Test fun multipartFilesGoOnlyToTheSelectedReplyButton() = runBlocking {
        val target = "https://www.head-fi.org/threads/500/add-reply"
        val multipart = form.copy(uploadUrl = null, submitters = listOf(SiteSubmit("Reply", action = target)))
        val files = listOf("a", "b")
        val result = postWithAttachments(multipart, fields, files, mutableMapOf(), {},
            upload = { _, _, _ -> error("No separate upload") },
            post = { action, parts ->
                assertEquals(target, action)
                assertEquals(files, parts)
                Submission.Accepted(url)
            }
        )
        assertEquals(Submission.Accepted(url), result)
    }

    @Test fun uploadFailureStopsPostingAndCorrectionReusesOnlyConfirmedFiles() = runBlocking {
        val receipts = mutableMapOf<String, String>()
        val attempts = mutableListOf<String>()
        var posts = 0
        suspend fun attempt() = postWithAttachments(form, fields, listOf("a", "b"), receipts, {},
            upload = { target, data, file ->
                attempts += file
                assertEquals(upload, target)
                assertEquals(context, data)
                if (attempts.size == 2) Submission.Rejected("File rejected")
                else Submission.Accepted(null, attempts.size.toString())
            },
            post = { target, parts ->
                assertEquals(form.action, target)
                assertTrue(parts.isEmpty())
                posts++
                if (posts == 1) Submission.Rejected("Message too short") else Submission.Accepted(url)
            }
        )
        assertEquals(Submission.Rejected("File rejected"), attempt())
        assertEquals(mapOf("a" to "1"), receipts)
        assertEquals(0, posts)
        assertEquals(Submission.Rejected("Message too short"), attempt())
        assertEquals(1, posts)
        assertEquals(Submission.Accepted(url), attempt())
        assertEquals(2, posts)
        assertEquals(listOf("a", "b", "b"), attempts)
    }

    @Test fun missingUploadReceiptNeverPublishesAReply() = runBlocking {
        val result = postWithAttachments(form, fields, listOf("a"), mutableMapOf(), {},
            upload = { _, _, _ -> Submission.Accepted(null) },
            post = { _, _ -> error("Missing attachment") }
        )
        assertTrue((result as Submission.Rejected).uncertain)
    }
}
