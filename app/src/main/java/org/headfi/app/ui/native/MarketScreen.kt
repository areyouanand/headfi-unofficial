package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.components.SheetLink
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass

// Both placeholders and loaded listings use the same device preference.
internal data class MarketLayout(val grid: Boolean, val onChange: (Boolean) -> Unit)
internal val LocalMarketLayout = compositionLocalOf { MarketLayout(true) {} }

@Composable
internal fun MarketScreen(page: FeatureScope) {
    val state = page.load { html, finalUrl -> MarketParser.parse(html, finalUrl) }
    val ready = (state as? Loadable.Ready)?.value
    NativePullToRefresh(state.isRefreshing, page::refresh) {
        when (ready) {
            is MarketPage.Browse -> BrowseMarket(page, ready, state)
            is MarketPage.Detail -> MarketDetail(page, ready, state)
            null -> LazyColumn(Modifier.fillMaxSize()) {
                item { MarketHeader(page, "Classifieds") }
                loadStatus(state, "Loading Classifieds…", page.url, page::refresh, page::website)
            }
        }
    }
}

@Composable
internal fun MarketHeader(page: FeatureScope, title: String, subtitle: String? = null) {
    NativeHeader(
        title, subtitle,
        onBack = if (page.canGoBack) page::back else null,
        onRefresh = page::refresh, onOpenBrowser = { page.website(page.url) }
    )
}

private enum class MarketSheet { CATEGORIES, FILTERS, TOOLS, SITE_FILTERS }

