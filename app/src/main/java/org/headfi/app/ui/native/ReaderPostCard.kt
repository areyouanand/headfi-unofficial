package org.headfi.app.ui.native

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.headfi.app.net.xenforo.ForumPost
import org.headfi.app.net.xenforo.PostBlock
import org.headfi.app.net.xenforo.RichText
import org.headfi.app.net.xenforo.TextSpan
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.components.SheetLink
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.util.DownloadAndShareHelper
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun ReaderPostCard(
    post: ForumPost,
    permalink: String,
    highlighted: Boolean,
    textScale: Float,
    loadImages: Boolean,
    reacted: Boolean,
    reactionCount: Int,
    canReact: Boolean,
    onReact: () -> Unit,
    onQuote: (() -> Unit)?,
    onReply: (() -> Unit)?,
    onOpenSite: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onImage: (String) -> Unit,
    isOriginalPoster: Boolean = post.isFirstPost,
    onDoubleTapLike: (() -> Unit)? = null,
    onMultiQuote: (() -> Unit)? = null,
    quoteSelected: Boolean = false,
    selectedReaction: Int = 0,
    onChooseReaction: ((Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val openPost = { onOpenSite(permalink) }
    val sharePost = { DownloadAndShareHelper.sharePage(context, post.author, permalink) }
    val haptics = LocalHapticFeedback.current
    var showPicker by remember(permalink) { mutableStateOf(false) }
    val openPicker: (() -> Unit)? = if (canReact && onChooseReaction != null && post.reactionChoices.isNotEmpty()) {
        { showPicker = true }
    } else null
    var showActions by remember(permalink) { mutableStateOf(false) }
    val longPress = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        showActions = true
    }
    val frame = if (highlighted) Modifier.border(2.dp, colors.primary, RoundedCornerShape(20.dp))
        else Modifier
    GlassPanel(Modifier.padding(horizontal = 12.dp).fillMaxWidth().then(frame), radius = 20.dp) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 2.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val profileUrl = post.profileUrl
            Row(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .clickable(enabled = profileUrl != null, onClickLabel = "View profile") {
                        profileUrl?.let(onOpenSite)
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    Avatar(post.avatarUrl.takeIf { loadImages }, post.author, 36.dp)
                    if (post.isUnread) Box(Modifier.align(Alignment.BottomEnd)
                        .background(colors.surface, CircleShape).padding(2.dp)) { UnreadDot() }
                }
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            post.author, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
                            color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isOriginalPoster) {
                            Spacer(Modifier.width(6.dp))
                            Text("OP", style = MaterialTheme.typography.labelSmall, color = colors.onPrimaryContainer,
                                modifier = Modifier.background(colors.primaryContainer, CircleShape)
                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                    .clearAndSetSemantics { contentDescription = "Original poster" })
                        }
                    }
                    val date = remember(post.postedAtEpoch) {
                        post.postedAtEpoch?.let {
                            runCatching { Instant.ofEpochSecond(it).atZone(ZoneId.systemDefault()).format(postTime) }.getOrNull()
                        }
                    } ?: post.timestamp
                    val details = listOfNotNull(date, post.authorTitle).joinToString(" · ")
                    if (details.isNotBlank()) {
                        Text(
                            details, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            post.postNumber?.let {
                Box(Modifier.widthIn(min = 48.dp, max = 80.dp).heightIn(min = 48.dp)
                    .clip(CircleShape).clickable(onClickLabel = "Open post on Head-Fi", onClick = openPost),
                    contentAlignment = Alignment.Center) {
                    Text(it, style = MaterialTheme.typography.labelMedium, color = colors.primary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = { showActions = true }) {
                Icon(Icons.Outlined.MoreHoriz, "All post actions")
            }
        }

        PostGestureBody(
            permalink = permalink, onLongPress = longPress, onQuote = onQuote,
            onLike = onDoubleTapLike.takeIf { canReact && !reacted }
        ) {
            RenderBlocks(post.blocks, textScale, loadImages, onOpenLink, onImage, openPost, longPress)
            if (post.blocks.isEmpty()) SiteButton("View post on Head-Fi", openPost)
        }
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 14.dp),
            color = colors.outlineVariant.copy(alpha = .32f)
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(Modifier.weight(1f)) {
                ReactionButton(permalink, selectedReaction, reactionCount, post.reactionChoices,
                    canReact, onReact, openPicker)
            }
            if (onMultiQuote != null) IconToggleButton(quoteSelected, { onMultiQuote() }) {
                Icon(if (quoteSelected) Icons.Outlined.CheckCircle else Icons.Outlined.AddComment,
                    if (quoteSelected) "Remove from multi-quote" else "Add to multi-quote", Modifier.size(20.dp))
            }
            if (onQuote != null) IconButton(onClick = onQuote) { Icon(Icons.Outlined.FormatQuote, "Quote post", Modifier.size(21.dp)) }
            if (onReply != null) IconButton(onClick = onReply) { Icon(Icons.AutoMirrored.Outlined.Reply, "Reply", Modifier.size(21.dp)) }
            IconButton(onClick = sharePost) { Icon(Icons.Outlined.Share, "Share post", Modifier.size(20.dp)) }
        }
    }
    if (showActions) {
        PostActionsSheet(post, permalink, onOpenSite, sharePost, onQuote, onMultiQuote,
            quoteSelected, openPicker) { showActions = false }
    }
    if (showPicker && onChooseReaction != null && post.reactionChoices.isNotEmpty()) {
        ReactionPicker(post.reactionChoices, selectedReaction, {
            showPicker = false
            if (canReact) onChooseReaction(it)
        }, { showPicker = false })
    }
}

