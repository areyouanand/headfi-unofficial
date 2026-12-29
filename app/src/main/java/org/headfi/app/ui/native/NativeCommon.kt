package org.headfi.app.ui.native

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.headfi.app.data.ContentResult
import org.headfi.app.net.HeadFiUserAgent
import org.headfi.app.net.xenforo.PageNav
import org.headfi.app.net.xenforo.ThreadSummary
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.util.DownloadAndShareHelper
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** UI state for one native screen. */
sealed interface Loadable<out T> {
    data object Loading : Loadable<Nothing>

    /**
     * [refreshing] is true while a background refresh is running with the old
     * content still on screen. [refreshError] is set when that refresh failed;
     * the previously loaded content stays readable behind a small banner.
     */
    data class Ready<T>(
        val value: T,
        val refreshing: Boolean = false,
        val refreshError: String? = null
    ) : Loadable<T>
    data class Verification(val url: String) : Loadable<Nothing>
    data class Error(val message: String) : Loadable<Nothing>
}

/** True while a refresh is running over already-loaded content. */
val Loadable<*>.isRefreshing: Boolean
    get() = (this as? Loadable.Ready<*>)?.refreshing == true

/** A short loading or error list would clamp the reader's saved position to its first row. */
@Composable
internal fun Loadable<*>.listPosition(saved: LazyListState): LazyListState =
    if (this is Loadable.Ready<*>) saved else remember { LazyListState() }

/**
 * Runs [load] once per key (and again when [refreshToken] changes), mapping the
 * repository's result onto [Loadable].
 *
 * A refresh keeps the previous [Loadable.Ready] on screen (flagged as
 * refreshing) instead of resetting to [Loadable.Loading]. That avoids a blank
 * flash and, because the caller also owns its LazyListState, keeps the reader's
 * scroll position.
 */
@Composable
fun <T> rememberContent(
    key: String,
    refreshToken: Int,
    load: suspend () -> ContentResult<T>
): Loadable<T> {
    var state by remember(key) { mutableStateOf<Loadable<T>>(Loadable.Loading) }
    LaunchedEffect(key, refreshToken) {
        val previous = state as? Loadable.Ready
        state = if (previous != null) {
            Loadable.Ready(previous.value, refreshing = true)
        } else {
            Loadable.Loading
        }
        state = when (val result = load()) {
            is ContentResult.Ready -> Loadable.Ready(result.value)
            is ContentResult.NeedsVerification -> Loadable.Verification(result.url)
            is ContentResult.Failed ->
                if (previous != null) {
                    // Keep the readable page rather than replacing it with an
                    // error; the banner explains that the refresh failed.
                    Loadable.Ready(previous.value, refreshError = result.message)
                } else {
                    Loadable.Error(result.message)
                }
        }
    }
    return state
}

/**
 * Pull-to-refresh for a native screen. Material's box works here because its
 * child is a Compose LazyColumn (unlike the WebView, which needed
 * SwipeRefreshLayout — see HeadFiWebView).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun NativePullToRefresh(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit
) {
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize(),
        content = content
    )
}

/** Recovery always opens the intended site page, even if the server redirected to verification. */
internal fun LazyListScope.loadStatus(
    state: Loadable<*>,
    label: String,
    requestedUrl: String,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit
) {
    when (state) {
        Loadable.Loading -> item { LoadingState(label, requestedUrl = requestedUrl) }
        is Loadable.Error -> item {
            ErrorState(state.message, onRefresh, { onOpenWeb(requestedUrl) })
        }
        is Loadable.Verification -> item {
            VerificationState({ onOpenWeb(requestedUrl) }, state.url, onRefresh)
        }
        is Loadable.Ready -> state.refreshError?.let { item { RefreshErrorBanner(it, onRefresh) } }
    }
}

