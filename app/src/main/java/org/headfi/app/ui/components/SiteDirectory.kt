package org.headfi.app.ui.components

import android.webkit.WebView
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.headfi.app.model.*
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.webview.SiteLinks
import org.json.JSONArray

/** Keep page-specific navigation supplied by the current site alongside fixed app shortcuts.
 * Read anchors only. Forms and pop-up actions belong to their original page. */
private const val MENU_LINKS = """
(function() {
    if (!['https://www.head-fi.org', 'https://head-fi.org'].includes(location.origin)) return [];
    var links = document.querySelectorAll('.p-nav-list a[href], .p-sectionLinks a[href], .p-title-pageAction a[href], .p-body-sidebar .blockLink[href]');
    return Array.from(links).filter(function(a) {
        return a.origin === location.origin && !a.hasAttribute('data-xf-click') && !a.hash && !a.search;
    }).slice(0,80).map(function(a) { return [a.textContent.trim().slice(0,64),a.href]; });
})()
"""

private data class SiteEntry(val name: String, val address: String)

private fun readMenu(source: String): List<SiteEntry> = runCatching {
    val array = JSONArray(source)
    (0 until array.length()).mapNotNull { i ->
        val pair = array.getJSONArray(i)
        val name = pair.getString(0).trim()
        val url = SiteLinks.returnPage(pair.getString(1))
        if (name.isBlank() || url == null) null else SiteEntry(name, url)
    }.distinctBy { it.address }.take(28)
}.getOrDefault(emptyList())

@Composable
fun SiteDirectory(
    session: UserSessionState,
    site: WebView?,
    back: Boolean,
    forward: Boolean,
    onClose: () -> Unit,
    onTool: (BottomBarItem) -> Unit,
    onOpen: (String) -> Unit,
    onWeb: (String) -> Unit,
    onAccount: () -> Unit,
    onCurrentPage: () -> Unit,
    canRead: Boolean,
    desktop: Boolean,
    onLayout: () -> Unit,
    original: Boolean,
    onStyle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var pageLinks by remember(site) { mutableStateOf(emptyList<SiteEntry>()) }
    LaunchedEffect(site) {
        if (site != null && SiteLinks.isSite(site.url)) {
            site.evaluateJavascript(MENU_LINKS) { data -> pageLinks = readMenu(data ?: "[]") }
        }
    }
    AppSheet("Explore Head-Fi", onClose) {
        if (site == null || canRead) {
            Button(onClick = onCurrentPage, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                Icon(if (site == null) Icons.Outlined.Language else Icons.AutoMirrored.Outlined.MenuBook, null)
                Spacer(Modifier.width(10.dp))
                Text(if (site == null) "Open this page on the full site" else "Open in native reader")
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            val tools = listOf(
                BottomBarItem.BACK, BottomBarItem.FORWARD, BottomBarItem.REFRESH,
                BottomBarItem.FIND_IN_PAGE, BottomBarItem.SHARE, BottomBarItem.OPEN_EXTERNAL
            )
            tools.forEach { item ->
                val enabled = when (item) {
                    BottomBarItem.BACK -> back
                    BottomBarItem.FORWARD -> forward
                    else -> true
                }
                Column(Modifier.widthIn(min = 52.dp).clip(MaterialTheme.shapes.medium)
                    .clickable(enabled = enabled) { onTool(item) }.padding(horizontal = 5.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val tint = if (enabled) colors.onSurface else colors.onSurface.copy(.38f)
                    Icon(item.icon, null, tint = tint)
                    Text(item.shortLabel, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
                }
            }
        }
        if (site != null) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = desktop, onClick = onLayout, label = { Text("Desktop site") },
                    leadingIcon = { Icon(Icons.Outlined.DesktopWindows, null, Modifier.size(18.dp)) })
                FilterChip(selected = original, onClick = onStyle, label = { Text("Original style") },
                    leadingIcon = { Icon(Icons.Outlined.Palette, null, Modifier.size(18.dp)) })
            }
        }
        if (pageLinks.isNotEmpty()) {
            DirectoryHeading("On this page")
            GlassPanel(Modifier.fillMaxWidth()) {
                pageLinks.forEach { link ->
                    SheetLink(link.name, Icons.Outlined.Link) { onOpen(link.address) }
                }
            }
        }
        DirectoryHeading("Community")
        GlassPanel(Modifier.fillMaxWidth()) {
            SheetLink("Head-Fi website", Icons.Outlined.Language) { onWeb(XenForoUrls.HOME) }
            SheetLink("Forums", Icons.Outlined.Forum) { onOpen(HeadFiSection.FORUMS.url) }
            SheetLink("New posts", Icons.Outlined.Bolt) { onOpen(QuickDestination.NEW_POSTS.url) }
            SheetLink("All new activity", Icons.Outlined.DynamicFeed) { onWeb("${XenForoUrls.BASE}/whats-new/") }
            SheetLink("Head Gear & reviews", Icons.Outlined.Headphones) { onWeb(HeadFiSection.HEAD_GEAR.url) }
            SheetLink("Classifieds", Icons.Outlined.Sell) { onOpen(HeadFiSection.CLASSIFIEDS.url) }
            SheetLink("Articles & CanJam", Icons.AutoMirrored.Outlined.Article) { onWeb(QuickDestination.ARTICLES.url) }
            SheetLink("Members", Icons.Outlined.PeopleOutline) { onOpen("${XenForoUrls.BASE}/members/") }
            SheetLink("Sponsors", Icons.Outlined.Storefront) { onWeb(QuickDestination.SPONSORS.url) }
            SheetLink("Advanced search", Icons.AutoMirrored.Outlined.ManageSearch) { onWeb("${XenForoUrls.BASE}/search/") }
        }
        DirectoryHeading("Personal")
        GlassPanel(Modifier.fillMaxWidth()) {
            SheetLink("Messages", Icons.Outlined.MailOutline) { onOpen(QuickDestination.CONVERSATIONS.url) }
            if (session.isSignedIn) {
                SheetLink("Watched threads", Icons.Outlined.Visibility) { onOpen(QuickDestination.WATCHED_THREADS.url) }
                SheetLink("Watched forums", Icons.Outlined.Forum) { onWeb(QuickDestination.WATCHED_FORUMS.url) }
                SheetLink("Alerts", Icons.Outlined.NotificationsNone) { onOpen(QuickDestination.ALERTS.url) }
                SheetLink("Bookmarks", Icons.Outlined.BookmarkBorder) { onWeb(QuickDestination.BOOKMARKS.url) }
                SheetLink("Website account", Icons.Outlined.ManageAccounts) { onWeb("${XenForoUrls.BASE}/account/") }
            } else {
                SheetLink("Sign in", Icons.Outlined.PersonOutline) { onWeb("${XenForoUrls.BASE}/login/") }
                SheetLink("Register", Icons.Outlined.PersonAdd) { onWeb("${XenForoUrls.BASE}/register/") }
            }
            SheetLink("Profile & settings", Icons.Outlined.Settings, onAccount)
            SheetLink("Help", Icons.AutoMirrored.Outlined.HelpOutline) { onWeb("${XenForoUrls.BASE}/help/") }
        }
    }
}

@Composable
private fun DirectoryHeading(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 4.dp), style = MaterialTheme.typography.titleMedium)
}
