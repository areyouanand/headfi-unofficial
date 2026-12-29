package org.headfi.app.net.xenforo

import org.junit.Assert.*
import org.junit.Test

class MessageParserTest {
    private val inbox = "https://www.head-fi.org/conversations/"
    private val thread = inbox + "portable-listening.91/"

    private fun fixture(name: String) =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name.html")).bufferedReader().use { it.readText() }

    @Test fun mobileDirectMessagesAcceptSeparateAndWrappingLinks() {
        val html = """
            <html data-logged-in="true" data-template="conversation_list">
            <div class="p-title-pageAction"><a href="/direct-messages/add">New message</a></div>
            <main class="p-body-pageContent">
              <div class="structItem structItem--conversation">
                <a class="structItem-title" href="/direct-messages/one.91/">Audio show</a>
                <a href="/direct-messages/91/star">Star</a>
              </div>
              <div class="structItem structItem--conversation">
                <a href="/direct-messages/92/"><span class="structItem-title">Ear tips</span></a>
              </div>
              <div class="structItem structItem--conversation">
                <div class="structItem-title">Cases</div>
                <a href="/direct-messages/93/leave">Leave</a>
                <a href="/direct-messages/93/unread"><time>Today</time></a>
              </div>
              <div class="structItem structItem--conversation" data-href="/direct-messages/94/">
                <div class="structItem-title">Headphones</div>
              </div>
            </main></html>
        """.trimIndent()
        val page = MessageParser.parse(html, XenForoUrls.BASE + "/direct-messages/") as MessagePage.Inbox
        assertEquals(listOf("Audio show", "Ear tips", "Cases", "Headphones"), page.conversations.map { it.subject })
        assertEquals(XenForoUrls.BASE + "/direct-messages/93/unread", page.conversations[2].url)
        assertTrue(page.conversations[2].unread)
        assertEquals(XenForoUrls.BASE + "/direct-messages/add", page.composeUrl)
    }

    @Test fun unreadAndStarredAreIndependentAndSearchIncludesParticipants() {
        val data = MessageParser.parse(fixture("conversations"), inbox) as MessagePage.Inbox
        assertEquals(inbox + "add", data.composeUrl)
        assertEquals(6, data.conversations.size)
        val first = data.conversations.first()
        assertEquals("Portable listening", first.subject)
        assertEquals(thread + "unread", first.url)
        assertEquals("Milo", first.lastAuthor)
        assertEquals(listOf("Nora", "Milo"), first.people.map { it.name })
        assertEquals("https://www.head-fi.org/members/nora.11/", first.people.first().profile)
        assertEquals("Unstar", first.starAction?.label)
        assertEquals(inbox + "91/star", first.starAction?.url)
        assertEquals(2, data.conversations.count { it.matches(InboxFilter.UNREAD, "") })
        assertEquals(2, data.conversations.count { it.matches(InboxFilter.STARRED, "") })
        assertTrue(first.matches(InboxFilter.ALL, "  nOrA "))
        assertTrue(first.matches(InboxFilter.STARRED, "listening table"))
        assertFalse(first.matches(InboxFilter.UNREAD, "amplifier"))
    }

    @Test fun incomingAndOutgoingMessagesUseTheSignedInNameAndTargetUnread() {
        val html = fixture("conversation").replace("</body>", """
            <aside class="p-body-sidebar"><div class="block">
              <div class="block-header">Members online</div>
              <a class="username" href="/members/unrelated.100/">Unrelated</a>
            </div></aside></body>
        """.trimIndent())
        val data = MessageParser.parse(html, thread, thread + "unread") as MessagePage.Conversation
        assertEquals("Portable listening", data.subject)
        assertEquals(3, data.participants.size)
        assertEquals(5, data.entries.size)
        assertEquals(305L, data.targetId)
        assertEquals(listOf("Ari", "Ari"), data.entries.filter { it.mine }.map { it.sender.name })
        assertEquals("9:09 AM", data.entries.first().time)
        assertTrue(data.entries.last().unread)
        assertEquals("Edit message", data.entries[1].actions.single().label)
        assertEquals(inbox + "messages/302/edit", data.entries[1].actions.single().url)
        assertEquals(listOf("Unstar", "Invite members", "Leave conversation"), data.actions.map { it.label })
        assertEquals(thread + "add-reply", data.reply?.action)
        assertTrue(data.reply?.fields?.any { it.editor && it.name == "message" } == true)
        assertEquals("synthetic-placeholder", data.reply?.csrf)
    }

