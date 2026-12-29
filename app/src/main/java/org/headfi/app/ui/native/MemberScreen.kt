package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass
import org.headfi.app.util.DownloadAndShareHelper

@Composable
internal fun MemberScreen(page: FeatureScope) {
    val directory = XenForoUrls.pathOf(page.url).trimEnd('/') == "/members"
    val request = if (directory && !page.session.isSignedIn) null
        else page.load { html, url -> MemberPageParser.parse(html, url) }
    val state = if (request == null || (request is Loadable.Error && directory)) {
        when (val active = page.activeMembers()) {
            is Loadable.Ready -> Loadable.Ready(
                remember(active.value) { MemberPageParser.active(active.value) },
                active.refreshing, active.refreshError
            )
            is Loadable.Error -> active
            is Loadable.Verification -> active
            Loadable.Loading -> Loadable.Loading
        }
    } else request
    val data = (state as? Loadable.Ready)?.value
    val navigate: (MemberLink) -> Unit = { link ->
        if (link.form) page.form(link.url) else page.open(link.url)
    }
    var search by rememberSaveable(page.url) { mutableStateOf("") }
    val filter = search.trim().removePrefix("@")
    val groups = remember(data, filter) {
        data?.groups.orEmpty().mapNotNull { group ->
            val matches = group.cards.filter { it.name.contains(filter, true) }
            if (matches.isEmpty()) null else group.copy(cards = matches)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = when {
            maxWidth >= 840.dp -> 3
            maxWidth >= 570.dp -> 2
            else -> 1
        }
        NativePullToRefresh(isRefreshing = state.isRefreshing, onRefresh = { page.refresh() }) {
            LazyColumn(
                state = state.listPosition(page.listState),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = LocalDockInset.current + 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    NativeHeader(
                        title = data?.title ?: "Members",
                        onBack = if (page.canGoBack) ({ page.back() }) else null,
                        onRefresh = { page.refresh() },
                        onOpenBrowser = { page.website(data?.url ?: page.url) }
                    )
                }
                val recovery = if (directory) XenForoUrls.BASE + "/whats-new/posts/" else page.url
                loadStatus(state, "Loading members…", recovery, { page.refresh() }) { page.website(it) }
                if (data != null) {
                    data.identity?.let { who ->
                        item { MemberHero(who, page, navigate) }
                    }
                    if (data.tabs.isNotEmpty()) item {
                        MemberTabs(data.tabs, navigate)
                    }
                    if (data.composer != null) item {
                        val lookup = data.identity == null && data.composer.fields.any { it.name == "username" }
                        if (lookup) {
                            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Box(Modifier.padding(14.dp)) {
                                    SiteFormEditor(page, data.composer) { next ->
                                        if (next != null) page.open(next) else page.refresh()
                                    }
                                }
                            }
                        } else {
                            MemberComposer("Post on profile", data.composer, page, panel = true)
                        }
                    }
                    if (data.facts.isNotEmpty()) {
                        item {
                            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                MemberDetails(data.facts, page)
                            }
                        }
                    }
                    if (data.notice != null) item { EmptyState(data.notice) }
                    itemsIndexed(data.listings) { _, card ->
                        MarketTile(card, page, grid = false, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth())
                    }
                    itemsIndexed(data.updates) { _, update ->
                        GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                            MemberStory(update, page, navigate)
                        }
                    }
                    if (data.lookup != null || data.groups.isNotEmpty()) {
                        if (directory || data.groups.sumOf { it.cards.size } > 12) item {
                            MemberSearch(search, { search = it }, data.lookup, groups) { page.open(it) }
                        }
                        if (groups.isEmpty() && data.groups.isNotEmpty()) {
                            val message = when {
                                data.activeDirectory && filter.isBlank() -> "No recent posters available. Try a username or a profile link."
                                data.lookup?.authorSearch == true -> "No active members match. Search all posts by this username."
                                else -> "No names on this page match. Try a profile link."
                            }
                            item { EmptyState(message) }
                        }
                        groups.forEachIndexed { index, group ->
                            directoryGroup(index, group, page, columns, navigate)
                        }
                    }
                    if (data.actions.isNotEmpty()) item {
                        MemberButtons(data.actions, navigate, Modifier.padding(horizontal = 16.dp))
                    }
                    listPages(data.nav, data.url) { page.open(it) }
                }
            }
        }
    }
}

