package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import org.headfi.app.ui.components.LocalDockInset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.headfi.app.data.ContentRepository
import org.headfi.app.net.xenforo.ForumCategory
import org.headfi.app.net.xenforo.ForumNode
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel

@Composable
fun ForumsScreen(
    repository: ContentRepository,
    refreshToken: Int,
    canGoBack: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenForum: (ForumNode) -> Unit
) {
    val url = XenForoUrls.BASE + "/forums/"
    val state = rememberContent(url, refreshToken) { repository.forums(url) }
    val all = (state as? Loadable.Ready)?.value.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    var unreadOnly by rememberSaveable { mutableStateOf(false) }
    val categories = remember(all, query, unreadOnly) {
        val term = query.trim()
        all.mapNotNull { category ->
            val forums = category.forums.filter {
                (!unreadOnly || it.unread) && (category.title.contains(term, true) ||
                    it.title.contains(term, true) || it.description.orEmpty().contains(term, true))
            }
            if (forums.isEmpty()) null else category.copy(forums = forums)
        }
    }
    NativePullToRefresh(isRefreshing = state.isRefreshing, onRefresh = onRefresh) {
        LazyColumn(
            state = state.listPosition(listState),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current)
        ) {
            item {
                NativeHeader(
                    title = "Forums",
                    subtitle = if (all.isNotEmpty()) "${all.sumOf { it.forums.size }} forums  ·  ${all.size} categories" else null,
                    onBack = if (canGoBack) onBack else null,
                    onRefresh = onRefresh,
                    onOpenBrowser = { onOpenWeb(url) }
                )
            }
            loadStatus(state, "Loading forums…", url, onRefresh, onOpenWeb)
            if (state is Loadable.Ready) {
                item {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PageSearch(query, "Find a forum", Modifier.weight(1f)) { query = it }
                        if (unreadOnly || all.any { group -> group.forums.any { it.unread } }) {
                            FilterChip(
                                selected = unreadOnly,
                                onClick = { unreadOnly = !unreadOnly },
                                shape = CircleShape,
                                label = { Text("Unread") }
                            )
                        }
                    }
                }
                if (categories.isEmpty()) item { EmptyState("No forums match these filters.") }
                itemsIndexed(categories, key = { index, category -> "$index:${category.id}:${category.title}" }) { _, category ->
                    CategoryCard(category, query.isNotBlank() || unreadOnly, onOpenForum)
                }
            }
        }
    }
}

@Composable
private fun CategoryCard(category: ForumCategory, filtering: Boolean, onOpenForum: (ForumNode) -> Unit) {
    var collapsed by rememberSaveable { mutableStateOf(false) }
    val expanded = !collapsed || filtering
    val colors = MaterialTheme.colorScheme
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(enabled = !filtering, onClickLabel = if (expanded) "Collapse" else "Expand") { collapsed = !collapsed }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                category.title.ifBlank { "Discussions" },
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium, color = colors.primary, fontWeight = FontWeight.Bold
            )
            LabelPill(category.forums.size.toString())
            if (!filtering) Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = colors.primary)
        }
        if (expanded) category.forums.forEachIndexed { index, forum ->
            HorizontalDivider(
                Modifier.padding(start = if (index == 0) 16.dp else 64.dp, end = 16.dp),
                color = colors.outlineVariant.copy(alpha = 0.45f)
            )
            ForumRow(forum) { onOpenForum(forum) }
        }
    }
}

@Composable
private fun ForumRow(forum: ForumNode, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(38.dp).background(colors.secondaryContainer.copy(alpha = 0.8f), CircleShape)) {
            Icon(
                forumIcon(forum.title), null,
                Modifier.size(20.dp).align(Alignment.Center), tint = colors.onSecondaryContainer
            )
            if (forum.unread) Box(Modifier.align(Alignment.TopEnd)) { UnreadDot() }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                forum.title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (forum.unread) FontWeight.Bold else FontWeight.Medium
            )
            forum.description?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val stats = listOfNotNull(
                forum.threadCount?.let { "${it.formatted()} threads" },
                forum.messageCount?.let { "${it.formatted()} posts" }
            )
            if (stats.isNotEmpty()) Text(
                stats.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = colors.primary
            )
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}

private fun forumIcon(title: String): ImageVector {
    val category = title.lowercase()
    return when {
        "earphone" in category || "in-ear" in category || "iem" in category -> Icons.Outlined.Earbuds
        "amp" in category || "dac" in category -> Icons.Outlined.Tune
        "headphone" in category -> Icons.Outlined.Headphones
        "music" in category -> Icons.Outlined.MusicNote
        "meet" in category || "canjam" in category -> Icons.Outlined.Groups
        "diy" in category || "cable" in category -> Icons.Outlined.Build
        "speaker" in category -> Icons.Outlined.Speaker
        "sale" in category -> Icons.Outlined.Sell
        else -> Icons.Outlined.Forum
    }
}

internal fun Int.formatted(): String = toString().reversed().chunked(3).joinToString(",").reversed()
