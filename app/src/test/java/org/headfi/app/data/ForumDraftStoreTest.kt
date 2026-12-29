package org.headfi.app.data

import org.headfi.app.model.UserSessionState
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executor

class ForumDraftStoreTest {
    private val base = "https://www.head-fi.org"
    private val file = "content://documents.example/document/photo%20one.jpg"
    private val reply = SavedForumDraft("thread-39", "$base/threads/listening.39/reply?quote=123",
        "Listening", "[QUOTE]Original[/QUOTE]\n\n[B]My reply[/B]", attachments = listOf(file), updatedAt = 20)
    private val edit = SavedForumDraft("post-34", "$base/posts/34/edit", "Editing", "Edit", updatedAt = 30)
    private val create = SavedForumDraft("new-4", "$base/forums/gear.4/post-thread?prefix_id=2",
        "New thread", "Body", mapOf("4:title" to listOf("Title"), "8:poll[responses][]" to listOf("A", "B")),
        updatedAt = 10, uncertain = true)

    private class Disk : ForumDraftDisk {
        var contents: String? = null
        var broken = false
        val released = mutableListOf<Set<String>?>()
        override fun read() = contents
        override fun write(text: String) {
            if (broken) throw IOException("No space")
            contents = text
        }
        override fun delete() { contents = null }
        override fun release(candidates: Set<String>?) { released.add(candidates) }
    }

    private val disk = Disk()
    private fun store(owner: String = "reader", io: Executor = Executor { it.run() }) =
        ForumDraftStore(owner, disk, io)

    @Test fun sessionRequiredAndNameNormalized() {
        assertNull(draftOwner(UserSessionState(username = "reader")))
        assertNull(draftOwner(UserSessionState(isLoggedIn = true)))
        assertEquals("reader", draftOwner(UserSessionState(isLoggedIn = true, username = " Reader ")))
        assertEquals("reader", draftOwner(UserSessionState(hasRememberMeCookie = true, username = "Reader")))
    }

    @Test fun restoreBodiesOptionsAttachmentsAndUncertainStateNewestFirst() {
        val first = store()
        listOf(reply, edit, create).forEach(first::save)
        assertEquals(listOf(edit, reply, create), store().drafts.value)
        val changed = reply.copy(body = "Updated", updatedAt = 40)
        first.save(changed)
        assertEquals(listOf(changed, edit, create), store().drafts.value)
        assertFalse(changed.toString().contains(changed.body))
    }

    @Test fun wrongAccountCannotReadAndStaleEditorsCannotRewrite() {
        val old = store()
        old.save(reply)
        old.invalidate()
        assertTrue(old.drafts.value.isEmpty())
        val next = store("second")
        assertTrue(next.drafts.value.isEmpty())
        assertNull(disk.contents)
        assertEquals(listOf<Set<String>?>(null), disk.released)
        next.save(edit)
        old.save(reply)
        old.remove(edit.id)
        assertEquals(listOf(edit), store("second").drafts.value)
    }

    @Test fun noCredentialsActionLinksOrUnexpectedRoutesOnDisk() {
        val data = store()
        val bad = listOf("$base/threads/39/reply?_xfToken=private", "$base/posts/34/save",
            "$base/forums/gear.4/create-thread", "$base/conversations/39/", "$base/threads/39/add-reply",
            "$base/threads/400/reply", "https://example.org/threads/39/reply", "$base/threads/a%2Fb.39/")
        bad.forEach { data.save(reply.copy(url = it)) }
        assertTrue(data.drafts.value.isEmpty())
        data.save(reply.copy(options = mapOf(
            "2:_xfToken" to listOf("secret"), "3:attachment_hash" to listOf("secret"),
            "8:session" to listOf("secret"), "9:password" to listOf("secret"),
            "4:watch_thread" to listOf("1")
        ), attachments = listOf(file, file, "file:///tmp/test", "https://example.org")))
        val restored = store().drafts.value.single()
        assertEquals(listOf(file), restored.attachments)
        assertEquals(mapOf("4:watch_thread" to listOf("1")), restored.options)
        assertFalse(disk.contents!!.contains("secret"))
    }

    @Test fun releaseOnlyAfterTheLastSavedReferenceIsGone() {
        val data = store()
        data.save(reply)
        data.save(edit.copy(attachments = listOf(file)))
        data.remove(reply.id)
        assertTrue(disk.released.isEmpty())
        data.save(edit)
        assertEquals(listOf(setOf(file)), disk.released)
        data.remove(edit.id)
        assertNull(disk.contents)
        assertTrue(data.drafts.value.isEmpty())
    }

    @Test fun changesDuringInitialLoadMergeWithoutLosingUnrelatedDrafts() {
        val first = store()
        first.save(create)
        first.save(edit)
        val tasks = ArrayDeque<Runnable>()
        val second = store(io = Executor { tasks.addLast(it) })
        assertFalse(second.ready.value)
        second.save(reply)
        second.remove(edit.id)
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
        assertTrue(second.ready.value)
        assertEquals(listOf(reply, create), store().drafts.value)
        second.save(edit)
        second.invalidate()
        tasks.removeFirst().run()
        assertEquals(listOf(reply, create), store().drafts.value)
    }

    @Test fun writeFailureRetainsPriorGrantAndAllowsExplicitRetry() {
        val data = store()
        data.save(reply)
        val replacement = reply.copy(attachments = emptyList())
        disk.broken = true
        data.save(replacement)
        assertTrue(data.writeFailed.value)
        assertTrue(disk.released.isEmpty())
        assertEquals(listOf(reply), store().drafts.value)
        disk.broken = false
        data.save(replacement)
        assertFalse(data.writeFailed.value)
        assertEquals(listOf(setOf(file)), disk.released)
        assertEquals(listOf(replacement), store().drafts.value)
    }
}