@Composable
private fun SiteButton(label: String, open: () -> Unit) {
    FilledTonalButton(onClick = open, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Outlined.Language, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/** Copy the displayed text, preserving quotation boundaries and excluding site controls. */
internal fun List<PostBlock>.copyablePostText(): String = mapNotNull { block ->
    when (block) {
        is PostBlock.Paragraph -> block.content.text.takeIf { it.isNotBlank() }
        is PostBlock.Quote -> block.text.takeIf { it.isNotBlank() }?.let { text ->
            val author = block.author?.takeIf { it.isNotBlank() }?.let { "> $it\n" }.orEmpty()
            author + text.prependIndent("> ")
        }
        is PostBlock.Image, is PostBlock.SiteContent -> null
    }
}.joinToString("\n\n")

@Composable
private fun PostActionsSheet(
    post: ForumPost, url: String, onOpenSite: (String) -> Unit, share: () -> Unit,
    quote: (() -> Unit)?, multiQuote: (() -> Unit)?, quoteSelected: Boolean,
    chooseReaction: (() -> Unit)?, close: () -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val body = remember(post.blocks) { post.blocks.copyablePostText() }
    var selecting by remember { mutableStateOf(false) }
    fun copy(value: String) {
        clipboard.setText(AnnotatedString(value))
        close()
    }
    AppSheet(if (selecting) "Select text" else "Post actions", close) {
        if (selecting) {
            SelectionContainer { Text(body, modifier = Modifier.padding(horizontal = 8.dp)) }
            return@AppSheet
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            if (body.isNotEmpty()) SheetLink("Copy text", Icons.Outlined.ContentCopy) { copy(body) }
            SheetLink("Share post", Icons.Outlined.Share) { close(); share() }
            if (quote != null) SheetLink("Quote post", Icons.Outlined.FormatQuote) { close(); quote() }
            if (multiQuote != null) SheetLink(
                if (quoteSelected) "Remove from multi-quote" else "Add to multi-quote",
                if (quoteSelected) Icons.Outlined.CheckCircle else Icons.Outlined.AddComment
            ) { close(); multiQuote() }
            if (chooseReaction != null) SheetLink("Choose reaction", Icons.Outlined.AddReaction) { close(); chooseReaction() }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            if (body.isNotEmpty()) SheetLink("Select text", Icons.Outlined.TextFields) { selecting = true }
            SheetLink("Copy link", Icons.Outlined.Link) { copy(url) }
            SheetLink("Full post on Head-Fi", Icons.Outlined.Language) { close(); onOpenSite(url) }
            post.profileUrl?.let { link ->
                SheetLink("View profile", Icons.Outlined.Person) { close(); onOpenSite(link) }
            }
        }
        if (post.siteActions.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
            post.siteActions.forEach { (label, link) ->
                SheetLink(label, Icons.Outlined.Language) { close(); onOpenSite(link) }
            }
        }
    }
}

@Composable
private fun QuoteCard(block: PostBlock.Quote, textScale: Float, onLink: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember(block) { mutableStateOf(false) }
    var canExpand by remember(block, textScale) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(colors.primaryContainer.copy(alpha = .48f))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.FormatQuote, null, tint = colors.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                block.author ?: "Quoted post", style = MaterialTheme.typography.labelLarge,
                color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            block.text, style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface, fontSize = (14f * textScale).sp,
            lineHeight = (21f * textScale).sp,
            maxLines = if (expanded) Int.MAX_VALUE else 5,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp),
            onTextLayout = { if (!expanded) canExpand = it.hasVisualOverflow }
        )
        Row {
            if (canExpand) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Show less" else "Show more")
                }
            }
            block.sourceUrl?.let { url ->
                TextButton(onClick = { onLink(url) }) { Text("Original post") }
            }
        }
    }
}

