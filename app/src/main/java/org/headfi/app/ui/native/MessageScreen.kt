package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.theme.GlassPanel

@Composable
internal fun MessageScreen(page: FeatureScope) {
    val state = page.load { html, finalUrl ->
        MessageParser.parse(html, finalUrl, page.url, page.session.username)
    }
    when (val loaded = (state as? Loadable.Ready)?.value) {
        is MessagePage.Inbox -> MessageInbox(page, state, loaded)
        is MessagePage.Conversation -> MessageConversation(page, state, loaded)
        null -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp + LocalDockInset.current)) {
            item { MessageHeader(page, "Messages") }
            loadStatus(state, "Loading conversations…", page.url, page::refresh, page::website)
        }
    }
}

@Composable
internal fun MessageHeader(page: FeatureScope, title: String, subtitle: String? = null) {
    NativeHeader(
        title, subtitle, onBack = if (page.canGoBack) page::back else null,
        onRefresh = page::refresh, onOpenBrowser = { page.website(page.url) }
    )
}

@Composable
private fun MessageInbox(page: FeatureScope, state: Loadable<MessagePage>, inbox: MessagePage.Inbox) {
    // Search terms and message data stay out of saved-instance state.
    var query by remember(inbox.url) { mutableStateOf("") }
    var filter by remember(inbox.url) { mutableStateOf(InboxFilter.ALL) }
    val act = messageActionHandler(page)
    val rows = inbox.conversations
    val matches = remember(rows, query, filter) { rows.filter { it.matches(filter, query) } }
    val count = rows.count { it.unread }
    val subtitle = buildList {
        if (inbox.navigation.pageCount > 1) add("Page ${inbox.navigation.currentPage}")
        if (rows.isNotEmpty()) add(if (count == 0) "No unread messages here" else "$count unread")
    }.joinToString("  ·  ")
    NativePullToRefresh(state.isRefreshing, page::refresh) {
        LazyColumn(
            state = page.listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                MessageHeader(page, "Messages", subtitle)
                if (inbox.composeUrl != null || inbox.actions.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        inbox.composeUrl?.let { url ->
                            Button(onClick = { page.form(url) }) {
                                Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("New message")
                            }
                        }
                        inbox.actions.forEach { action ->
                            TextButton(onClick = { act(action, "All conversations") }) { Text(action.label) }
                        }
                    }
                }
            }
            loadStatus(state, "", page.url, page::refresh, page::website)
            if (rows.isNotEmpty()) item {
                PageSearch(query, "Find on this page", Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { query = it }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InboxFilter.entries.forEach { choice ->
                        FilterChip(
                            selected = filter == choice, onClick = { filter = choice },
                            label = { Text(choice.title) }, shape = CircleShape,
                            leadingIcon = if (choice == InboxFilter.ALL) null else ({
                                Icon(
                                    if (choice == InboxFilter.UNREAD) Icons.Outlined.MarkEmailUnread else Icons.Outlined.StarBorder,
                                    null, Modifier.size(16.dp)
                                )
                            })
                        )
                    }
                }
            }
            if (matches.isEmpty()) item {
                EmptyState(when {
                    rows.isEmpty() -> "Your inbox is empty."
                    query.isNotBlank() -> "No conversations on this page match your search."
                    filter == InboxFilter.STARRED -> "No starred conversations on this page."
                    else -> "No unread conversations on this page."
                })
            }
            items(matches, key = { it.url }) { row -> ConversationTile(page, row, act) }
            listPages(inbox.navigation, inbox.url, page::open)
        }
    }
}

@Composable
private fun ConversationTile(page: FeatureScope, row: ConversationRow, act: (MessageAction, String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val author = row.people.firstOrNull()
    val names = row.people.joinToString(", ") { it.name }.ifBlank { row.lastAuthor ?: "Conversation" }
    val text = row.snippet?.let { snippet -> row.lastAuthor?.let { "$it · $snippet" } ?: snippet }
        ?: listOfNotNull(row.lastAuthor?.let { "Last from $it" }, row.replies?.let {
            if (it == "1") "1 reply" else "$it replies"
        }).joinToString("  ·  ")
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), radius = 22.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { page.open(row.url) }
                .padding(start = 13.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(46.dp)) {
                Avatar(author?.avatar.takeIf { page.loadImages }, author?.name ?: names, 46.dp)
                if (row.people.size > 1) {
                    val other = row.people[1]
                    Box(Modifier.align(Alignment.BottomEnd).background(colors.surface, CircleShape).padding(2.dp)) {
                        Avatar(other.avatar.takeIf { page.loadImages }, other.name, 23.dp)
                    }
                }
                if (row.unread) Box(
                    Modifier.align(Alignment.TopEnd).border(2.dp, colors.surface, CircleShape)
                        .background(colors.surface, CircleShape).padding(2.dp)
                ) { UnreadDot() }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(names, Modifier.weight(1f), color = colors.primary, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    row.lastTime?.let { time ->
                        Text(time, Modifier.widthIn(max = 108.dp), style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Text(
                    row.subject, style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (text.isNotBlank()) Text(
                    text, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
            if (row.starAction != null) {
                IconButton(onClick = { act(row.starAction, row.subject) }, modifier = Modifier.size(42.dp)) {
                    Icon(
                        if (row.starred) Icons.Filled.Star else Icons.Outlined.StarBorder,
                        row.starAction.label, tint = if (row.starred) colors.primary else colors.onSurfaceVariant
                    )
                }
            } else if (row.starred) {
                Icon(Icons.Filled.Star, "Starred", Modifier.size(22.dp), tint = colors.primary)
            }
        }
    }
}

/** Links without an inline server switch load the actual confirmation/edit form. */
@Composable
internal fun messageActionHandler(page: FeatureScope): (MessageAction, String) -> Unit {
    var pending by remember(page.url) { mutableStateOf<Pair<SiteForm, String>?>(null) }
    pending?.let { (form, subject) ->
        AppSheet(form.title, { pending = null }) {
            Text(subject, style = MaterialTheme.typography.titleMedium)
            SiteFormEditor(page, form) {
                pending = null
                // Reloading a conversation immediately after marking it unread would undo the action.
                if (form.title == "Mark unread") {
                    page.open(org.headfi.app.model.QuickDestination.CONVERSATIONS.url)
                } else page.refresh()
            }
        }
    }
    return { action, subject ->
        if (action.toggle != null) pending = action.toggle to subject else page.form(action.url)
    }
}
