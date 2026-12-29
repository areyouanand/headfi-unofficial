package org.headfi.app.ui.native

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ExitToApp
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.headfi.app.net.xenforo.*
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.components.SheetLink
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.glass
import org.headfi.app.util.DownloadAndShareHelper

@Composable
internal fun MessageConversation(
    page: FeatureScope,
    state: Loadable<MessagePage>,
    conversation: MessagePage.Conversation
) {
    val colors = MaterialTheme.colorScheme
    var info by remember(page.url) { mutableStateOf(false) }
    var draft by remember(page.url) { mutableStateOf<ReplyDraft?>(null) }
    var closeEditor by remember(page.url) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val act = messageActionHandler(page)
    val closeReply = {
        if (draft?.needsConfirmation == true) closeEditor = true else draft = null
    }
    BackHandler(enabled = draft != null && !closeEditor && !info, onBack = closeReply)
    val entries = conversation.entries
    val target = conversation.targetId
    val position = page.listState
    val editor = conversation.reply
    val canReply = editor != null || conversation.replyUrl != null
    val canQuote = canReply && (editor == null || editor.unsupported == null && editor.fields.any { it.isReplyBody })
    val lastPage = conversation.navigation.latestPageUrl()
    val showLatest by remember(position, entries.size, lastPage) {
        derivedStateOf {
            val layout = position.layoutInfo
            val tail = layout.visibleItemsInfo.lastOrNull()
            lastPage != null || tail != null && moreMessagesBelow(
                entries.size, tail.index, tail.offset + tail.size, layout.viewportEndOffset
            )
        }
    }
    val names = conversation.participants.joinToString(", ") { it.name }
    val destination: (String?) -> Unit = { url ->
        draft = null
        closeEditor = false
        if (url != null && url != page.url) page.open(url) else page.refresh()
    }
    val startReply: (String?) -> Unit = { text ->
        if (editor != null) {
            val current = draft ?: ReplyDraft().also { draft = it }
            current.pendingQuote = text
        } else conversation.replyUrl?.let { page.form(it, if (text == null) emptyMap() else mapOf("message" to text)) }
    }
    LaunchedEffect(position, page.url) {
        if (target != null && position.firstVisibleItemIndex == 0 && position.firstVisibleItemScrollOffset == 0) {
            val index = entries.indexOfFirst { it.id == target }
            if (index >= 0) position.scrollToItem(index + 1)
        } else if (target == null && page.url.endsWith("#latest")) {
            position.revealLatest(entries.size, animate = false)
        }
    }
    Column(Modifier.fillMaxSize().padding(bottom = LocalDockInset.current)) {
        NativePullToRefresh(state.isRefreshing, page::refresh, modifier = Modifier.weight(1f)) {
            LazyColumn(
                state = position, modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Keep the entire header in a single item so deep-link indices remain stable.
                item("head") {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NativeHeader(
                            conversation.subject,
                            subtitle = if (conversation.navigation.pageCount > 1) {
                                "Page ${conversation.navigation.currentPage} of ${conversation.navigation.pageCount}"
                            } else null,
                            onBack = when {
                                draft != null -> closeReply
                                page.canGoBack -> page::back
                                else -> null
                            },
                            onRefresh = page::refresh,
                            onOpenBrowser = { page.website(page.url) }
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).glass(24.dp)
                                .clickable { info = true }.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            Icon(Icons.Outlined.Group, null, tint = colors.primary)
                            Text(names.ifBlank { "Conversation details" }, Modifier.weight(1f),
                                style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Icon(Icons.Outlined.MoreHoriz, "Participants and actions", tint = colors.primary)
                        }
                        if (state is Loadable.Ready) state.refreshError?.let {
                            RefreshErrorBanner(it, page::refresh)
                        }
                        if (target != null && entries.none { it.id == target }) {
                            TextButton(onClick = { page.website(page.url) }, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text("Message unavailable on this page · Check on Head-Fi")
                            }
                        }
                    }
                }
                itemsIndexed(entries, key = { index, entry -> "$index-${entry.id}" }) { _, entry ->
                    MessageBubble(page, entry, target != null && entry.id == target, canQuote, startReply)
                }
                listPages(conversation.navigation, conversation.url, page::open)
                if (!canReply) item {
                    EmptyState(if (conversation.locked) "This conversation is closed." else "Replies aren’t available for this conversation.")
                }
            }
        }
        val current = draft
        if (editor != null && current != null) {
            // Keep the editor mounted when quoting a second message so existing drafts survive.
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Let a short viewport fit the editor and its submit button above the keyboard.
                val editorLimit = maxOf(360.dp, maxHeight * .72f).coerceAtMost(maxHeight)
                GlassPanel(Modifier.padding(horizontal = 12.dp, vertical = 4.dp).fillMaxWidth()
                    .heightIn(max = editorLimit)) {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Reply", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            IconButton(onClick = closeReply) { Icon(Icons.Outlined.Close, "Close reply editor") }
                        }
                        SiteFormEditor(page, editor, reply = current, onSuccess = destination)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().background(Brush.verticalGradient(
                    0f to Color.Transparent,
                    .35f to colors.surfaceContainerHigh.copy(alpha = .36f),
                    1f to colors.surface.copy(alpha = .54f)
                )).padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(onClick = { info = true }) { Icon(Icons.Outlined.Group, "Conversation details") }
                Spacer(Modifier.width(8.dp))
                if (canReply) {
                    Button(onClick = { startReply(null) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Icon(Icons.AutoMirrored.Outlined.Reply, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Reply")
                    }
                } else Spacer(Modifier.weight(1f))
                AnimatedVisibility(showLatest) {
                    FilledTonalIconButton(modifier = Modifier.padding(start = 8.dp), onClick = {
                        if (lastPage != null) page.open(lastPage)
                        else scope.launch { position.revealLatest(entries.size, animate = true) }
                    }) { Icon(Icons.Outlined.KeyboardArrowDown, "Latest message") }
                }
            }
        }
    }
    if (info) ConversationDetails(page, conversation, act) { info = false }
    if (closeEditor) AlertDialog(
        onDismissRequest = { closeEditor = false },
        title = { Text("Discard reply?") },
        text = { Text("The message you’re writing will be lost.") },
        confirmButton = { TextButton(onClick = {
            closeEditor = false
            draft = null
        }) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { closeEditor = false }) { Text("Keep writing") } }
    )
}