@Composable
fun NativeHeader(
    title: String,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    onRefresh: (() -> Unit)? = null,
    onOpenBrowser: (() -> Unit)? = null,
    isWatching: Boolean = false,
    onWatch: (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (onBack == null) 20.dp else 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back")
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                modifier = Modifier.semantics { heading() },
                style = if (title.length > 28) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (onWatch != null) {
            FilledTonalIconButton(onClick = onWatch) {
                Icon(
                    if (isWatching) Icons.Outlined.NotificationsActive else Icons.Outlined.NotificationsNone,
                    if (isWatching) "Manage watched thread" else "Watch thread"
                )
            }
        }
        if (onRefresh != null || onOpenBrowser != null) {
            var expanded by remember(title) { mutableStateOf(false) }
            Box {
                IconButton(onClick = { expanded = true }) {
                    Icon(Icons.Outlined.MoreVert, "Page options")
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    if (onRefresh != null) DropdownMenuItem(
                        text = { Text("Refresh") },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                        onClick = { expanded = false; onRefresh() }
                    )
                    if (onOpenBrowser != null) DropdownMenuItem(
                        text = { Text("Full website") },
                        leadingIcon = { Icon(Icons.Outlined.Language, null) },
                        onClick = { expanded = false; onOpenBrowser() }
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPanel(
    modifier: Modifier,
    title: String,
    message: String,
    icon: @Composable () -> Unit,
    actions: @Composable ColumnScope.() -> Unit
) {
    GlassPanel(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) { icon() }
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                message, style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            actions()
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    onRetry: () -> Unit,
    onOpenBrowser: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    StatusPanel(modifier, "Couldn't load this page", message, { Icon(Icons.Outlined.CloudOff, null) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onRetry) { Text("Retry") }
            if (onOpenBrowser != null) TextButton(onClick = onOpenBrowser) { Text("Full website") }
        }
    }
}

@Composable
fun VerificationState(
    onVerify: () -> Unit,
    url: String? = null,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    StatusPanel(
        modifier, "Verify your session",
        "Complete the check on Head-Fi, then return here to continue reading.",
        { Icon(Icons.Outlined.VerifiedUser, null) }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onVerify) { Text("Open Head-Fi") }
            if (onRetry != null) TextButton(onClick = onRetry) { Text("Retry") }
        }
        TextButton(onClick = {
            val report = buildString {
                appendLine("Head-Fi verification needed")
                appendLine(url?.substringBefore('?')?.substringBefore('#').orEmpty())
                appendLine(HeadFiUserAgent.mobile(context))
                appendLine(java.time.Instant.now())
            }
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("Head-Fi diagnostics", report))
        }) { Text("Copy diagnostics") }
    }
}

@Composable
fun RefreshErrorBanner(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier) {
    GlassPanel(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(
            message, Modifier.fillMaxWidth().padding(24.dp),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun Avatar(url: String?, name: String, size: Dp = 36.dp) {
    val colors = MaterialTheme.colorScheme
    val tone = when (Math.floorMod(name.hashCode(), 3)) {
        1 -> colors.tertiaryContainer to colors.onTertiaryContainer
        2 -> colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(Brush.linearGradient(listOf(tone.first, colors.secondaryContainer))),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().take(1).uppercase().ifBlank { "?" },
            style = MaterialTheme.typography.labelLarge,
            color = tone.second,
            fontWeight = FontWeight.Bold
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
internal fun UnreadDot() {
    Box(
        Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary)
            .semantics { stateDescription = "Unread" }
    )
}

/** Distinguish the discussion starter from the person who last replied. */
@Composable
fun ThreadRow(
    thread: ThreadSummary,
    onClick: () -> Unit,
    onProfile: (String) -> Unit,
    loadImages: Boolean,
    showForum: Boolean = false,
    menu: (@Composable () -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    val time = remember(thread.lastPostTime) { shortTime(thread.lastPostTime) }
    val context = LocalContext.current
    val preview = thread.previewImageUrl?.takeIf { loadImages }
    var failed by remember(preview) { mutableStateOf(false) }
    var zoom by remember(preview) { mutableStateOf(false) }
    val latest = thread.lastPoster?.takeUnless { it.equals(thread.author, ignoreCase = true) }
    val starter = thread.author
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), radius = 22.dp) {
        Column(Modifier.fillMaxWidth().clickable(onClick = onClick)
            .padding(start = 15.dp, end = 14.dp, top = 11.dp, bottom = 13.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (starter != null) {
                    MemberByline(starter, thread.authorAvatarUrl.takeIf { loadImages }, thread.authorProfileUrl,
                        onProfile, Modifier.weight(1f), if (latest == null) time else null)
                } else {
                    Text(time ?: thread.forumName.orEmpty(), Modifier.weight(1f),
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                }
                if (thread.isUnread) UnreadDot()
                if (thread.isSticky) Icon(Icons.Outlined.PushPin, "Pinned", Modifier.size(17.dp), tint = colors.primary)
                menu?.invoke()
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(thread.title, style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (thread.isUnread) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    thread.snippet?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    if (thread.prefix != null || showForum && thread.forumName != null || thread.replyCount != null) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            thread.prefix?.let { LabelPill(it) }
                            Text(if (showForum) thread.forumName.orEmpty() else "", Modifier.weight(1f),
                                color = colors.primary, style = MaterialTheme.typography.labelMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            thread.replyCount?.let { count ->
                                Icon(Icons.Outlined.ChatBubbleOutline, "Replies", Modifier.size(15.dp), tint = colors.primary)
                                Text(count.formatted(), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                            }
                        }
                    }
                }
                if (preview != null && !failed) {
                    AsyncImage(model = preview, contentDescription = "Photo from ${thread.title}",
                        contentScale = ContentScale.Crop, onError = { failed = true },
                        modifier = Modifier.size(78.dp).clip(MaterialTheme.shapes.medium)
                            .background(colors.surfaceContainer).clickable(onClickLabel = "Enlarge photo") { zoom = true })
                }
            }
            if (latest != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.AutoMirrored.Outlined.Reply, "Latest reply by", Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                MemberByline(latest, thread.lastPosterAvatarUrl.takeIf { loadImages }, thread.lastPosterProfileUrl,
                    onProfile, Modifier.weight(1f), time, small = true)
            }
        }
    }
    if (zoom && preview != null) ImageViewerDialog(preview, { zoom = false },
        { DownloadAndShareHelper.openInCustomTab(context, it) })
}

@Composable
private fun MemberByline(
    name: String, avatar: String?, profile: String?, open: (String) -> Unit,
    modifier: Modifier = Modifier, time: String? = null, small: Boolean = false
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val link = if (profile != null) Modifier.clip(CircleShape).clickable(onClickLabel = "View $name’s profile") {
            open(profile)
        } else Modifier
        Row(Modifier.weight(1f, fill = false).then(link),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Avatar(avatar, name, if (small) 22.dp else 32.dp)
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (small) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleSmall)
        }
        if (!time.isNullOrBlank()) Text(time, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun shortTime(raw: String?): String? {
    if (raw == null || !raw.contains("GMT") && !raw.contains("+0000")) return raw
    return runCatching {
        ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME)
            .withZoneSameInstant(java.time.ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMM d, HH:mm"))
    }.getOrDefault(raw)
}

@Composable
fun LabelPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Text(
            text, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun PartialFeedNotice(onVerify: () -> Unit) {
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), 20.dp) {
        Row(
            Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Outlined.RssFeed, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                "Latest threads only. Open the forum for all pages and posting tools.",
                Modifier.weight(1f), style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onVerify) { Text("Open") }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Text(
        text, Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
    )
}

/** Use the server's pagination URLs, including redirected /search/<id> routes. */
internal fun LazyListScope.listPages(nav: PageNav, url: String, onOpen: (String) -> Unit) {
    if (!(nav.hasPrevious || nav.hasNext || nav.hasFirst || nav.hasLast)) return
    item {
        PaginationRow(
            label = "Page ${nav.currentPage} of ${nav.pageCount}",
            hasFirst = nav.hasFirst,
            hasPrevious = nav.hasPrevious,
            hasNext = nav.hasNext,
            hasLast = nav.hasLast,
            onFirst = { nav.firstUrl?.let(onOpen) },
            onPrevious = { nav.previousUrl?.let(onOpen) },
            onNext = { nav.nextUrl?.let(onOpen) },
            onLast = { nav.lastUrl?.let(onOpen) },
            pageCount = nav.pageCount,
            currentPage = nav.currentPage,
            onJumpToPage = { target ->
                val base = listOfNotNull(nav.nextUrl, nav.previousUrl, nav.lastUrl, nav.firstUrl)
                    .firstOrNull { it.contains("?page=") || it.contains("&page=") } ?: url
                onOpen(XenForoUrls.pageUrl(base, target))
            }
        )
    }
}

@Composable
fun PaginationRow(
    label: String,
    hasFirst: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    hasLast: Boolean,
    onFirst: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLast: () -> Unit,
    pageCount: Int = 1,
    currentPage: Int = 1,
    onJumpToPage: ((Int) -> Unit)? = null
) {
    var showJumpDialog by remember(currentPage) { mutableStateOf(false) }
    var pageText by remember { mutableStateOf("") }
    val target = pageText.toIntOrNull()?.takeIf { it in 1..pageCount }
    val submit: () -> Unit = {
        if (target != null && onJumpToPage != null) {
            showJumpDialog = false
            onJumpToPage(target)
        }
    }
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), 32.dp) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onFirst, enabled = hasFirst) {
                Icon(Icons.Outlined.FirstPage, "First page")
            }
            IconButton(onClick = onPrevious, enabled = hasPrevious) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous page")
            }
            val enabled = onJumpToPage != null && pageCount > 1
            Text(
                text = if (label.length > 14) "$currentPage / $pageCount" else label,
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clip(CircleShape)
                    .clickable(enabled = enabled, onClickLabel = "Jump to page") {
                        pageText = ""
                        showJumpDialog = true
                    }
                    .padding(vertical = 14.dp)
            )
            IconButton(onClick = onNext, enabled = hasNext) {
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next page")
            }
            IconButton(onClick = onLast, enabled = hasLast) {
                Icon(Icons.AutoMirrored.Outlined.LastPage, "Last page")
            }
        }
    }
    if (showJumpDialog && onJumpToPage != null) {
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to page") },
            text = {
                OutlinedTextField(
                    value = pageText,
                    onValueChange = { pageText = it.filter(Char::isDigit).take(pageCount.toString().length) },
                    label = { Text("Page 1–$pageCount") },
                    placeholder = { Text(currentPage.toString()) },
                    isError = pageText.isNotBlank() && target == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() })
                )
            },
            confirmButton = { TextButton(onClick = submit, enabled = target != null) { Text("Go") } },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun PageSearch(
    query: String,
    hint: String,
    modifier: Modifier = Modifier,
    onChange: (String) -> Unit
) {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    OutlinedTextField(
        value = query, onValueChange = onChange, modifier = modifier, singleLine = true,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Outlined.Search, hint) },
        trailingIcon = if (query.isBlank()) null else ({
            IconButton(onClick = { onChange("") }) { Icon(Icons.Outlined.Close, "Clear") }
        }),
        shape = CircleShape,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() })
    )
}
