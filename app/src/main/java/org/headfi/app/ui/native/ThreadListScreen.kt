package org.headfi.app.ui.native

import androidx.compose.foundation.horizontalScroll
import org.headfi.app.ui.components.LocalDockInset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.headfi.app.data.ContentRepository
import org.headfi.app.net.xenforo.ThreadSummary
import org.headfi.app.net.xenforo.withPreview
import org.headfi.app.net.xenforo.XenForoUrls

private enum class PageOrder(val label: String) {
    DEFAULT("Site order"), REPLIES("Most replies"), VIEWS("Most views"), NAME("Title A–Z")
}

@Composable
fun ThreadListScreen(
    destination: NativeDestination.ThreadList,
    loadImages: Boolean,
    repository: ContentRepository,
    refreshToken: Int,
    canGoBack: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenDestination: (NativeDestination) -> Unit,
    onOpenProfile: (String) -> Unit,
    onOpenThread: (ThreadSummary) -> Unit
) {
    val url = destination.url
    val state = rememberContent(url, refreshToken) { repository.threadList(url) }
    val page = (state as? Loadable.Ready)?.value
    val search = XenForoUrls.pathOf(url).startsWith("/search/")
    val watched = XenForoUrls.pathOf(url).startsWith("/watched/")
    val title = destination.title.ifBlank { page?.title ?: "Threads" }
    var filters by rememberSaveable(url) { mutableStateOf(false) }
    var query by rememberSaveable(url) { mutableStateOf("") }
    var unreadOnly by rememberSaveable(url) { mutableStateOf(false) }
    var order by rememberSaveable(url) { mutableStateOf(PageOrder.DEFAULT) }
    val visible = remember(page, query, unreadOnly, order) {
        val term = query.trim()
        val matches = page?.threads.orEmpty().filter { row ->
            (!unreadOnly || row.isUnread) && (term.isEmpty() ||
                listOfNotNull(row.title, row.author, row.forumName, row.snippet, row.prefix, row.lastPoster)
                    .any { it.contains(term, ignoreCase = true) })
        }
        when (order) {
            PageOrder.DEFAULT -> matches
            PageOrder.NAME -> matches.sortedBy { it.title.lowercase() }
            PageOrder.REPLIES -> matches.sortedByDescending { it.replyCount }
            PageOrder.VIEWS -> matches.sortedByDescending { it.viewCount }
        }
    }
    val subtitle = page?.let {
        val noun = if (search) "result" else "thread"
        val count = if (visible.size == it.threads.size) visible.size.toString() else "${visible.size} of ${it.threads.size}"
        val source = if (it.isPartial) "Latest" else "Page ${it.pageNav.currentPage}"
        "$source  ·  $count $noun${if (it.threads.size == 1) "" else "s"}"
    }
    NativePullToRefresh(isRefreshing = state.isRefreshing, onRefresh = onRefresh) {
        LazyColumn(
            state = state.listPosition(listState),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current)
        ) {
            item {
                NativeHeader(
                    title = title, subtitle = subtitle,
                    onBack = if (canGoBack) onBack else null,
                    onRefresh = onRefresh, onOpenBrowser = { onOpenWeb(url) }
                )
            }
            loadStatus(state, if (search) "Searching Head-Fi…" else "Loading threads…", url, onRefresh, onOpenWeb)
            if (page != null) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        page.postThreadUrl?.let { editor ->
                            Button(onClick = {
                                val target = nativeDestinationFor(editor) as? NativeDestination.ForumReply
                                if (target != null) onOpenDestination(target.copy(title = title)) else onOpenWeb(editor)
                            }, contentPadding = PaddingValues(horizontal = 16.dp)) {
                                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("New thread")
                            }
                        }
                        if (page.threads.isNotEmpty()) {
                            FilterChip(
                                selected = filters, onClick = {
                                    filters = !filters
                                    if (!filters) {
                                        query = ""
                                        unreadOnly = false
                                        order = PageOrder.DEFAULT
                                    }
                                }, shape = CircleShape,
                                leadingIcon = { Icon(if (filters) Icons.Outlined.Close else Icons.Outlined.Tune, null, Modifier.size(16.dp)) },
                                label = { Text(if (filters) "Clear filters" else "Filter page") }
                            )
                        }
                        if (!page.isPartial) {
                            TextButton(onClick = { onOpenWeb(if (search) XenForoUrls.BASE + "/search/" else url) }) {
                                Icon(Icons.Outlined.Language, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(when {
                                    search -> "Advanced search"
                                    watched -> "Manage watches"
                                    XenForoUrls.isForum(url) -> "Forum tools"
                                    else -> "Site options"
                                })
                            }
                        }
                    }
                    if (filters) {
                        PageSearch(
                            query, "Title, author or keyword", Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                        ) { query = it }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (unreadOnly || page.threads.any { it.isUnread }) FilterChip(
                                unreadOnly, { unreadOnly = !unreadOnly }, label = { Text("Unread") }, shape = CircleShape
                            )
                            OrderMenu(order, page.threads) { order = it }
                        }
                    }
                }
                if (page.isPartial) item { PartialFeedNotice { onOpenWeb(url) } }
                if (visible.isEmpty()) item {
                    EmptyState(when {
                        page.threads.isNotEmpty() -> "No matches on this page. Clear the filters or try another page."
                        search -> "No matches. Try another search or change your search filters."
                        watched -> "No watched threads here yet."
                        else -> "No threads on this page."
                    })
                }
                // Multiple search results may point to the same URL.
                itemsIndexed(visible, key = { index, row -> "$index:${row.url}" }) { _, row ->
                    Box(Modifier.padding(vertical = 5.dp)) {
                        ThreadRow(
                            thread = remember(row, refreshToken) {
                                row.withPreview(null, repository.feedImage(row.threadId), repository.readPage(row.threadId))
                            },
                            showForum = !XenForoUrls.isForum(url), loadImages = loadImages,
                            onProfile = onOpenProfile, onClick = { onOpenThread(row) },
                            menu = { ThreadMenu(row, onOpenDestination, onOpenWeb) }
                        )
                    }
                }
                listPages(page.pageNav, url) { next -> onOpenDestination(destination.copy(url = next)) }
            }
        }
    }
}