@Composable
private fun BrowseMarket(page: FeatureScope, data: MarketPage.Browse, state: Loadable<MarketPage>) {
    var sheet by remember(data.url) { mutableStateOf<MarketSheet?>(null) }
    val (grid, setGrid) = LocalMarketLayout.current
    var query by rememberSaveable(data.url) { mutableStateOf("") }
    var kind by rememberSaveable(data.url) { mutableStateOf<String?>(null) }
    var condition by rememberSaveable(data.url) { mutableStateOf<String?>(null) }
    var currency by rememberSaveable(data.url) { mutableStateOf<String?>(null) }
    var order by rememberSaveable(data.url) { mutableStateOf(MarketOrder.SITE) }
    val filtered = kind != null || condition != null || currency != null || order != MarketOrder.SITE
    val matches = remember(data.items, query, kind, condition, currency, order) {
        data.items.filterMarket(query, kind, condition, currency, order)
    }
    val reset = {
        kind = null
        condition = null
        currency = null
        order = MarketOrder.SITE
    }
    val create = data.actions.firstOrNull {
        it.label.contains("add", true) || it.label.contains("post listing", true) || it.label.contains("create", true)
    }
    val tools = data.actions - listOfNotNull(create).toSet()
    val comments = data.comments.isNotEmpty()
    val count = if (matches.size == data.items.size) matches.size.toString() else "${matches.size} of ${data.items.size}"
    val subtitle = if (comments) "New comments" else {
        val label = if (data.items.size == 1) "listing" else "listings"
        if (data.nav.pageCount > 1) "Page ${data.nav.currentPage}  ·  $count $label" else "$count $label"
    }
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (grid) ((maxWidth.value - 20) / (148f * fontScale.coerceAtLeast(1f))).toInt().coerceIn(1, 4) else 1
        val rows = remember(matches, columns) { matches.chunked(columns) }
        LazyColumn(
            state = page.listState, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 20.dp + LocalDockInset.current),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { MarketHeader(page, data.title, subtitle) }
            loadStatus(state, "", page.url, page::refresh, page::website)
            if (!comments) item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PageSearch(query, "Search listings", Modifier.weight(1f)) { query = it }
                    FilledTonalIconButton(onClick = { setGrid(!grid) }, modifier = Modifier.size(48.dp)) {
                        Icon(if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                            if (grid) "List view" else "Grid view")
                    }
                }
                if (query.isNotBlank() && data.search != null) {
                    TextButton(
                        onClick = { data.search.url(query)?.let(page::market) },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    ) {
                        Icon(Icons.Outlined.Search, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Search Classifieds for “$query”", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (create != null) Button(onClick = { page.form(create.url) }) {
                        Icon(Icons.Outlined.Add, null, Modifier.size(18.dp))
                        Text("New listing")
                    }
                    if (data.categories.isNotEmpty()) FilterChip(
                        selected = false, onClick = { sheet = MarketSheet.CATEGORIES }, shape = CircleShape,
                        label = { Text("Categories") },
                        leadingIcon = { Icon(Icons.Outlined.Category, null, Modifier.size(17.dp)) }
                    )
                    if (!comments) FilterChip(
                        selected = filtered, onClick = { sheet = MarketSheet.FILTERS }, shape = CircleShape,
                        label = { Text("Filters") },
                        leadingIcon = { Icon(Icons.Outlined.Tune, null, Modifier.size(17.dp)) }
                    )
                    if (tools.isNotEmpty() || data.links.isNotEmpty() || data.notices.isNotEmpty()) {
                        FilterChip(
                            selected = false, onClick = { sheet = MarketSheet.TOOLS }, shape = CircleShape,
                            label = { Text("More") },
                            trailingIcon = { Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(18.dp)) }
                        )
                    }
                    if (!page.session.isSignedIn) TextButton(onClick = { page.open(XenForoUrls.BASE + "/login/") }) {
                        Text("Sign in")
                    }
                }
            }
            if (comments) {
                itemsIndexed(data.comments) { _, comment -> MarketCommentCard(page, comment) }
            } else if (matches.isEmpty()) {
                item { EmptyState(if (data.items.isEmpty()) "No listings found." else "No matches on this page.") }
                if (filtered || query.isNotEmpty()) item {
                    TextButton(onClick = { query = ""; reset() }, Modifier.fillMaxWidth()) { Text("Clear filters") }
                }
            } else {
                itemsIndexed(rows, key = { index, cards -> "market-$index-${cards.first().url}" }) { _, row ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { item ->
                            MarketTile(item, page, columns > 1, Modifier.weight(1f).fillMaxHeight())
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            listPages(data.nav, data.url, page::market)
        }
    }

    val close = { sheet = null }
    when (sheet) {
        MarketSheet.CATEGORIES -> AppSheet("Categories", close) {
            GlassPanel(Modifier.fillMaxWidth()) {
                SheetLink("All listings", Icons.Outlined.Storefront) { close(); page.market(XenForoUrls.BASE + "/classifieds/") }
                data.categories.forEach { category ->
                    SheetLink(category.label, Icons.Outlined.Category) { close(); page.open(category.url) }
                }
            }
        }
        MarketSheet.FILTERS -> AppSheet("Filter this page", close) {
            if (data.filters != null || data.filtersUrl != null) OutlinedButton(onClick = {
                if (data.filters != null) sheet = MarketSheet.SITE_FILTERS
                else data.filtersUrl?.let { close(); page.form(it) }
            }, modifier = Modifier.fillMaxWidth()) {
                Text("Filter across all pages")
            }
            val currencies = data.items.mapNotNull { it.currency }.distinct()
            MarketFacet("Type", data.items.mapNotNull { it.kind }.distinct(), kind) { kind = it }
            MarketFacet("Condition", data.items.mapNotNull { it.condition }.distinct(), condition) { condition = it }
            if (currencies.size > 1) MarketFacet("Currency", currencies, currency) {
                currency = it
                if (currency == null) order = MarketOrder.SITE
            }
            val sortChoices = MarketOrder.entries.filter {
                it == MarketOrder.SITE || it == MarketOrder.NAME || currencies.size == 1 || currency != null
            }
            MarketFacet("Order", sortChoices.map { it.label }, order.label) { chosen ->
                order = MarketOrder.entries.firstOrNull { it.label == chosen } ?: MarketOrder.SITE
            }
            if (currencies.size > 1 && currency == null) Text(
                "Select one currency to sort by price.", style = MaterialTheme.typography.bodySmall
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { reset(); query = "" }) { Text("Reset") }
                Button(onClick = close, Modifier.weight(1f)) { Text("Show ${matches.size} results") }
            }
        }
        MarketSheet.SITE_FILTERS -> data.filters?.let { form ->
            AppSheet("Filter listings", close) {
                SiteFormEditor(page, form) { next ->
                    close()
                    if (next != null) page.market(next) else page.refresh()
                }
            }
        }
        MarketSheet.TOOLS -> MarketTools(page, tools, data.links, data.notices, close)
        null -> Unit
    }
}