@Composable
private fun MessageBubble(
    page: FeatureScope, entry: MessageEntry, target: Boolean, canQuote: Boolean, reply: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val person = entry.sender
    var menu by remember { mutableStateOf(false) }
    val quote = remember(entry, canQuote) { if (canQuote) entry.quote() else null }
    val shape = if (entry.mine) RoundedCornerShape(24.dp, 24.dp, 6.dp, 24.dp)
        else RoundedCornerShape(24.dp, 24.dp, 24.dp, 6.dp)
    val profile = person.profile
    QuoteSwipe(
        quote, reply,
        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        contentAlignment = if (entry.mine) Alignment.CenterEnd else Alignment.CenterStart
    ) {
        Column(
            Modifier.widthIn(max = 610.dp).fillMaxWidth(.93f).clip(shape)
                .background(if (entry.mine) colors.primaryContainer.copy(.88f) else colors.surface.copy(.88f))
                .border(if (target) 2.dp else 1.dp, if (target) colors.primary else colors.outlineVariant.copy(.48f), shape)
                .padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.medium).then(
                        if (profile == null) Modifier else Modifier.clickable(role = Role.Button) { page.open(profile) }
                    ),
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Avatar(person.avatar.takeIf { page.loadImages }, person.name, 34.dp)
                    Column(Modifier.weight(1f)) {
                        Text(if (entry.mine) "You" else person.name, style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = colors.primary)
                        entry.time?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                    }
                }
                if (entry.unread) UnreadDot()
                if (quote != null) IconButton(onClick = { reply(quote) }) { Icon(Icons.Outlined.FormatQuote, "Quote message") }
                if (entry.actions.isNotEmpty()) Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Message options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        entry.actions.forEach { action ->
                            DropdownMenuItem(text = { Text(action.label) }, onClick = {
                                menu = false
                                page.form(action.url)
                            })
                        }
                    }
                }
            }
            if (entry.blocks.isNotEmpty()) PostContent(entry.blocks, page, Modifier.fillMaxWidth())
            if (entry.blocks.isEmpty() && entry.attachments.isEmpty()) {
                TextButton(onClick = { page.website(page.url) }) { Text("Open message on Head-Fi") }
            }
            entry.attachments.forEach { file ->
                OutlinedButton(
                    onClick = { DownloadAndShareHelper.downloadFileOrImage(context, file.url) },
                    modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Outlined.AttachFile, null, Modifier.size(19.dp))
                    Text(file.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Outlined.Download, "Download attachment", Modifier.size(19.dp))
                }
            }
        }
    }
}

private suspend fun LazyListState.revealLatest(index: Int, animate: Boolean) {
    if (!animate) scrollToItem(index)
    else if (layoutInfo.visibleItemsInfo.none { it.index == index }) animateScrollToItem(index)
    // A message taller than the viewport still has unread text below its first line.
    val layout = layoutInfo
    val last = layout.visibleItemsInfo.firstOrNull { it.index == index } ?: return
    val remaining = last.offset + last.size + layout.afterContentPadding - layout.viewportEndOffset
    if (remaining > 0) {
        if (animate) animateScrollBy(remaining.toFloat()) else scrollBy(remaining.toFloat())
    }
}

@Composable
private fun ConversationDetails(
    page: FeatureScope, conversation: MessagePage.Conversation,
    act: (MessageAction, String) -> Unit, close: () -> Unit
) {
    AppSheet("Conversation details", close) {
        Text(conversation.subject, style = MaterialTheme.typography.titleMedium)
        if (conversation.participants.isNotEmpty()) {
            Text("Participants", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            GlassPanel(Modifier.fillMaxWidth()) {
                conversation.participants.forEach { person ->
                    val link = person.profile
                    Row(
                        Modifier.fillMaxWidth().then(if (link == null) Modifier else Modifier.clickable {
                            close()
                            page.open(link)
                        }).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Avatar(person.avatar.takeIf { page.loadImages }, person.name, 36.dp)
                        Text(person.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        if (link != null) Icon(Icons.Outlined.PersonOutline, "View profile")
                    }
                }
            }
        }
        if (conversation.actions.isNotEmpty()) GlassPanel(Modifier.fillMaxWidth()) {
            conversation.actions.forEach { action ->
                val icon = when (action.label) {
                    "Star", "Unstar" -> Icons.Outlined.StarBorder
                    "Invite members" -> Icons.Outlined.PersonAdd
                    "Leave conversation" -> Icons.AutoMirrored.Outlined.ExitToApp
                    "Edit conversation" -> Icons.Outlined.Edit
                    else -> Icons.Outlined.Tune
                }
                SheetLink(action.label, icon) {
                    close()
                    act(action, conversation.subject)
                }
            }
        }
    }
}