@Composable
private fun MemberSearch(
    search: String, onSearch: (String) -> Unit, lookup: MemberLookup?, groups: List<MemberGroup>, open: (String) -> Unit
) {
    val focus = LocalFocusManager.current
    val term = search.trim().removePrefix("@")
    val direct = ThreadMedia.profile(term)
    val posts = lookup?.authorSearch == true && direct == null
    val target = direct ?: lookup?.urlFor(search) ?: groups.asSequence()
        .flatMap { it.cards.asSequence() }.firstOrNull { it.name.equals(term, true) }?.url
    val submit: () -> Unit = {
        focus.clearFocus()
        if (target != null) open(target)
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedTextField(
            value = search, onValueChange = onSearch, modifier = Modifier.weight(1f), singleLine = true,
            placeholder = {
                Text(if (lookup != null) "Username or profile link" else "Filter names", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = if (search.isEmpty()) null else ({
                IconButton(onClick = { onSearch("") }) { Icon(Icons.Outlined.Close, "Clear name") }
            }),
            shape = CircleShape,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = .6f)
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() })
        )
        if (lookup != null || target != null) FilledIconButton(
            onClick = submit, enabled = target != null, modifier = Modifier.size(48.dp)
        ) { Icon(Icons.AutoMirrored.Outlined.ArrowForward, if (posts) "Search posts by this member" else "Find member on Head-Fi") }
    }
    if (posts && target != null && term.isNotEmpty()) {
        TextButton(onClick = submit, modifier = Modifier.padding(horizontal = 16.dp)) {
            Icon(Icons.Outlined.Search, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Search all posts by $term", overflow = TextOverflow.Ellipsis, maxLines = 1)
        }
    }
}

