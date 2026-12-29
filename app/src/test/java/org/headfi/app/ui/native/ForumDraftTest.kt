package org.headfi.app.ui.native

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.headfi.app.net.xenforo.ForumReplyParser
import org.headfi.app.net.xenforo.SiteField
import org.headfi.app.net.xenforo.SiteOption
import org.headfi.app.net.xenforo.TextSpan.Kind
import org.junit.Assert.*
import org.junit.Test

class ForumDraftTest {
    private val thread = "https://www.head-fi.org/threads/best-closed.500/"
    private fun form(quote: Boolean = false) = (if (quote) "quote" else "thread").let { suffix ->
        val html = requireNotNull(javaClass.getResource("/fixtures/forum_reply_$suffix.html")).readText()
        ForumReplyParser.parse(html, if (quote) thread + "reply?quote=9001" else thread)
    }

    @Test fun emptyOrQuotedTextAloneNeverPosts() {
        val empty = ForumDraft(form())
        assertFalse(empty.hasDraft)
        empty.insert("   ")
        assertTrue(empty.validate(emptySet()).isNotEmpty())
        val quoted = ForumDraft(form(quote = true))
        assertTrue(quoted.hasDraft)
        assertTrue(quoted.validate(emptySet()).isNotEmpty())
        assertEquals("Alice", quoted.quote?.author)
        assertTrue(quoted.input.text.isBlank())
        quoted.removeQuote()
        assertFalse(quoted.hasDraft)
        quoted.undo()
        assertEquals("Alice", quoted.quote?.author)
        quoted.redo()
        assertNull(quoted.quote)
    }

    @Test fun styledQuoteRetainsTheOriginalPostAndAllSubmissionControls() {
        val draft = ForumDraft(form(quote = true))
        draft.toggle(Kind.BOLD)
        draft.update(TextFieldValue("Nice", TextRange(4)))
        draft.toggle(Kind.BOLD)
        draft.insert(" 🎧")
        val watch = draft.form.fields.indexOfFirst { it.name == "watch_thread" }
        draft.option(watch, listOf("1"))
        val entries = draft.entries().toMap()
        assertTrue(draft.validate(emptySet()).isEmpty())
        assertEquals("demo-form-token", entries["_xfToken"])
        assertEquals("demo-attachment", entries["attachment_hash"])
        assertEquals("1", entries["watch_thread"])
        assertTrue(entries.getValue("message").startsWith("[QUOTE=\"Alice, post: 9001, member: 84\"]"))
        assertTrue(entries.getValue("message").endsWith("[/QUOTE]\n\n[B]Nice[/B] 🎧"))
    }

    @Test fun selectedLinkAndMentionStayAtTheCaret() {
        val draft = ForumDraft(form())
        draft.insert("Good album")
        draft.update(draft.input.copy(selection = TextRange(5, 10)))
        draft.insert("album", "https://example.org/music")
        draft.mention("@Alice")
        assertEquals("Good [URL=https://example.org/music]album[/URL] @Alice ",
            draft.entries().toMap()["message"])
        draft.undo()
        assertEquals("Good album", draft.body.text)
        assertEquals(Kind.LINK, draft.body.spans.single().kind)
        draft.redo()
        assertEquals("Good album @Alice ", draft.body.text)
    }

    @Test fun htmlBodyIsEncodedExactlyOnce() {
        val form = form()
        val draft = ForumDraft(form.copy(fields = form.fields.map { if (it.editor) it.copy(name = "message_html") else it }))
        draft.toggle(Kind.BOLD)
        draft.insert("A & <B>")
        assertEquals("<b>A &amp; &lt;B&gt;</b>", draft.entries().toMap()["message_html"])
    }

    @Test fun quotePreviewCountsMediaWithoutChangingThePost() {
        val excerpt = """
            [ATTACH type="full" alt="photo.jpg"]417[/ATTACH]

            [B]A new headphone[/B]

            [URL=https://example.com/][img]https://example.com/photo.png[/img][/URL]

            More text
        """.trimIndent()
        val source = """[QUOTE="Alice, post: 9001, member: 84"]$excerpt[/QUOTE]"""
        val form = form(quote = true)
        val draft = ForumDraft(form.copy(fields = form.fields.map {
            if (it.editor) it.copy(defaults = listOf(source)) else it
        }))
        val quote = requireNotNull(draft.quote)
        assertEquals(2, quote.attachments)
        assertEquals("A new headphone\n\nMore text", quote.content.text)
        assertEquals(Kind.BOLD, quote.content.spans.single().kind)
        draft.insert("Reply")
        assertEquals(source + "\n\nReply", draft.entries().toMap()["message"])
    }

