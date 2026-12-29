package org.headfi.app.net.xenforo

/** Private message data stays in the active screen. Do not serialize it into navigation state. */
internal sealed interface MessagePage {
    val url: String
    val navigation: PageNav

    data class Inbox(
        override val url: String,
        override val navigation: PageNav,
        val composeUrl: String?,
        val conversations: List<ConversationRow>,
        val actions: List<MessageAction>
    ) : MessagePage

    data class Conversation(
        override val url: String,
        override val navigation: PageNav,
        val subject: String,
        val participants: List<MessagePerson>,
        val entries: List<MessageEntry>,
        val actions: List<MessageAction>,
        val reply: SiteForm?,
        val replyUrl: String?,
        val targetId: Long?,
        val locked: Boolean
    ) : MessagePage
}

internal data class MessagePerson(val name: String, val profile: String?, val avatar: String?)
internal data class MessageAction(
    val label: String,
    val url: String,
    val toggle: SiteForm? = null
) {
    fun named(name: String) = copy(
        label = name,
        toggle = toggle?.copy(title = name, submitters = listOf(SiteSubmit(name)))
    )
}
internal data class MessageFile(val name: String, val url: String)

internal enum class InboxFilter(val title: String) { ALL("All"), UNREAD("Unread"), STARRED("Starred") }

internal data class ConversationRow(
    val subject: String,
    val url: String,
    val people: List<MessagePerson>,
    val snippet: String?,
    val lastAuthor: String?,
    val lastTime: String?,
    val replies: String?,
    val unread: Boolean,
    val starred: Boolean,
    val starAction: MessageAction?
) {
    fun matches(filter: InboxFilter, query: String): Boolean {
        if (filter == InboxFilter.UNREAD && !unread || filter == InboxFilter.STARRED && !starred) return false
        val term = query.trim()
        return term.isBlank() || subject.contains(term, true) ||
            people.any { it.name.contains(term, true) } || lastAuthor?.contains(term, true) == true ||
            snippet?.contains(term, true) == true
    }
}

internal data class MessageEntry(
    val id: Long?,
    val sender: MessagePerson,
    val mine: Boolean,
    val unread: Boolean,
    val time: String?,
    val blocks: List<PostBlock>,
    val attachments: List<MessageFile>,
    val actions: List<MessageAction>
) {
    /** Quote just the author's own text. Never copy nested quotes, hidden content or active tags. */
    fun quote(): String? {
        val text = blocks.filterIsInstance<PostBlock.Paragraph>()
            .joinToString("\n") { it.content.text }.trim().takeIf(String::isNotBlank) ?: return null
        val author = plain(sender.name).replace('"', '’').replace('\n', ' ')
        return "[QUOTE=\"$author\"]\n${plain(text)}\n[/QUOTE]\n"
    }

    private fun plain(input: String) = input.replace('[', '［').replace(']', '］')
}
