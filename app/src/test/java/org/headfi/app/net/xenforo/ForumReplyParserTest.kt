package org.headfi.app.net.xenforo

import org.junit.Assert.*
import org.junit.Test

class ForumReplyParserTest {
    private val root = XenForoUrls.BASE + "/threads/best-closed.500/"
    private val quoted = root + "reply?quote=9001"
    private val quick = fixture("forum_reply_thread.html")
    private val quote = fixture("forum_reply_quote.html")

    private fun paired(htmlBody: String, bbBody: String) = quick.replace(
        """<textarea class="input js-editor" name="message" required></textarea>""",
        """<textarea class="input js-editor" name="message_html">$htmlBody</textarea>
            <noscript>
                <textarea name="message" required>$bbBody</textarea>
                <input type="hidden" name="duplicate" value="ignore">
                <button name="other">Post reply</button>
            </noscript>"""
    )

    @Test fun pairedEditorUsesOnlyOneMessageAndKeepsTheQuickReplyUrl() {
        val html = paired("", "")
        assertEquals(root, ThreadPostsParser.parse(html, root).replyUrl)
        val form = ForumReplyParser.parse(html, root)
        assertNull(form.unsupported)
        assertEquals("message", form.fields.single { it.editor }.name)
        val entries = form.entries(form.initial(mapOf("message" to "[B]Music[/B]")), form.primary)
        assertEquals("[B]Music[/B]", entries.single { it.first == "message" }.second)
        assertFalse(entries.any { it.first in setOf("message_html", "duplicate", "other") })
        assertTrue(entries.any { it.first == "_xfToken" })
    }

    @Test fun pairedReplyUsesOriginalQuoteAndRejectsWrongPost() {
        val bb = """[QUOTE="Alice, post: 9001, member: 84"]Hello[/QUOTE]"""
        val html = paired("&lt;blockquote&gt;Hello&lt;/blockquote&gt;", bb)
        val form = ForumReplyParser.parse(html, quoted)
        assertNull(form.unsupported)
        assertEquals(bb, form.fields.single { it.editor }.value)
        invalid(html.replace("post: 9001", "post: 9999"), quoted)
        invalid(html.replace("<noscript>", "").replace("</noscript>", ""), quoted)
        invalid(html.replace("class=\"input js-editor\"", "readonly"), quoted)
    }

    @Test fun emptyFallbackCannotEraseAServerDraft() {
        val form = ForumReplyParser.parse(paired("&lt;p&gt;Existing&lt;/p&gt;", ""), root)
        assertEquals(SiteFormParser.EXISTING_HTML, form.unsupported)
        assertEquals("<p>Existing</p>", form.fields.single { it.editor }.value)
    }

    @Test fun inlineEditorUsesFreshPageAndPreservesSuccessfulControls() {
        val page = root + "page-7"
        val thread = ThreadPostsParser.parse(quick, page)
        assertFalse(thread.replyLocked)
        assertEquals(page, thread.replyUrl)
        assertEquals(quoted, thread.posts.first().quoteUrl)
        assertNull(thread.posts.last().quoteUrl)
        val form = ForumReplyParser.parse(quick, page)
        assertEquals(root + "add-reply", form.action)
        assertEquals("Post reply", form.submitters.single().label)
        assertTrue(form.post)
        assertEquals("demo-form-token", form.csrf)
        assertEquals("Watch this thread", form.fields.single { it.toggle }.label)
        assertTrue(form.uploadUrl!!.startsWith(XenForoUrls.BASE + "/attachments/upload?"))
        assertTrue(form.fields.single { it.file }.multiple)
        assertEquals(listOf("image/*"), form.fields.single { it.file }.accept)
        assertNull(form.unsupported)
        val body = "[B]My choice[/B]\nSecond line"
        val values = form.initial(mapOf("message" to body, "watch_thread" to "1"))
        assertTrue(form.validate(values).isEmpty())
        assertEquals(listOf(
            "_xfToken" to "demo-form-token", "last_date" to "1793528100",
            "attachment_hash" to "demo-attachment", "message" to body, "watch_thread" to "1"
        ), form.entries(values, form.primary))
    }

    @Test fun discoversOnlyTrustedThreadControlsAndSupportsDedicatedGet() {
        val posts = fixture("thread_posts.html")
        assertEquals(root + "reply", ThreadPostsParser.parse(posts, root).replyUrl)
        val noAction = posts.replace("/threads/best-closed.500/reply?quote=9001", "/threads/other.501/reply")
        val fake = noAction.replace("Agreed", """<a href="/threads/500/reply">Reply</a>""")
        assertNull(ThreadPostsParser.parse(fake, root).replyUrl)
        val link = fake.replace("</body>", """<a href="/threads/500/reply">Reply</a></body>""")
        assertEquals(XenForoUrls.BASE + "/threads/500/reply", ThreadPostsParser.parse(link, root).replyUrl)
    }