    @Test fun imageOnlyQuoteStillHasAnExcerpt() {
        val (quote, body) = splitForumQuote("[QUOTE=Bob][ATTACH=full]345[/ATTACH][/QUOTE]\n[ATTACH]4[/ATTACH]")
        assertEquals("One attachment", quote?.content?.text)
        assertEquals("[ATTACH]4[/ATTACH]", body.text)
    }

    @Test fun nestedQuotesDoNotConsumeTheDraft() {
        val source = "[QUOTE=Bob]Before [QUOTE]Hello[/QUOTE] after[/QUOTE]"
        val (quote, body) = splitForumQuote(source + "\n\n[I]Reply[/I]")
        assertEquals(source, quote?.source)
        assertEquals("Reply", body.text)
        assertEquals(Kind.ITALIC, body.spans.single().kind)
        assertNull(splitForumQuote("[QUOTE]truncated").first)
    }

    @Test fun addsOneQuotePerPostWithoutCopyingAnotherDraft() {
        val draft = ForumDraft(form(quote = true))
        val original = draft.quote!!.source
        val bob = """[QUOTE="Bob, post: 9002, member: 95"]A [QUOTE]nested[/QUOTE] answer[/QUOTE]"""
        assertFalse(draft.hasChanges)
        assertFalse(draft.addQuote("""[quote="Alice, POST:9001"]Updated excerpt[/quote]"""))
        assertFalse(draft.addQuote("[QUOTE=Ann]"))
        assertFalse(draft.addQuote("[QUOTE=Ann]  [/QUOTE]"))
        assertFalse(draft.canUndo)
        assertTrue(draft.addQuote(bob + "\n\nOld text on the server"))
        assertEquals(listOf(9001, 9002), draft.quotes.map { it.postId })
        assertEquals(listOf("Alice", "Bob"), draft.quotes.map { it.author })
        assertTrue(draft.validate().containsKey(draft.editor))
        draft.insert("My answer")
        assertEquals(original + "\n\n" + bob + "\n\nMy answer", draft.entries().toMap()["message"])
        assertTrue(draft.hasChanges)
    }

    @Test fun quoteOrderingAndRemovalShareHistoryWithTheStyledBody() {
        val first = "[QUOTE=Alice]First[/QUOTE]"
        val second = "[QUOTE=Bob][CODE]Example [/QUOTE][/CODE] second[/QUOTE]"
        val draft = ForumDraft(form(), first + "\n\n" + second + "\n\n[B]Both[/B]")
        assertEquals(listOf(first, second), draft.quotes.map { it.source })
        assertFalse(draft.addQuote(first))
        draft.moveQuote(1, 1)
        draft.removeQuote(3)
        assertFalse(draft.canUndo)
        draft.moveQuote(0, 1)
        assertEquals(second + "\n\n" + first + "\n\n[B]Both[/B]", draft.asBbCode())
        draft.removeQuote(1)
        assertEquals(second, draft.quote?.source)
        assertEquals(1, draft.quotes.size)
        draft.undo()
        draft.undo()
        assertEquals(first, draft.quote?.source)
        draft.redo()
        assertEquals(listOf(second, first), draft.quotes.map { it.source })
        draft.insert("!")
        assertFalse(draft.canRedo)
        assertEquals("Both!", draft.body.text)
    }

    @Test fun restoringBlankOrIndentedBodiesOverridesFreshServerContents() {
        val form = form(quote = true)
        val existing = ForumDraft(form)
        assertFalse(ForumDraft(form, existing.asBbCode()).hasChanges)
        val cleared = ForumDraft(form, restoredBody = "")
        assertTrue(cleared.hasChanges)
        assertFalse(cleared.hasDraft)
        assertTrue(cleared.quotes.isEmpty())
        assertEquals("", cleared.asBbCode())
        val source = "[QUOTE=Casey]First[/QUOTE]\n\n[QUOTE=Taylor]Second[/QUOTE]\n\n\n  [I]My reply[/I]"
        val restored = ForumDraft(form, source)
        assertEquals(source, restored.asBbCode())
        assertEquals("\n  My reply", restored.body.text)
        assertTrue(restored.hasChanges)
        assertTrue(restored.validate().isEmpty())
    }

    @Test fun restoredOptionsCanNeverOverrideFreshFormSecrets() {
        val form = form()
        val draft = ForumDraft(form)
        form.fields.indices.forEach { i ->
            if (form.fields[i].hidden || form.fields[i].file || i == draft.editor) draft.option(i, listOf("stale"))
        }
        assertFalse(draft.hasChanges)
        assertEquals("demo-form-token", draft.entries().toMap()["_xfToken"])
        assertEquals("demo-attachment", draft.entries().toMap()["attachment_hash"])
        val watch = form.fields.indexOfFirst { it.name == "watch_thread" }
        draft.option(watch, listOf("1"))
        assertTrue(draft.hasChanges)
        draft.option(watch, emptyList())
        assertFalse(draft.hasChanges)
    }

