package org.headfi.app.ui.native

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import org.headfi.app.ui.components.LocalDockInset
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.headfi.app.data.ContentRepository
import org.headfi.app.net.xenforo.AlertItem
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel

@Composable
fun AlertsScreen(
    destination: NativeDestination.Alerts,
    repository: ContentRepository,
    refreshToken: Int,
    canGoBack: Boolean,
    listState: LazyListState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenUrl: (String) -> Unit
) {
    val url = destination.url
    val state = rememberContent(url, refreshToken) { repository.alerts(url) }
    val page = (state as? Loadable.Ready)?.value
    var unreadOnly by rememberSaveable(url) { mutableStateOf(false) }
    val unread = page?.alerts.orEmpty().filter { it.isUnread }
    val visible = if (unreadOnly) unread else page?.alerts.orEmpty()
    NativePullToRefresh(isRefreshing = state.isRefreshing, onRefresh = onRefresh) {
        LazyColumn(
            state = state.listPosition(listState),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current)
        ) {
            item {
                NativeHeader(
                    title = "Alerts",
                    subtitle = page?.let {
                        if (unread.isEmpty()) "All caught up" else "${unread.size} unread on this page"
                    },
                    onBack = if (canGoBack) onBack else null,
                    onRefresh = onRefresh, onOpenBrowser = { onOpenWeb(url) }
                )
            }
            loadStatus(state, "Loading alerts…", url, onRefresh, onOpenWeb)
            if (page != null) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (page.alerts.isNotEmpty()) {
                            FilterChip(
                                selected = unreadOnly, onClick = { unreadOnly = !unreadOnly },
                                label = { Text("Unread") }, shape = CircleShape
                            )
                        }
                        FilledTonalButton(onClick = { onOpenWeb(url) }) {
                            Icon(Icons.Outlined.Language, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Manage alerts")
                        }
                        TextButton(onClick = { onOpenWeb(XenForoUrls.BASE + "/account/preferences") }) {
                            Icon(Icons.Outlined.Tune, null, Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Preferences")
                        }
                    }
                }
                if (visible.isEmpty()) item {
                    EmptyState(if (unreadOnly) "No unread alerts on this page." else "No alerts yet.")
                }
                items(visible) { alert -> AlertRow(alert) { onOpenUrl(alert.url) } }
                listPages(page.pageNav, url, onOpenUrl)
            }
        }
    }
}

@Composable
private fun AlertRow(alert: AlertItem, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), radius = 22.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Avatar(url = alert.avatarUrl, name = alert.title, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    alert.title, style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (alert.isUnread) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 4, overflow = TextOverflow.Ellipsis
                )
                alert.snippet?.let {
                    Text(
                        it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                alert.timeAgo?.let {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = if (alert.isUnread) colors.primary else colors.onSurfaceVariant)
                }
            }
            if (alert.isUnread) UnreadDot()
        }
    }
}