    @Test fun guestAndExplicitLocksDisableRepliesAndQuotes() {
        val guest = quick.replace("""data-logged-in="true"""", """data-logged-in="false"""")
        val signedOut = ThreadPostsParser.parse(guest, root)
        assertNull(signedOut.replyUrl)
        assertTrue(signedOut.posts.all { it.quoteUrl == null })
        invalid(guest)
        listOf(
            """<div class="blockStatus-message--locked">Locked</div>""",
            """<div class="block-outer-opposite">You have insufficient privileges to reply here.</div>"""
        ).forEach { restriction ->
            val locked = quick.replace("</main>", restriction + "</main>")
            val page = ThreadPostsParser.parse(locked, root)
            assertTrue(page.replyLocked)
            assertNull(page.replyUrl)
            assertTrue(page.posts.all { it.quoteUrl == null })
            invalid(locked)
            assertFalse(ThreadPostsParser.parse(quick.replace("Comfort", restriction), root).replyLocked)
        }
    }

    @Test fun nativeComposeNeverCapturesUnrelatedForms() {
        assertNull(SiteFormParser.page(quick, root).form)
        assertNull(SiteFormParser.page(quote, quoted).form)
        val other = """<form action="/members/ana.3/follow" method="post">
              <button formaction="/threads/500/add-reply">Post reply</button>
            </form>"""
        assertNull(SiteFormParser.page(other, XenForoUrls.BASE + "/members/ana.3/").form)
        for (container in listOf("bbWrapper", "message--post", "message-signature", "p-body-sidebar")) {
            invalid(quick.replace("<form ", """<div class="$container"><form """).replace("</form>", "</form></div>"))
        }
    }

    @Test fun actualQuoteAndServerDraftSurviveParsing() {
        val form = ForumReplyParser.parse(quote, quoted)
        val content = form.fields.single { it.editor }.value
        assertTrue(content.startsWith("""[QUOTE="Alice, post: 9001, member: 84"]"""))
        assertTrue(content.contains("[B]AKG K371[/B]"))
        assertTrue(content.replace("\r\n", "\n").endsWith("[/QUOTE]\n\n"))
        val draft = quick.replace("</textarea>", "An [I]existing[/I] draft</textarea>")
        assertEquals("An [I]existing[/I] draft", ForumReplyParser.parse(draft, root).fields.single { it.editor }.value)
        invalid(quick, quoted)
        invalid(quote.replace("post: 9001", "post: 9999"), quoted)
        invalid(quote.replace("[/QUOTE]", ""), quoted)
        invalid(quote.replace(Regex("""\[QUOTE=.*?\[/QUOTE]"""), "[QUOTE]  [/QUOTE]"), quoted)
        invalid(quote, quoted + "&quote=9002")
        invalid(quote, root + "reply?quote=9002", quoted)
    }

    @Test fun invalidReplyActionsAndDisabledEditorsAreNeverChosen() {
        listOf(
            quick.replace("/threads/best-closed.500/add-reply", "/threads/other.501/add-reply"),
            quick.replace("/threads/best-closed.500/add-reply", "https://example.org/threads/500/add-reply"),
            quick.replace("add-reply", "edit"),
            quick.replace("""method="post"""", """method="get""""),
            quick.replace("<textarea ", "<textarea readonly "),
            quick.replace("<textarea ", "<textarea disabled "),
            quick.replace("""class="button button--primary"""", "disabled"),
            quick.replace("""class="button button--primary"""", """formaction="/threads/501/add-reply""""),
            quick.replace("Post reply", "Save draft"),
            quick.replace("demo-form-token", "").replace("demo-thread-token", "")
        ).forEach { invalid(it) }
        invalid(quick, root, XenForoUrls.BASE + "/threads/wrong.999/reply")
        val slugless = quick.replace("best-closed.500/add-reply", "500/add-reply")
        assertEquals(XenForoUrls.BASE + "/threads/500/add-reply", ForumReplyParser.parse(slugless, root).action)
        val oldSkin = quick.replace("""class="js-quickReply"""", """data-xf-init="quick-reply"""")
            .replace("message--quickReply", "editor")
        assertTrue(ForumReplyParser.parse(oldSkin, root).fields.any { it.editor })
    }

    @Test fun editorFallbackFieldsCannotOverwriteMessage() {
        val html = quick.replace("""<textarea class="input js-editor" name="message"""",
            """<input type="hidden" name="message"><textarea name="message_html"""")
        val form = ForumReplyParser.parse(html, root)
        assertEquals("message_html", form.fields.single { it.name.startsWith("message") }.name)
        val markup = html.replace("</textarea>", "&lt;p&gt;existing&lt;/p&gt;</textarea>")
        assertNotNull(ForumReplyParser.parse(markup, root).unsupported)
        val challenge = quick.replace("</form>", """<div class="cf-turnstile"></div></form>""")
        assertNotNull(ForumReplyParser.parse(challenge, root).unsupported)
    }

    private fun invalid(html: String, finalUrl: String = root, requestedUrl: String = finalUrl) {
        val failure = runCatching { ForumReplyParser.parse(html, finalUrl, requestedUrl) }.exceptionOrNull()
        assertTrue(failure is XenForoParseException)
    }

    private fun fixture(name: String): String = checkNotNull(
        javaClass.classLoader?.getResourceAsStream("fixtures/$name")
    ).bufferedReader().use { it.readText() }
}