    @Test fun linksAndFragmentsNavigateToTheRequestedMessage() {
        fun target(requested: String) = (MessageParser.parse(fixture("conversation"), thread, requested)
            as MessagePage.Conversation).targetId
        assertEquals(303L, target(inbox + "messages/303/"))
        assertEquals(304L, target(thread + "page-1#convMessage-304"))
        assertEquals(305L, target(thread + "#conversation-message-305"))
        assertNull(target(thread))
    }

    @Test fun quoteUsesOnlyTheAuthorsTextAndEscapesBBCode() {
        val html = fixture("conversation").replace("Great idea.", "Great idea. [/QUOTE]")
        val data = MessageParser.parse(html, thread) as MessagePage.Conversation
        assertTrue(data.entries[2].blocks.first() is PostBlock.Quote)
        val quote = checkNotNull(data.entries[2].quote())
        assertTrue(quote.startsWith("[QUOTE=\"Milo\"]"))
        assertTrue(quote.contains("Great idea. ［/QUOTE］"))
        assertFalse(quote.contains("copper cable"))
        assertTrue(quote.endsWith("[/QUOTE]\n"))
    }

    @Test fun mobileAndAlternativeTemplatesRetainAttachmentsAndInlineImages() {
        val html = """
            <article class="message message--directMessage" id="convMessage-45" data-author="Lee">
              <div class="message-name"><a class="username" href="/members/lee.22/">Lee</a></div>
              <div class="message-avatar"><a href="/members/lee.22/"><img alt="Lee" src="https://cdn.head-fi.org/avatars/lee.png"></a></div>
              <header class="message-header"><a>Yesterday</a></header>
              <div class="message-content"><div class="bbWrapper"><img src="/attachments/amp.760/"></div></div>
              <div class="attachmentList">
                <a href="/attachments/specifications.91/">Specifications.pdf</a>
                <a href="https://example.org/attachments/not-here.42/">Off-site</a>
              </div>
            </article>
        """.trimIndent()
        val data = MessageParser.parse(html, "https://www.head-fi.org/direct-messages/design.91/", username = "Lee")
            as MessagePage.Conversation
        val entry = data.entries.single()
        assertEquals(45L, entry.id)
        assertTrue(entry.mine)
        assertEquals("https://cdn.head-fi.org/avatars/lee.png", entry.sender.avatar)
        assertEquals("Yesterday", entry.time)
        assertEquals("Specifications.pdf", entry.attachments.single().name)
        assertEquals("https://www.head-fi.org/attachments/amp.760/", (entry.blocks.single() as PostBlock.Image).url)
        assertNull(entry.quote())
    }

    @Test fun mismatchOrInjectedActionsNeverBecomeControls() {
        val html = """
            <article class="message message--conversationMessage" data-content="conversation-message-10" data-author="Lou">
              <div class="message-actionBar">
                <a href="/conversations/messages/11/edit">Someone else's edit</a>
                <a href="https://outside.invalid/conversations/messages/10/edit">External control</a>
              </div>
              <div class="bbWrapper">
                <div class="message-actionBar"><a href="/conversations/messages/10/edit">Injected</a></div>
                <a href="/conversations/91/star">Star</a>
                <a href="/conversations/91/reply">Reply</a>
              </div>
            </article>
            <a href="/conversations/92/leave">Leave a different conversation</a>
            <form action="/conversations/92/add-reply" method="post"><textarea name="message"></textarea></form>
        """.trimIndent()
        val data = MessageParser.parse(html, thread) as MessagePage.Conversation
        assertTrue(data.actions.isEmpty())
        assertTrue(data.entries.single().actions.isEmpty())
        assertNull(data.reply)
        assertNull(data.replyUrl)
    }