private val postTime = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)

internal fun RichText.annotated(linkColor: Color, open: ((String) -> Unit)? = null) = buildAnnotatedString {
    append(text)
    spans.forEach { span ->
        val start = span.start.coerceIn(0, text.length)
        val end = span.end.coerceIn(start, text.length)
        if (end <= start) return@forEach
        val style = when (span.kind) {
            TextSpan.Kind.BOLD -> SpanStyle(fontWeight = FontWeight.Bold)
            TextSpan.Kind.ITALIC -> SpanStyle(fontStyle = FontStyle.Italic)
            TextSpan.Kind.UNDERLINE -> SpanStyle(textDecoration = TextDecoration.Underline)
            TextSpan.Kind.STRIKETHROUGH -> SpanStyle(textDecoration = TextDecoration.LineThrough)
            TextSpan.Kind.CODE -> SpanStyle(
                fontFamily = FontFamily.Monospace, background = linkColor.copy(alpha = .1f)
            )
            TextSpan.Kind.LINK -> {
                if (open != null) span.url?.let { url ->
                    addLink(LinkAnnotation.Clickable(url) { open(url) }, start, end)
                }
                SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
            }
        }
        addStyle(style, start, end)
    }
}

/** The same post rendering is used for listings, messages, profiles and forum posts. */
@Composable
internal fun PostContent(blocks: List<PostBlock>, page: FeatureScope, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val gallery = remember(blocks) { blocks.filterIsInstance<PostBlock.Image>().map { it.url }.distinct() }
    var image by remember(blocks) { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        RenderBlocks(blocks, page.textScale, page.loadImages, page::open,
            { image = it }, { page.website(page.url) })
    }
    image?.let { url ->
        ImageViewerDialog(url, { image = null }, { DownloadAndShareHelper.openInCustomTab(context, it) },
            gallery, { image = it })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RenderBlocks(
    blocks: List<PostBlock>,
    textScale: Float,
    loadImages: Boolean,
    onOpenLink: (String) -> Unit,
    onImage: (String) -> Unit,
    openPost: () -> Unit,
    onPostLongPress: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    blocks.forEach { block ->
        when (block) {
            is PostBlock.Paragraph -> {
                val latestLink by rememberUpdatedState(onOpenLink)
                val text = remember(block.content, colors.primary) {
                    block.content.annotated(colors.primary) { latestLink(it) }
                }
                val paragraph: @Composable () -> Unit = {
                    Text(
                        text, fontSize = (16f * textScale).sp, lineHeight = (24f * textScale).sp,
                        color = colors.onSurface, letterSpacing = .05.sp
                    )
                }
                // Forum posts offer text selection in the sheet so it never competes
                // with the card's long press. Other readers keep direct selection.
                if (onPostLongPress == null) SelectionContainer(content = paragraph) else paragraph()
            }
            is PostBlock.Quote -> QuoteCard(block, textScale, onOpenLink)
            is PostBlock.Image -> {
                var failed by remember(block.url) { mutableStateOf(false) }
                when {
                    !loadImages -> TextButton(onClick = { onImage(block.url) }) {
                        Icon(Icons.Outlined.Image, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Load image")
                    }
                    failed -> TextButton(onClick = openPost) { Text("View image on Head-Fi") }
                    else -> AsyncImage(
                        model = block.url, contentDescription = block.alt ?: "Post image",
                        contentScale = ContentScale.Fit,
                        onError = { failed = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 520.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(colors.surfaceContainer.copy(alpha = .45f))
                            .combinedClickable(
                                onClickLabel = "Enlarge image",
                                onLongClickLabel = onPostLongPress?.let { "All post actions" },
                                onLongClick = onPostLongPress
                            ) { onImage(block.url) }
                    )
                }
            }
            is PostBlock.SiteContent -> SiteButton(block.label, openPost)
        }
    }
}
