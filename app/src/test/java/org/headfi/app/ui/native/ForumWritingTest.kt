package org.headfi.app.ui.native

import org.headfi.app.data.ForumDraftDisk
import org.headfi.app.data.ForumDraftStore
import org.headfi.app.net.xenforo.ForumReplyParser
import org.headfi.app.net.xenforo.ForumWriteParser
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.Executor

class ForumWritingTest {
    private val base = "https://www.head-fi.org"
    private val thread = "$base/threads/best-closed.500/"
    private val create = "$base/forums/portable.4/post-thread"
    private val edit = "$base/posts/9001/edit"
    private fun html(name: String) = requireNotNull(javaClass.getResource("/fixtures/$name.html")).readText()
    private val disk = object : ForumDraftDisk {
        var text: String? = null
        override fun read() = text
        override fun write(text: String) { this.text = text }
        override fun delete() { text = null }
        override fun release(candidates: Set<String>?) = Unit
    }
    private fun store() = ForumDraftStore("listener", disk, Executor { it.run() })

    @Test fun quoteSelectionSurvivesPageChangesWithoutMixingDiscussions() {
        val state = ForumWriting(null)
        val first = thread + "reply?quote=9001"
        val second = thread + "reply?quote=9002"
        assertTrue(state.toggle(thread, first))
        assertTrue(state.toggle(thread + "page-3", second))
        assertFalse(state.toggle(thread, "$base/threads/501/reply?quote=1200"))
        assertFalse(state.toggle(thread, first + "&_xfToken=bad"))
        assertFalse(state.toggle(thread, thread + "reply"))
        assertTrue(state.selected("$base/threads/other.18/").isEmpty())
        assertEquals(listOf(first, second), state.selected(thread + "page-5"))
        assertTrue(state.toggle(thread, first))
        assertEquals(listOf(second), state.selected(thread))
        state.clear(thread)
        assertTrue(state.selected(thread).isEmpty())
    }

    @Test fun draftKeysRespectBoundariesAndNeverReplayRemovedQuote() {
        assertEquals("new-4", forumDraftKey("$create?prefix_id=2"))
        assertEquals("post-9001", forumDraftKey(edit))
        assertEquals("thread-500", forumDraftKey(thread + "reply?quote=9001"))
        assertEquals("thread-500", forumDraftKey(thread + "page-9"))
        assertEquals(thread + "reply", draftPageUrl(thread + "reply?quote=9001#post-9001"))
        assertNull(forumDraftKey("https://example.org/posts/9001/edit"))
    }

    @Test fun minimizedThreadRestoresPollAndBodyAgainstANewServerForm() {
        val first = ForumWriteParser.parse(html("forum_new_thread"), create)
        val writing = ForumWriting(store())
        val dest = NativeDestination.ForumReply(create)
        val session = ForumEditorSession(dest, first, writing, ForumAttachments(first))
        session.initializing = false
        assertFalse(session.canMinimize)
        val draft = session.draft
        val poll = requireNotNull(ForumWriteParser.poll(first))
        draft.option(first.fields.indexOfFirst { it.name == "title" }, listOf("Portable setup"))
        draft.option(requireNotNull(poll.type), listOf("poll"))
        draft.option(poll.question, listOf("Which headphones?"))
        draft.option(poll.answers[0], listOf("Open"))
        draft.option(poll.answers[1], listOf("Closed"))
        draft.insert("Please vote")
        assertTrue(session.minimize())
        assertEquals("new-4", writing.minimized)
        assertFalse(disk.text.orEmpty().contains("demo-token"))
        assertFalse(disk.text.orEmpty().contains("demo-upload"))
        val live = ForumWriteParser.parse(html("forum_new_thread").replace("demo-token", "new-token")
            .replace("<label>Prefix", """<input type="hidden" name="extra" value="fresh"><label>Prefix"""), create)
        val session2 = ForumEditorSession(dest, live, ForumWriting(store()), ForumAttachments(live))
        assertEquals("Please vote", session2.draft.body.text)
        assertTrue(session2.draft.validate().isEmpty())
        val entries = session2.draft.entries()
        assertEquals("new-token", entries.toMap()["_xfToken"])
        assertEquals("Portable setup", entries.toMap()["title"])
        assertEquals(listOf("Open", "Closed"), entries.filter { it.first == "poll[responses][]" }.map { it.second })
    }

    @Test fun editingDoesNotSaveAnUnchangedPostOrReplayUnconfirmedSubmission() {
        val form = ForumWriteParser.parse(html("forum_post_edit"), edit)
        val dest = NativeDestination.ForumReply(edit)
        val session = ForumEditorSession(dest, form, ForumWriting(store()), ForumAttachments(form))
        session.initializing = false
        assertFalse(session.canSubmit)
        assertFalse(session.flush())
        session.draft.insert(" Additional details.")
        assertTrue(session.canSubmit)
        session.beginSubmit()
        assertTrue(store().drafts.value.single().uncertain)
        session.rejected(true)
        val restored = ForumEditorSession(dest, form, ForumWriting(store()), ForumAttachments(form))
        restored.initializing = false
        assertTrue(restored.uncertain)
        assertFalse(restored.canSubmit)
        restored.remove()
        assertFalse(restored.flush())
        assertTrue(store().drafts.value.isEmpty())
    }

    @Test fun removedQuoteAndConfirmedReplyAreNotResavedOnDisposal() {
        val url = thread + "reply?quote=9001"
        val form = ForumReplyParser.parse(html("forum_reply_quote"), url)
        val session = ForumEditorSession(NativeDestination.ForumReply(url), form, ForumWriting(store()), ForumAttachments(form))
        session.initializing = false
        assertTrue(session.flush())
        session.draft.removeQuote()
        assertFalse(session.flush())
        assertTrue(store().drafts.value.isEmpty())
        session.draft.insert("Ready to publish.")
        session.beginSubmit()
        session.rejected(false)
        assertFalse(store().drafts.value.single().uncertain)
        session.remove()
        assertFalse(session.flush())
        assertTrue(store().drafts.value.isEmpty())
    }
}