@Composable
internal fun MarketTools(
    page: FeatureScope, actions: List<MarketLink>, links: List<MarketLink>,
    notices: List<MarketLink>, close: () -> Unit
) {
    AppSheet("Classifieds", close) {
        if (actions.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
            actions.forEach { action ->
                SheetLink(action.label, Icons.Outlined.Tune) { close(); page.form(action.url) }
            }
        }
        if (links.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
            links.forEach { link ->
                SheetLink(link.label, Icons.Outlined.Link) { close(); page.open(link.url) }
            }
        }
        if (notices.isNotEmpty()) {
            Text("Trading information", style = MaterialTheme.typography.titleMedium)
            GlassPanel(Modifier.fillMaxWidth()) {
                notices.forEach { link ->
                    SheetLink(link.label, Icons.Outlined.Info) { close(); page.open(link.url) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarketFacet(title: String, options: List<String>, selected: String?, select: (String?) -> Unit) {
    if (options.isEmpty()) return
    Text(title, style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            FilterChip(
                selected == option, { select(option.takeUnless { it == selected }) },
                label = { Text(option) }, shape = CircleShape
            )
        }
    }
}

@Composable
internal fun MarketTile(card: MarketCard, page: FeatureScope, grid: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val colors = MaterialTheme.colorScheme
    val tap = Modifier.clip(shape).clickable(onClickLabel = "Open listing") { page.open(card.url) }
    val tag = card.status ?: card.kind
    if (grid) {
        GlassPanel(modifier, 22.dp) {
            Column(tap.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().aspectRatio(1.24f)) {
                    MarketImage(card.image, page.loadImages, card.title, Modifier.fillMaxSize(), ContentScale.Crop)
                    if (tag != null) Text(
                        tag, Modifier.padding(8.dp).glass(16.dp, elevated = true).padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    card.price?.let { Text(it, color = colors.primary, style = MaterialTheme.typography.titleMedium, maxLines = 2) }
                    Text(card.title, style = MaterialTheme.typography.titleSmall, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, minLines = 2)
                    MarketMeta(card)
                }
            }
        }
    } else {
        GlassPanel(modifier, 22.dp) {
            Row(tap.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MarketImage(card.image, page.loadImages, card.title, Modifier.size(96.dp).clip(MaterialTheme.shapes.medium), ContentScale.Crop)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (tag != null) Text(tag, color = colors.primary, style = MaterialTheme.typography.labelMedium)
                    Text(card.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    card.price?.let { Text(it, style = MaterialTheme.typography.titleSmall, color = colors.primary) }
                    MarketMeta(card)
                }
            }
        }
    }
}

@Composable
private fun MarketMeta(card: MarketCard) {
    val meta = listOfNotNull(card.condition, card.shipping ?: card.seller?.name ?: card.time).distinct()
    if (meta.isNotEmpty()) Text(
        meta.joinToString(" · "), color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis
    )
}

@Composable
internal fun MarketImage(
    url: String?, enabled: Boolean, title: String, modifier: Modifier, scale: ContentScale
) {
    val colors = MaterialTheme.colorScheme
    var failed by remember(url) { mutableStateOf(false) }
    Box(modifier.background(colors.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        if (!enabled || failed || url == null) {
            Icon(Icons.Outlined.Image, if (!enabled) "Image loading disabled" else "No image", Modifier.size(36.dp),
                tint = colors.onSurfaceVariant.copy(alpha = .6f))
        } else {
            AsyncImage(model = url, contentDescription = title, contentScale = scale, modifier = Modifier.fillMaxSize(),
                onError = { failed = true })
        }
    }
}