    @Test fun removingRepeatedPhotoTokensIsAtomicAndKeepsQuoteAndSelection() {
        val token = "⟦Photo abc123def456⟧"
        val quote = "[QUOTE=Alex]$token[/QUOTE]"
        val source = quote + "\n\n[B]A" + token + "B[/B]" + token + "C"
        val draft = ForumDraft(form(), source)
        val range = TextRange(draft.body.text.length, 1)
        draft.update(draft.input.copy(selection = range))
        assertTrue(draft.removeToken(token))
        assertEquals(quote + "\n\n[B]AB[/B]C", draft.asBbCode())
        assertEquals(TextRange(3, 1), draft.input.selection)
        assertFalse(draft.removeToken(token))
        draft.undo()
        assertEquals(source, draft.asBbCode())
        assertEquals(range, draft.input.selection)
        assertFalse(draft.canUndo)
    }

    @Test fun validatesTitleAndPrefixAlongsideOpeningPost() {
        val base = form()
        val form = base.copy(
            sourceUrl = "https://www.head-fi.org/forums/gear.4/post-thread",
            fields = listOf(
                SiteField("title", "Thread title", "text", required = true, limit = 30),
                SiteField("prefix_id", "Prefix", "select", listOf("0"), required = true,
                    choices = listOf(SiteOption("0", "None"), SiteOption("3", "Reviews")))
            ) + base.fields
        )
        val draft = ForumDraft(form)
        assertTrue(draft.validate().keys.containsAll(listOf(0, 1, draft.editor)))
        draft.option(0, listOf("A new review"))
        draft.option(1, listOf("3"))
        draft.insert("My experience")
        assertTrue(draft.validate().isEmpty())
        assertEquals("A new review", draft.entries().toMap()["title"])
        assertEquals("3", draft.entries().toMap()["prefix_id"])
    }

    @Test fun backspacingInsidePhotoChipCannotLeakPartOfTheOpaqueMarker() {
        val token = "⟦Photo abc123def456⟧"
        val draft = ForumDraft(form(), "A" + token + "B")
        val original = draft.body.text
        draft.update(TextFieldValue(original, TextRange(9)))
        draft.update(TextFieldValue(original.removeRange(8, 9), TextRange(8)))
        assertEquals("AB", draft.body.text)
        assertEquals(TextRange(1), draft.input.selection)
        draft.undo()
        assertEquals(original, draft.body.text)
        draft.update(TextFieldValue(original.dropLast(1), TextRange(original.lastIndex)))
        assertEquals("A" + token, draft.body.text)
    }

    @Test fun editingAnExistingPostComparesAgainstItsOriginalFormatting() {
        val base = form()
        val edit = base.copy(sourceUrl = "https://www.head-fi.org/posts/23/edit",
            fields = base.fields.map { if (it.editor) it.copy(defaults = listOf("[B]Old[/B]")) else it })
        val draft = ForumDraft(edit)
        assertFalse(draft.hasChanges)
        draft.update(draft.input.copy(selection = TextRange(0, 3)))
        assertFalse(draft.hasChanges)
        draft.clear()
        assertTrue(draft.hasChanges)
        draft.undo()
        assertFalse(draft.hasChanges)
        assertEquals("[B]Old[/B]", draft.entries().toMap()["message"])
    }

    @Test fun restoredPollRequiresDistinctAnswersAndRetainsRepeatedNamesInOrder() {
        val base = form()
        val answer = SiteField("poll[responses][]", "Choice", "text")
        val draft = ForumDraft(base.copy(
            sourceUrl = "https://www.head-fi.org/forums/4/post-thread",
            fields = listOf(
                SiteField("title", "Title", "text", listOf("DAC poll"), required = true),
                SiteField("poll[question]", "Poll question", "text"), answer, answer
            ) + base.fields
        ), restoredBody = "[B]Vote[/B]")
        draft.option(1, listOf("Which DAC?"))
        draft.option(2, listOf("A"))
        assertTrue(3 in draft.validate())
        draft.option(3, listOf("a"))
        assertTrue(3 in draft.validate())
        draft.option(3, listOf("B"))
        assertTrue(draft.validate().isEmpty())
        assertEquals(listOf("A", "B"), draft.entries().filter { it.first == answer.name }.map { it.second })
    }
}