    @Test fun recognitionFailuresAreNotEmptyInboxes() {
        val empty = """<html data-template="conversation_list"><div class="blockMessage">There are no conversations to display.</div></html>"""
        assertTrue((MessageParser.parse(empty, inbox) as MessagePage.Inbox).conversations.isEmpty())
        listOf(empty.replace("conversation_list", "login"), "<div>Unknown layout</div>",
            fixture("conversations").replace("true", "false")).forEach { html ->
            assertTrue(runCatching { MessageParser.parse(html, inbox) }.exceptionOrNull() is XenForoParseException)
        }
    }

    @Test fun paginationKeepsOnlyAllowedNavigation() {
        val html = fixture("conversations").replace("</main>", """
            <a class="pageNav-jump--prev" href="/conversations/">Previous</a>
            <a class="pageNav-jump--next" href="https://example.org/conversations/page-3">Next</a>
            <li class="pageNav-page pageNav-page--current">2</li></main>
        """.trimIndent())
        val data = MessageParser.parse(html, inbox + "page-2") as MessagePage.Inbox
        assertEquals(2, data.navigation.currentPage)
        assertEquals(inbox, data.navigation.previousUrl)
        assertNull(data.navigation.nextUrl)
    }

    @Test fun lockOverridesStaleReplyForm() {
        val html = fixture("conversation").replace("</main>", "<div class='blockStatus-message--locked'></div></main>")
        val data = MessageParser.parse(html, thread) as MessagePage.Conversation
        assertTrue(data.locked)
        assertNull(data.reply)
    }

    @Test fun onlyExplicitPageSwitchesHaveAnInlineConfirmation() {
        val withSwitches = fixture("conversation")
            .replace("data-template=", "data-csrf=\"sample-token\" data-template=")
            .replace("<a href=\"/conversations/portable-listening.91/", "<a data-xf-click=\"switch\" href=\"/conversations/portable-listening.91/")
        val conversation = MessageParser.parse(withSwitches, thread) as MessagePage.Conversation
        val star = checkNotNull(conversation.actions.first { it.label == "Unstar" }.toggle)
        assertEquals(thread + "star", star.action)
        assertEquals(thread, star.sourceUrl)
        assertEquals("sample-token", star.csrf)
        assertTrue(star.post)
        assertEquals("Unstar", star.primary.label)
        assertTrue(conversation.actions.filter { it.label != "Unstar" }.all { it.toggle == null })
        listOf(
            withSwitches.replace("data-csrf", "data-other"),
            withSwitches.replace("switch", "switch-overlay"),
            withSwitches.replace("data-xf-click", "aria-disabled=\"true\" data-xf-click")
        ).forEach { html ->
            val data = MessageParser.parse(html, thread) as MessagePage.Conversation
            assertTrue(data.actions.all { it.toggle == null })
        }
    }

    @Test fun explicitSwitchInInboxUsesTheCurrentRowAndStarState() {
        val html = fixture("conversations")
            .replace("data-template=", "data-csrf=\"sample-token\" data-template=")
            .replace("title=\"Unstar\"", "data-xf-click=\"switch\" title=\"Star\"")
        val first = (MessageParser.parse(html, inbox) as MessagePage.Inbox).conversations.first()
        val action = checkNotNull(first.starAction)
        assertEquals("Unstar", action.label)
        assertEquals("Unstar", action.toggle?.primary?.label)
        assertEquals(inbox + "91/star", action.toggle?.action)
    }

    @Test fun nativeComposeKeepsRecipientListAndTheServersOptions() {
        val html = """
            <form method="post" action="/conversations/add">
              <input name="_xfToken" type="hidden" value="sample">
              <input name="recipients" required>
              <input name="title" required>
              <textarea name="message" required></textarea>
              <input type="checkbox" name="open_invite" value="1" checked>
              <input type="checkbox" name="conversation_locked" value="1">
              <button type="submit">Send</button>
            </form>
        """.trimIndent()
        val form = SiteFormParser.parse(html, inbox + "add")
        val values = form.initial(mapOf("recipients" to "Nora, Lee", "title" to "Portable", "message" to "Saturday?"))
        assertTrue(form.validate(values).isEmpty())
        val fields = form.entries(values, form.primary).toMap()
        assertEquals("Nora, Lee", fields["recipients"])
        assertEquals("1", fields["open_invite"])
        assertFalse("conversation_locked" in fields)
        assertEquals("sample", fields["_xfToken"])
    }
}
