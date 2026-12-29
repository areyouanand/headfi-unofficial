package org.headfi.app.ui.native

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import org.headfi.app.ui.components.LocalDockInset
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.ArrowForwardIos
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.headfi.app.R
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.RecentThread
import org.headfi.app.model.*
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass

@Composable
fun HomeScreen(
    repository: ContentRepository,
    refreshToken: Int,
    session: UserSessionState,
    listState: LazyListState,
    onRefresh: () -> Unit,
    history: List<RecentThread>,
    loadImages: Boolean,
    onClearHistory: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenThread: (ThreadSummary) -> Unit
) {
    val latest = rememberContent(XenForoUrls.LATEST_THREADS_FEED, refreshToken) { repository.latestThreads() }
    val front = rememberContent(XenForoUrls.HOME, refreshToken) { repository.homeFeed() }
    val cards = (front as? Loadable.Ready)?.value.orEmpty()
    // One community listing supplies real profile links when RSS only names the author.
    val activity = rememberContent(HeadFiSection.WHATS_NEW.url, refreshToken) {
        repository.threadList(HeadFiSection.WHATS_NEW.url)
    }
    val byThread = remember(activity) {
        (activity as? Loadable.Ready)?.value?.threads.orEmpty()
            .filter { it.threadId != null }.associateBy { it.threadId }
    }
    val covers = remember(cards) {
        cards.mapNotNull { card -> XenForoUrls.threadId(card.url)?.let { it to card.imageUrl } }.toMap()
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var clearing by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    NativePullToRefresh(latest.isRefreshing || front.isRefreshing, onRefresh) {
        LazyColumn(
            state = when (tab) { 0 -> latest.listPosition(listState); 1 -> front.listPosition(listState); else -> listState }, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp + LocalDockInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item("stories") {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth >= 700.dp) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1.15f)) { CoverPager(cards, loadImages, onOpenUrl) }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                HomeShortcuts(session, onOpenUrl, onOpenWeb)
                                if (history.isNotEmpty() && tab != 2) {
                                    RecentRow(history.first(), "Continue reading", onOpenUrl)
                                } else {
                                    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                        Row(Modifier.fillMaxWidth().clickable { onOpenWeb(XenForoUrls.HOME) }
                                            .padding(18.dp), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Icon(Icons.Outlined.Language, null, tint = colors.primary)
                                            Text("Open full website", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                            Icon(Icons.AutoMirrored.Outlined.ArrowForward, null)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CoverPager(cards, loadImages, onOpenUrl)
                            HomeShortcuts(session, onOpenUrl, onOpenWeb)
                            if (history.isNotEmpty() && tab != 2) RecentRow(history.first(), "Continue reading", onOpenUrl)
                        }
                    }
                }
            }
            item("feed tabs") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        listOf("Latest", "Featured", "History").forEachIndexed { index, title ->
                            val selected = index == tab
                            Box(Modifier.clip(CircleShape).background(if (selected) colors.primary else Color.Transparent)
                                .selectable(selected, role = Role.Tab) { tab = index }.heightIn(min = 44.dp).padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center) {
                                Text(title, color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                    style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                    if (tab != 2) {
                        IconButton(onClick = onRefresh) { Icon(Icons.Outlined.Refresh, "Refresh home") }
                    } else if (history.isNotEmpty()) {
                        IconButton(onClick = { clearing = true }) { Icon(Icons.Outlined.DeleteOutline, "Clear reading history") }
                    }
                }
            }
            when (tab) {
                0 -> when (latest) {
                    is Loadable.Ready -> {
                        latest.refreshError?.let { item { RefreshErrorBanner(it, onRefresh) } }
                        val threads = latest.value.threads.distinctBy { it.url }
                        items(threads, key = { "feed-" + it.url }) { thread ->
                            val enriched = remember(thread, byThread, covers, refreshToken) {
                                thread.withPreview(byThread[thread.threadId], covers[thread.threadId],
                                    repository.readPage(thread.threadId))
                            }
                            ThreadRow(enriched, showForum = true, loadImages = loadImages,
                                onProfile = onOpenUrl, onClick = { onOpenThread(enriched) })
                        }
                    }
                    is Loadable.Loading -> item { LoadingState("Loading discussions…") }
                    else -> item { FeedFallback(latest is Loadable.Verification, onRefresh) { onOpenWeb(HeadFiSection.WHATS_NEW.url) } }
                }
                1 -> {
                    if (front is Loadable.Loading) item { LoadingState("Loading featured stories…") }
                    else if (cards.isEmpty()) item { FeedFallback(front is Loadable.Verification, onRefresh) { onOpenWeb(XenForoUrls.HOME) } }
                    if (front is Loadable.Ready) front.refreshError?.let { item { RefreshErrorBanner(it, onRefresh) } }
                    items(cards, key = { "story-" + it.url }) { card ->
                        GlassPanel(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth().clickable { onOpenUrl(card.url) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (loadImages && card.imageUrl != null) AsyncImage(
                                    model = card.imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(card.kind.title, color = colors.primary, style = MaterialTheme.typography.labelMedium)
                                    Text(card.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    if (card.excerpt.isNotBlank()) Text(card.excerpt, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                else -> {
                    if (history.isEmpty()) item { EmptyState("Recently read threads appear here when reading history is enabled.") }
                    items(history, key = { "read-" + it.url }) { entry ->
                        RecentRow(entry, "Resume thread", onOpenUrl)
                    }
                }
            }
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false }, title = { Text("Clear reading history?") },
        text = { Text("This removes saved reading positions on this device. Your watched threads and bookmarks stay on Head-Fi.") },
        confirmButton = { TextButton(onClick = { clearing = false; onClearHistory() }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } }
    )
}

@Composable
private fun HomeShortcuts(session: UserSessionState, onOpenUrl: (String) -> Unit, onOpenWeb: (String) -> Unit) {
    val signedIn = session.isSignedIn
    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(24.dp).padding(vertical = 8.dp)) {
        Shortcut("New posts", Icons.Outlined.Bolt) { onOpenUrl(HeadFiSection.WHATS_NEW.url) }
        if (signedIn) {
            Shortcut("Watched", Icons.Outlined.Visibility) { onOpenUrl(QuickDestination.WATCHED_THREADS.url) }
            Shortcut("Messages", Icons.Outlined.MailOutline, session.unreadConversations) { onOpenUrl(QuickDestination.CONVERSATIONS.url) }
            Shortcut("Alerts", Icons.Outlined.NotificationsNone, session.unreadAlerts) { onOpenUrl(QuickDestination.ALERTS.url) }
        } else {
            Shortcut("Articles", Icons.AutoMirrored.Outlined.Article) { onOpenWeb(QuickDestination.ARTICLES.url) }
            Shortcut("Members", Icons.Outlined.PeopleOutline) { onOpenUrl("${XenForoUrls.BASE}/members/") }
            Shortcut("Sign in", Icons.Outlined.PersonOutline) { onOpenWeb("${XenForoUrls.BASE}/login/") }
        }
    }
}

@Composable
private fun FeedFallback(verification: Boolean, retry: () -> Unit, open: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (verification) "Verify your session" else "The feed is unavailable",
                style = MaterialTheme.typography.titleMedium)
            Text(if (verification) "Complete Head-Fi’s check to continue." else "Try again or open the page directly on Head-Fi.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = open) { Text(if (verification) "Verify on site" else "Open website") }
                TextButton(onClick = retry) { Text("Retry") }
            }
        }
    }
}

@Composable
private fun CoverPager(cards: List<HomeFeedItem>, loadImages: Boolean, open: (String) -> Unit) {
    val covers = cards.filter { it.imageUrl != null }.take(5)
    val pager = rememberPagerState { 1 + covers.size }
    HorizontalPager(
        state = pager, contentPadding = PaddingValues(horizontal = 16.dp),
        pageSpacing = 16.dp, modifier = Modifier.fillMaxWidth()
    ) { i ->
        val story = covers.getOrNull(i - 1)
        val shape = RoundedCornerShape(28.dp)
        val fade = with(androidx.compose.ui.platform.LocalDensity.current) { 240.dp.toPx() }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
            val compact = maxWidth < 334.dp || fontScale > 1.12f
            Box(Modifier.fillMaxWidth().height((maxWidth / 2.18f).coerceIn(158.dp * fontScale.coerceIn(1f, 1.65f), 310.dp))
                .clip(shape).background(Color(0xFF093037)).border(1.dp, Color.White.copy(.45f), shape)
                .clickable(role = Role.Button) { open(story?.url ?: HeadFiSection.HEAD_GEAR.url) }) {
                if (story == null) {
                    Image(painterResource(R.drawable.gear_banner), null, Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                } else if (loadImages) {
                    AsyncImage(model = story.imageUrl, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                }
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(
                    Color(0xE3051C23), Color(0x99052024), Color.Transparent
                ), endX = if (story == null) fade else Float.POSITIVE_INFINITY)))
                Column(Modifier.fillMaxHeight().fillMaxWidth(if (story == null && fontScale < 1.35f) .61f else .94f)
                    .padding(start = 20.dp, top = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.Center) {
                    Text(story?.kind?.title?.uppercase() ?: "HEAD GEAR", color = Color(0xFF9DF5E5),
                        fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp, fontSize = 11.sp, maxLines = 1)
                    Spacer(Modifier.height(5.dp))
                    Text(story?.title ?: "Explore\nreviews", color = Color.White,
                        style = if (compact) MaterialTheme.typography.titleLarge else if (story == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                        maxLines = if (story == null || compact) 2 else 3, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.clip(CircleShape).background(Color.White.copy(.18f))
                        .border(1.dp, Color.White.copy(.44f), CircleShape).padding(horizontal = 13.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(if (story == null) "Browse gear" else "Read story", style = MaterialTheme.typography.labelMedium,
                            color = Color.White, maxLines = 1)
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(16.dp), tint = Color.White)
                    }
                }
                if (covers.isNotEmpty()) Row(Modifier.align(Alignment.BottomEnd).padding(16.dp)
                    .background(Color.Black.copy(.3f), CircleShape).padding(7.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(covers.size + 1) { index ->
                        Box(Modifier.size(if (index == i) 16.dp else 5.dp, 5.dp).background(
                            Color.White.copy(if (index == i) 1f else .56f), CircleShape))
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.Shortcut(title: String, icon: ImageVector, count: Int = 0, click: () -> Unit) {
    Column(Modifier.weight(1f).clickable(role = Role.Button, onClick = click).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BadgedBox(badge = { if (count > 0) Badge { Text(count.coerceAtMost(99).toString()) } }) {
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecentRow(entry: RecentThread, label: String, open: (String) -> Unit) {
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().clickable { open(entry.url) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(label, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForwardIos, null, Modifier.size(16.dp))
        }
    }
}

private val HomeFeedKind.title get() = when (this) {
    HomeFeedKind.THREAD -> "Forum thread"
    HomeFeedKind.REVIEW -> "Review"
    HomeFeedKind.SHOWCASE -> "Head Gear"
    HomeFeedKind.ARTICLE -> "Article"
    HomeFeedKind.OTHER -> "Head-Fi"
}
