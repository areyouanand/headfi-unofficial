package org.headfi.app.ui.native

import android.widget.Toast
import org.headfi.app.ui.components.LocalDockInset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.RecentThread
import org.headfi.app.net.xenforo.ForumPost
import org.headfi.app.net.xenforo.PostBlock
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.net.xenforo.XenForoUrls

@Composable
fun ThreadScreen(
    destination: NativeDestination.Thread,
    repository: ContentRepository,
    refreshToken: Int,
    canGoBack: Boolean,
    textScale: Float,
    loadImages: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenDestination: (NativeDestination) -> Unit,
    onOpenExternal: (String) -> Unit,
    onReadPost: (String, String) -> Unit = { _, _ -> },
    onResolvedUrl: (String) -> Unit = {},
    history: List<RecentThread> = emptyList(),
    canCheckUpdates: Boolean = false
) {
    val context = LocalContext.current
    // Refresh the resolved page. A second /unread may be a different page after reading.
    var refreshUrl by remember(destination.url) { mutableStateOf(destination.url) }
    val state = rememberContent(destination.url, refreshToken) {
        repository.threadPosts(refreshUrl)
    }
    val ready = state as? Loadable.Ready
    val page = ready?.value
    val title = page?.title ?: destination.title.ifBlank { "Thread" }
    val scope = rememberCoroutineScope()
    var watchDialog by remember(destination.url) { mutableStateOf(false) }
    var watchBusy by remember(destination.url) { mutableStateOf(false) }
    var watchOverride by remember(destination.url, refreshToken) { mutableStateOf<Boolean?>(null) }
    var reactionBusy by remember(destination.url) { mutableStateOf<Int?>(null) }
    var reactions by remember(destination.url, page) {
        mutableStateOf<Map<Int, Int>>(emptyMap())
    }
    var image by remember(destination.url) { mutableStateOf<String?>(null) }
    val watching = watchOverride ?: page?.isWatching ?: false

    val threadUrl = page?.pageUrl ?: destination.url
    LaunchedEffect(threadUrl) { refreshUrl = threadUrl }
    val canPost = page?.loggedIn == true && !page.csrfToken.isNullOrBlank()
    val watchClick: () -> Unit = {
        if (canPost && page?.watchUrl != null) watchDialog = true else onOpenWeb(threadUrl)
    }
    val openLink: (String) -> Unit = { url ->
        when {
            XenForoUrls.isSiteUrl(url) -> {
                val target = nativeDestinationFor(url)
                if (target != null) onOpenDestination(target) else onOpenWeb(url)
            }
            url.startsWith("https://") || url.startsWith("http://") -> onOpenExternal(url)
        }
    }

    NativePullToRefresh(isRefreshing = state.isRefreshing, onRefresh = onRefresh) {
        if (ready == null || page == null) {
            // Don't let a temporary one-row loading view reset the thread's LazyListState.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                NativeHeader(
                    title = title, onBack = onBack.takeIf { canGoBack }, onRefresh = onRefresh,
                    onOpenBrowser = { onOpenWeb(destination.url) }
                )
                when (state) {
                    is Loadable.Error -> ErrorState(
                        message = state.message, onRetry = onRefresh,
                        onOpenBrowser = { onOpenWeb(destination.url) }
                    )
                    is Loadable.Verification -> VerificationState(
                        onVerify = { onOpenWeb(destination.url) },
                        url = destination.url, onRetry = onRefresh
                    )
                    else -> LoadingState("Loading discussion…")
                }
            }
            return@NativePullToRefresh
        }

        val participants = remember(page) { page.posts.map { it.author }.distinct() }
        val writing = LocalForumWriting.current
        val selected = writing?.selected(threadUrl).orEmpty()
        fun composeReply(url: String) {
            onOpenDestination(NativeDestination.ForumReply(url, title, participants))
        }
        val reply: (() -> Unit)? = if (page.replyLocked) null else {
            {
                val siteEditor = page.pageUrl?.let(XenForoUrls::replyUrl)
                if (!page.loggedIn || siteEditor == null) onOpenWeb(siteEditor ?: threadUrl)
                else composeReply(page.replyUrl ?: siteEditor)
            }
        }
        val starter = remember(page, destination) {
            page.posts.firstOrNull { it.isFirstPost }?.profileUrl ?: destination.starterProfile
        }
        val openPage: (String) -> Unit = { url ->
            if (XenForoUrls.isSiteUrl(url)) onOpenDestination(NativeDestination.Thread(url, title, starter))
        }
        fun react(post: ForumPost, choice: Int? = null, likeOnly: Boolean = false) {
            val id = post.postId
            val csrf = page.csrfToken
            val postUrl = page.linkTo(post) ?: threadUrl
            if (id == null || !canPost || csrf.isNullOrBlank()) {
                if (!likeOnly) onOpenWeb(postUrl)
            } else if (reactionBusy == null) {
                val current = reactions[id] ?: post.initialReaction
                val request = post.reactionRequest(current, choice, likeOnly) ?: return
                reactionBusy = id
                scope.launch {
                    val ok = try {
                        repository.react(request.url, csrf, request.submitted)
                    } finally {
                        reactionBusy = null
                    }
                    if (ok) {
                        reactions = reactions + (id to request.next)
                        repository.invalidate(destination.url)
                        if (threadUrl != destination.url) repository.invalidate(threadUrl)
                    } else if (likeOnly) {
                        Toast.makeText(context, "Head-Fi couldn’t confirm the like.", Toast.LENGTH_SHORT).show()
                    } else onOpenWeb(postUrl)
                }
            }
        }

        val saved = remember(destination, threadUrl) {
            history.lastReadIn(threadUrl)?.url?.let(XenForoUrls::postId)
        }
        val firstUnread = remember(page, saved, destination.afterPostId) {
            destination.afterPostId?.let { tail -> page.posts.indexOfFirst { (it.postId ?: 0) > tail } }
                ?: page.firstUnreadIndex(saved)
        }
        val newer = rememberNewPosts(page, repository,
            canCheckUpdates && !state.isRefreshing && image == null && !watchDialog)
        val floatingReply = reply.takeIf { page.loggedIn }
        val expanded by remember(listState) {
            derivedStateOf { listState.firstVisibleItemIndex == 0 || !listState.canScrollForward }
        }
        val target = rememberReadingPosition(
            destination, page, title, listState, onReadPost, onResolvedUrl
        )
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = LocalDockInset.current +
                if (floatingReply != null || newer != null) 76.dp else 20.dp)
        ) {
            // All preamble content must be one item so indices always map to post + 1.
            item(key = "thread-head") {
                Column {
                    NativeHeader(
                        title = title,
                        subtitle = if (page.posts.size == 1) "1 post on this page"
                            else "${page.posts.size} posts on this page",
                        onBack = onBack.takeIf { canGoBack },
                        onRefresh = onRefresh,
                        onOpenBrowser = { onOpenWeb(threadUrl) },
                        isWatching = watching,
                        onWatch = watchClick
                    )
                    ready.refreshError?.let { RefreshErrorBanner(it, onRefresh) }
                    if (page.poll != null) {
                        ThreadPollCard(page.poll, onRefresh = {
                            repository.invalidate(threadUrl)
                            onRefresh()
                        }, onWebsite = { onOpenWeb(threadUrl) })
                    } else page.pollTitle?.let { question ->
                        FilledTonalButton(
                            onClick = { onOpenWeb(threadUrl) },
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) { Text("View poll · $question") }
                    }
                    if (page.targetPostId != null && page.posts.none { it.postId == page.targetPostId }) {
                        TextButton(onClick = { onOpenWeb(destination.url) }) {
                            Text("Post missing from this page • Check on Head-Fi")
                        }
                    }
                    ThreadPager(page, openPage)
                }
            }
            itemsIndexed(
                items = page.posts,
                key = { index, post -> "post-${post.postId}-$index" }
            ) { index, post ->
                val selectedReaction = post.postId?.let(reactions::get) ?: post.initialReaction
                val active = selectedReaction != 0
                // Divider and card share a lazy item to keep deep-link and saved offsets stable.
                if (index == firstUnread) UnreadDivider()
                ReaderPostCard(
                    post = post,
                    permalink = post.permalink ?: page.linkTo(post) ?: threadUrl,
                    highlighted = target != null && target == post.postId,
                    textScale = textScale,
                    loadImages = loadImages,
                    reacted = active,
                    reactionCount = post.countWithReaction(selectedReaction),
                    selectedReaction = selectedReaction,
                    onChooseReaction = if (canPost && post.reactionChoices.isNotEmpty()) {
                        { choice -> react(post, choice) }
                    } else null,
                    canReact = reactionBusy == null,
                    onReact = { react(post) },
                    onQuote = post.quoteUrl?.takeIf { !page.replyLocked }?.let { url -> { composeReply(url) } },
                    onMultiQuote = post.quoteUrl?.takeIf { !page.replyLocked && writing != null }?.let { url ->
                        {
                            if (writing?.toggle(threadUrl, url) == false) {
                                Toast.makeText(context, "You can select up to 10 posts per reply.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    quoteSelected = post.quoteUrl in selected,
                    onReply = reply,
                    onOpenSite = { link ->
                        when (val target = nativeDestinationFor(link)) {
                            is NativeDestination.Member -> openLink(link)
                            is NativeDestination.ForumReply -> onOpenDestination(target.copy(title = title, participants = participants))
                            else -> onOpenWeb(link)
                        }
                    },
                    onOpenLink = openLink,
                    onImage = { image = it },
                    isOriginalPoster = post.isStarter(starter),
                    onDoubleTapLike = if (post.offersDoubleTapLike(canPost, active)) {
                        { react(post, likeOnly = true) }
                    } else null
                )
            }
            item(key = "thread-footer") {
                Column {
                    ThreadPager(page, openPage)
                    if (reply != null && !page.loggedIn) Button(
                        onClick = reply,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    ) { Text("Sign in to reply") }
                    else if (page.replyLocked) Text("This thread is closed to replies.", Modifier.padding(16.dp))
                }
            }
        }
        ThreadActions(expanded, floatingReply, newer?.let { link ->
            {
                repository.invalidate(link)
                repository.invalidate(threadUrl)
                repository.invalidate(destination.url)
                onOpenDestination(NativeDestination.Thread(link, title, starter, page.posts.lastOrNull()?.postId))
            }
        }, quoteCount = selected.size, clearQuotes = { writing?.clear(threadUrl) })
    }

    if (watchDialog && page != null) {
        WatchThreadDialog(watching, watchBusy, onDismiss = { watchDialog = false }) { email ->
            val endpoint = page.watchUrl
            val csrf = page.csrfToken
            if (endpoint == null || csrf == null) {
                watchDialog = false
                onOpenWeb(threadUrl)
            } else {
                scope.launch {
                    watchBusy = true
                    val ok = if (watching) repository.unwatchThread(endpoint, csrf)
                    else repository.watchThread(endpoint, csrf, email)
                    watchBusy = false
                    watchDialog = false
                    if (ok) {
                        watchOverride = !watching
                        repository.invalidateAll()
                    } else onOpenWeb(threadUrl)
                }
            }
        }
    }
    image?.let { selected ->
        val gallery = remember(page) {
            page?.posts.orEmpty().flatMap { post ->
                post.blocks.filterIsInstance<PostBlock.Image>().map { it.url }
            }.distinct()
        }
        ImageViewerDialog(
            url = selected, onDismiss = { image = null }, onOpenExternal = onOpenExternal,
            gallery = gallery, onSelect = { image = it }
        )
    }
}

/** Align a new deep link once. Scrolling and refresh must never pull the reader back to it. */
@Composable
private fun rememberReadingPosition(
    destination: NativeDestination.Thread,
    page: ThreadPostsPage,
    title: String,
    state: LazyListState,
    onReadPost: (String, String) -> Unit,
    onResolvedUrl: (String) -> Unit
): Int? {
    val reportRead by rememberUpdatedState(onReadPost)
    val reportUrl by rememberUpdatedState(onResolvedUrl)
    val currentPage by rememberUpdatedState(page)
    val currentTitle by rememberUpdatedState(title)
    val requestedUrl = destination.url
    var focus by remember(destination) { mutableStateOf(page.initialPost(destination.afterPostId)) }
    LaunchedEffect(state, destination) {
        val index = page.posts.indexOfFirst { it.postId != null && it.postId == focus }
        if (index >= 0 && state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0) {
            state.scrollToItem(index + 1)
        } else focus = null
        val resolved = page.pageUrl ?: requestedUrl
        reportUrl(resolved)
        snapshotFlow {
            val info = state.layoutInfo
            val visible = info.visibleItemsInfo
            val posts = currentPage.posts
            if (state.isScrollInProgress) {
                null
            } else {
                val item = visible.firstOrNull { i ->
                    i.index in 1..posts.size && posts[i.index - 1].postId == focus && focus != null
                } ?: visible.lastOrNull { i ->
                    !state.canScrollForward && i.index in 1..posts.size
                } ?: visible.firstOrNull { i ->
                    i.index in 1..posts.size && i.offset + i.size > info.viewportEndOffset / 5
                } ?: visible.lastOrNull { it.index in 1..posts.size }
                item?.let { posts[it.index - 1] }
            }
        }.distinctUntilChanged().collect { post ->
            if (post == null) {
                focus = null
            } else {
                currentPage.linkTo(post)?.let { link ->
                    reportUrl(link)
                    reportRead(link, currentTitle)
                }
            }
        }
    }
    return focus
}

@Composable
private fun ThreadPager(page: ThreadPostsPage, open: (String) -> Unit) {
    val nav = page.pageNav
    if (!nav.hasPrevious && !nav.hasNext && !nav.hasFirst && !nav.hasLast) return
    PaginationRow(
        label = "Page ${nav.currentPage} of ${nav.pageCount}",
        hasFirst = nav.hasFirst, hasPrevious = nav.hasPrevious,
        hasNext = nav.hasNext, hasLast = nav.hasLast,
        onFirst = { nav.firstUrl?.let(open) },
        onPrevious = { nav.previousUrl?.let(open) },
        onNext = { nav.nextUrl?.let(open) },
        onLast = { nav.lastUrl?.let(open) },
        pageCount = nav.pageCount,
        currentPage = nav.currentPage,
        onJumpToPage = page.pageUrl?.let { pageUrl ->
            { target -> open(XenForoUrls.pageUrl(pageUrl, target)) }
        }
    )
}

@Composable
private fun WatchThreadDialog(
    watching: Boolean,
    busy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean) -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (watching) "Stop watching?" else "Watch this thread") },
        text = {
            if (watching) Text("You’ll stop receiving updates about new replies.")
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Choose how Head-Fi should notify you about new replies.")
                Button(onClick = { onConfirm(false) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Alerts only")
                }
                FilledTonalButton(
                    onClick = { onConfirm(true) }, enabled = !busy, modifier = Modifier.fillMaxWidth()
                ) { Text("Alerts and email") }
            }
        },
        confirmButton = {
            if (watching) {
                TextButton(onClick = { onConfirm(false) }, enabled = !busy) { Text("Stop watching") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } }
    )
}
