package org.headfi.app.ui.native

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.headfi.app.data.ContentRepository
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.theme.glass

private const val CHECK_INTERVAL_MS = 60_000L

/** A probe never replaces the visible page or moves the reader. Stop as soon as a link is ready. */
@Composable
internal fun rememberNewPosts(page: ThreadPostsPage, repository: ContentRepository, enabled: Boolean): String? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val tail = page.posts.lastOrNull()?.postId
    var link by remember(page.pageUrl, tail) { mutableStateOf<String?>(null) }
    val eligible = enabled && !page.replyLocked && page.pageUrl != null && tail != null &&
        !page.pageNav.hasNext && page.pageNav.currentPage == page.pageNav.pageCount
    if (eligible && link == null) {
        LaunchedEffect(lifecycle, page.pageUrl, tail, repository) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive && link == null) {
                    delay(CHECK_INTERVAL_MS)
                    link = repository.newPostsUrl(page)
                }
            }
        }
    }
    return link.takeIf { eligible }
}

@Composable
internal fun UnreadDivider() {
    val color = MaterialTheme.colorScheme.primary
    Row(Modifier.fillMaxWidth().padding(horizontal = 19.dp, vertical = 10.dp).semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = color.copy(.5f))
        Text("Unread posts", style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
        HorizontalDivider(Modifier.weight(1f), color = color.copy(.5f))
    }
}

@Composable
internal fun BoxScope.ThreadActions(
    expanded: Boolean, reply: (() -> Unit)?, showNew: (() -> Unit)?,
    quoteCount: Int = 0, clearQuotes: () -> Unit = {}
) {
    if (reply == null && showNew == null) return
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.align(Alignment.BottomEnd).fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = LocalDockInset.current + 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showNew != null) {
            Row(Modifier.weight(1f, fill = false).glass(30.dp, elevated = true)
                .background(colors.secondaryContainer.copy(.92f))
                .clickable(role = Role.Button, onClick = showNew)
                .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Outlined.ArrowDownward, null, Modifier.size(18.dp), tint = colors.onSecondaryContainer)
                Text("New posts available", color = colors.onSecondaryContainer,
                    style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (reply != null) {
            if (quoteCount > 0) {
                FilledTonalIconButton(onClick = clearQuotes, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Close, "Clear selected quotes")
                }
            }
            Row(Modifier.glass(28.dp, elevated = true)
                .background(Brush.verticalGradient(listOf(colors.primary.copy(.94f), colors.primary)))
                .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(.58f), Color.Transparent)), CircleShape)
                .clickable(role = Role.Button, onClick = reply)
                .semantics {
                    contentDescription = when (quoteCount) {
                        0 -> "Reply to thread"
                        1 -> "Reply with 1 selected quote"
                        else -> "Reply with $quoteCount selected quotes"
                    }
                }
                .animateContentSize(tween(190)).heightIn(min = 52.dp).padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (quoteCount > 0) Icons.Outlined.FormatQuote else Icons.AutoMirrored.Outlined.Reply,
                    null, Modifier.size(24.dp), tint = colors.onPrimary)
                if (quoteCount > 0 || expanded && showNew == null) {
                    Spacer(Modifier.width(8.dp))
                    Text(if (quoteCount > 0) "Reply · $quoteCount" else "Reply",
                        style = MaterialTheme.typography.labelLarge, color = colors.onPrimary,
                        fontWeight = FontWeight.Bold, modifier = Modifier.clearAndSetSemantics {})
                    Spacer(Modifier.width(4.dp))
                }
            }
        }
    }
}