private fun LazyListScope.directoryGroup(
    index: Int, group: MemberGroup, page: FeatureScope, columns: Int, navigate: (MemberLink) -> Unit
) {
    if (group.title != null || group.more != null) item {
        Row(Modifier.padding(horizontal = 18.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                group.title ?: "Members", Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium
            )
            group.more?.let { more ->
                TextButton(onClick = { navigate(more) }) { Text(more.title) }
            }
        }
    }
    itemsIndexed(group.cards.chunked(columns), key = { i, cards -> "people-$index-$i-${cards.first().url}" }) { _, cards ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            cards.forEach { person ->
                GlassPanel(Modifier.weight(1f)) {
                    Row(Modifier.fillMaxWidth().clickable { page.open(person.url) }.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Avatar(person.avatar.takeIf { page.loadImages }, person.name, 46.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(person.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium)
                            person.tagline?.let { tag ->
                                Text(tag, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            person.score?.let { score ->
                                Text(score, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(17.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            repeat(columns - cards.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun MemberTabs(links: List<MemberLink>, navigate: (MemberLink) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glass(26.dp).padding(4.dp)) {
        val fits = (maxWidth.value / (89 * scale)).toInt().coerceAtLeast(1)
        val rows = (links.size + fits - 1) / fits
        val count = (links.size + rows - 1) / rows
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            links.chunked(count).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    line.forEach { link ->
                        val label = when (link.title.lowercase()) {
                            "latest activity" -> "Activity"
                            "postings" -> "Posts"
                            "classifieds listings" -> "Listings"
                            "classifieds feedback" -> "Feedback"
                            "head gear reviews" -> "Reviews"
                            else -> link.title
                        }
                        Box(Modifier.weight(1f).clip(CircleShape)
                            .background(if (link.selected) colors.primary else Color.Transparent)
                            .selectable(selected = link.selected, role = Role.Tab) { navigate(link) }
                            .heightIn(min = 44.dp).padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center) {
                            Text(label, color = if (link.selected) colors.onPrimary else colors.onSurfaceVariant,
                                style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberHero(who: MemberIdentity, page: FeatureScope, navigate: (MemberLink) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val person = who.card
    var zoom by remember(who.card.url) { mutableStateOf<String?>(null) }
    val avatar = person.avatar?.takeIf { page.loadImages }
    val banner = who.banner?.takeIf { page.loadImages }
    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp), radius = 28.dp) {
        Box(Modifier.fillMaxWidth()) {
            Box(Modifier.fillMaxWidth().height(108.dp).background(Brush.linearGradient(listOf(
                Color(0xFF073442), Color(0xFF008D83), Color(0xFF67DAC1)
            )))) {
                if (banner != null) AsyncImage(
                    model = banner, contentDescription = "Profile banner", contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clickable { zoom = banner }
                )
                else Row(Modifier.align(Alignment.CenterEnd).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    repeat(32) { i ->
                        val envelope = kotlin.math.sin(i * Math.PI / 31)
                        val amplitude = kotlin.math.abs(kotlin.math.cos(i * .79))
                        Spacer(Modifier.width(3.dp).height((4 + 58 * amplitude * envelope).dp)
                            .background(Color.White.copy(.25f), CircleShape))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 14.dp, top = 64.dp),
                verticalAlignment = Alignment.Bottom) {
                Box(Modifier.size(88.dp).clip(CircleShape).background(colors.surface)
                    .then(if (avatar != null) Modifier.clickable(onClickLabel = "Open profile photo") { zoom = avatar } else Modifier)
                    .padding(4.dp)) {
                    Avatar(avatar, person.name, 80.dp)
                }
                Spacer(Modifier.weight(1f))
                FilledTonalIconButton(onClick = {
                    DownloadAndShareHelper.sharePage(context, person.name, person.url)
                }) { Icon(Icons.Outlined.Share, "Share profile") }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(person.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() })
            if (person.tagline != null || who.badges.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    person.tagline?.let { LabelPill(it) }
                    who.badges.forEach { LabelPill(it) }
                }
            }
            who.summary?.let {
                Text(it, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (who.details.isNotEmpty()) MemberDetails(who.details, page, inset = false)
            if (who.stats.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.outlineVariant.copy(.6f))
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    who.stats.forEach { stat ->
                        Column(Modifier.then(if (stat.url != null) Modifier.clickable { page.open(stat.url) } else Modifier)) {
                            Text(stat.value, style = MaterialTheme.typography.titleLarge)
                            Text(stat.label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
            if (who.actions.isNotEmpty()) MemberButtons(who.actions, navigate)
        }
    }
    zoom?.let { image ->
        ImageViewerDialog(image, { zoom = null }, { DownloadAndShareHelper.openInCustomTab(context, it) })
    }
}

@Composable
private fun MemberDetails(items: List<MemberFact>, page: FeatureScope, inset: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(if (inset) 16.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        for (fact in items) {
            if (fact.rich.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(fact.label, style = MaterialTheme.typography.titleSmall, color = colors.primary)
                    PostContent(fact.rich, page)
                }
                continue
            }
            val link = fact.url
            Row(Modifier.fillMaxWidth().then(if (link == null) Modifier else Modifier.clickable { page.open(link) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(fact.label, Modifier.weight(.4f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                Text(fact.value, Modifier.weight(.6f), color = if (link == null) colors.onSurface else colors.primary,
                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemberButtons(links: List<MemberLink>, navigate: (MemberLink) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        links.forEach { link ->
            if (link.title == "Message") Button(onClick = { navigate(link) }) {
                Icon(Icons.Outlined.MailOutline, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(link.title)
            } else FilledTonalButton(onClick = { navigate(link) }, contentPadding = PaddingValues(horizontal = 13.dp)) {
                Text(link.title)
            }
        }
    }
}

@Composable
private fun MemberStory(story: MemberUpdate, page: FeatureScope, navigate: (MemberLink) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        if (story.by != null || story.whenText != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                story.by?.let { user ->
                    Row(Modifier.weight(1f).clickable { page.open(user.url) }, verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        Avatar(user.avatar.takeIf { page.loadImages }, user.name, 32.dp)
                        Text(user.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                story.whenText?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
            }
        }
        story.title?.let { title ->
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        if (story.blocks.isNotEmpty()) PostContent(story.blocks, page)
        story.url?.let { link ->
            TextButton(onClick = { page.open(link) }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("Open post")
                Spacer(Modifier.width(4.dp))
                Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(15.dp))
            }
        }
        if (story.actions.isNotEmpty()) MemberButtons(story.actions, navigate)
        story.comments.forEach { comment ->
            Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.secondaryContainer.copy(.42f))) {
                MemberStory(comment, page, navigate)
            }
        }
        story.reply?.let { MemberComposer("Reply", it, page) }
    }
}

@Composable
private fun MemberComposer(label: String, form: SiteForm, page: FeatureScope, panel: Boolean = false) {
    var expanded by rememberSaveable(form.action) { mutableStateOf(false) }
    if (expanded) {
        val content: @Composable () -> Unit = {
            SiteFormEditor(page, form) { next ->
                expanded = false
                if (next != null && next != page.url) page.open(next) else page.refresh()
            }
        }
        if (panel) {
            GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Box(Modifier.padding(14.dp)) { content() }
            }
        } else content()
    } else {
        FilledTonalButton(
            onClick = { expanded = true },
            modifier = if (panel) Modifier.padding(horizontal = 16.dp).fillMaxWidth() else Modifier
        ) {
            Icon(Icons.Outlined.Edit, null, Modifier.size(18.dp))
            Spacer(Modifier.width(7.dp))
            Text(label)
        }
    }
}