@Composable
private fun ThreadMenu(
    row: ThreadSummary,
    onOpenDestination: (NativeDestination) -> Unit,
    onOpenWeb: (String) -> Unit
) {
    val first = XenForoUrls.threadRoot(row.url)
    if (first == null && XenForoUrls.postId(row.url) == null) return
    var expanded by remember(row.url) { mutableStateOf(false) }
    val open: (String) -> Unit = { target ->
        expanded = false
        if (nativeDestinationFor(target) is NativeDestination.Thread) {
            onOpenDestination(NativeDestination.Thread(target, row.title, row.authorProfileUrl.takeIf { row.snippet == null }))
        } else onOpenWeb(target)
    }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Outlined.MoreHoriz, "Thread options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            if (XenForoUrls.postId(row.url) != null) {
                DropdownMenuItem(text = { Text("Matched post") }, onClick = { open(row.url) })
            }
            if (first != null) {
                DropdownMenuItem(text = { Text("First post") }, onClick = { open(first) })
            }
            row.unreadUrl?.let {
                DropdownMenuItem(text = { Text("First unread") }, onClick = { open(it) })
            }
            row.lastPostUrl?.let {
                DropdownMenuItem(text = { Text("Latest reply") }, onClick = { open(it) })
            }
            DropdownMenuItem(
                text = { Text("Full website") },
                trailingIcon = { Icon(Icons.Outlined.Language, null) },
                onClick = { expanded = false; onOpenWeb(row.url) }
            )
        }
    }
}

@Composable
private fun OrderMenu(order: PageOrder, rows: List<ThreadSummary>, select: (PageOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = order != PageOrder.DEFAULT, onClick = { expanded = true }, shape = CircleShape,
            label = { Text(order.label) },
            trailingIcon = { Icon(Icons.Outlined.ExpandMore, "Sort page", Modifier.size(16.dp)) }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PageOrder.entries.forEach { option ->
                if (option == PageOrder.REPLIES && rows.none { it.replyCount != null }) return@forEach
                if (option == PageOrder.VIEWS && rows.none { it.viewCount != null }) return@forEach
                DropdownMenuItem(
                    text = { Text(option.label) },
                    trailingIcon = { if (option == order) Icon(Icons.Outlined.Check, null) },
                    onClick = {
                        select(option)
                        expanded = false
                    }
                )
            }
        }
    }
}
