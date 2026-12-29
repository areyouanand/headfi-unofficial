package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass
import org.headfi.app.util.DownloadAndShareHelper

@Composable
internal fun MarketDetail(page: FeatureScope, data: MarketPage.Detail, state: Loadable<MarketPage>) {
    var tools by remember(data.url) { mutableStateOf(false) }
    var comment by remember(data.url) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val listing = data.listing
    val hasTools = data.actions.isNotEmpty() || data.links.isNotEmpty() || data.notices.isNotEmpty()

    LazyColumn(
        Modifier.fillMaxSize(), state = page.listState,
        contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { MarketHeader(page, data.title, listOfNotNull(listing.kind, listing.status).distinct().joinToString(" · ")) }
        loadStatus(state, "", page.url, page::refresh, page::website)
        if (data.photos.isNotEmpty()) {
            item { key(data.url) { MarketGallery(data.photos, data.title, page.loadImages) } }
        }
        item {
            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            listing.price ?: listing.kind ?: "Listing details", Modifier.weight(1f),
                            color = colors.primary, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold
                        )
                        IconButton(onClick = { DownloadAndShareHelper.sharePage(context, data.title, data.url) }) {
                            Icon(Icons.Outlined.Share, "Share listing")
                        }
                        if (hasTools) FilledTonalIconButton(onClick = { tools = true }) {
                            Icon(Icons.Outlined.MoreHoriz, "Listing actions")
                        }
                    }
                    listing.seller?.let { SellerRow(page, it, listing.time) }
                    if (data.conversation != null) {
                        Button(onClick = { page.open(data.conversation.url) }, Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.MailOutline, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(data.conversation.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    } else if (!page.session.isSignedIn) {
                        OutlinedButton(onClick = { page.open(XenForoUrls.BASE + "/login/") }, Modifier.fillMaxWidth()) {
                            Text("Sign in to contact members")
                        }
                    }
                    if (listing.facts.isNotEmpty()) {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = .6f))
                        listing.facts.forEach { (label, value) ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(label, Modifier.weight(.43f), style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant)
                                Text(value, Modifier.weight(.57f), style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }
            }
        }
        if (data.description.isNotEmpty()) item {
            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Description", style = MaterialTheme.typography.titleMedium)
                    PostContent(data.description, page)
                }
            }
        }
        if (data.actions.isNotEmpty() || data.links.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data.actions.forEach { action ->
                    OutlinedButton(onClick = { page.form(action.url) }) { Text(action.label) }
                }
                data.links.forEach { link ->
                    FilledTonalButton(onClick = { page.open(link.url) }) { Text(link.label) }
                }
            }
        }
        if (data.comments.isNotEmpty() || data.commentForm != null) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Comments", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    if (data.commentForm != null) FilledTonalButton(onClick = { comment = true }) {
                        Text("Add comment")
                    }
                }
            }
            itemsIndexed(data.comments) { _, entry -> MarketCommentCard(page, entry) }
        }
        listPages(data.nav, data.url, page::market)
    }

    if (tools) MarketTools(page, data.actions, data.links, data.notices) { tools = false }
    if (comment && data.commentForm != null) AppSheet("Add comment", { comment = false }) {
        SiteFormEditor(page, data.commentForm) { next ->
            comment = false
            if (next != null && next.substringBefore('#') != data.url.substringBefore('#')) page.open(next)
            else page.refresh()
        }
    }
}

@Composable
private fun MarketGallery(photos: List<String>, title: String, loadImages: Boolean) {
    var show by remember(loadImages) { mutableStateOf(loadImages) }
    var zoom by remember(photos) { mutableStateOf<String?>(null) }
    val pager = rememberPagerState { photos.size }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    if (!show) {
        FilledTonalButton(onClick = { show = true }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Text(if (photos.size == 1) "Load photo" else "Load ${photos.size} photos")
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(MaterialTheme.shapes.large)) {
        val height = (maxWidth * .74f).coerceAtMost(420.dp)
        HorizontalPager(state = pager, modifier = Modifier.fillMaxWidth().height(height)) { index ->
            MarketImage(
                photos[index], true, "$title · Photo ${index + 1}",
                Modifier.fillMaxSize().clickable(onClickLabel = "Enlarge photo") { zoom = photos[index] },
                ContentScale.Fit
            )
        }
        if (photos.size > 1) {
            Text(
                "${pager.currentPage + 1} / ${photos.size}",
                Modifier.align(Alignment.TopEnd).padding(12.dp).glass(20.dp, elevated = true)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge
            )
            Row(
                Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (pager.currentPage > 0) {
                    IconButton(
                        onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) } },
                        modifier = Modifier.glass(24.dp, elevated = true)
                    ) { Icon(Icons.Outlined.ChevronLeft, "Previous photo") }
                } else Spacer(Modifier.width(48.dp))
                if (pager.currentPage < photos.lastIndex) {
                    IconButton(
                        onClick = { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(photos.lastIndex)) } },
                        modifier = Modifier.glass(24.dp, elevated = true)
                    ) { Icon(Icons.Outlined.ChevronRight, "Next photo") }
                }
            }
        }
    }
    zoom?.let { photo ->
        ImageViewerDialog(
            url = photo, onDismiss = { zoom = null },
            onOpenExternal = { DownloadAndShareHelper.openInCustomTab(context, it) },
            gallery = photos,
            onSelect = { next ->
                zoom = next
                scope.launch { pager.scrollToPage(photos.indexOf(next).coerceAtLeast(0)) }
            }
        )
    }
}

@Composable
private fun SellerRow(page: FeatureScope, seller: MarketMember, time: String?) {
    val link = if (seller.url != null) Modifier.clip(CircleShape).clickable(
        onClickLabel = "View ${seller.name}’s profile"
    ) { page.open(seller.url) } else Modifier
    Row(
        Modifier.fillMaxWidth().then(link).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Avatar(seller.avatar.takeIf { page.loadImages }, seller.name, 42.dp)
        Column(Modifier.weight(1f)) {
            Text(seller.name, style = MaterialTheme.typography.titleMedium)
            if (time != null) Text(time, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (seller.url != null) Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun MarketCommentCard(page: FeatureScope, comment: MarketComment) {
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            comment.listing?.let { link ->
                TextButton(onClick = { page.open(link.url) }) { Text(link.label) }
            }
            comment.author?.let { SellerRow(page, it, comment.time) }
            PostContent(comment.body, page)
            if (comment.actions.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
                comment.actions.forEach { action ->
                    TextButton(onClick = { page.form(action.url) }) { Text(action.label) }
                }
            }
        }
    }
}
