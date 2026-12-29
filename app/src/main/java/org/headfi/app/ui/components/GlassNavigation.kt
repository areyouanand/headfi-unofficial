package org.headfi.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.headfi.app.model.*
import org.headfi.app.ui.theme.glass

/** The platform honours the device's touch feedback setting and intensity. */
@Composable
private fun navClick(action: () -> Unit): () -> Unit {
    val view = LocalView.current
    return {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        action()
    }
}

@Composable
internal fun AppToolbar(
    website: Boolean, title: String, canRead: Boolean, onReader: () -> Unit,
    onBack: () -> Unit, onSearch: () -> Unit, onMenu: () -> Unit,
    onMessages: () -> Unit, unread: Int, inMessages: Boolean
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).heightIn(min = 66.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        if (website) {
            IconButton(onClick = navClick(onBack)) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium)
        } else {
            HomeBrand(Modifier.weight(1f))
        }
        if (!website) {
            Box(Modifier.padding(end = 5.dp).glass(26.dp)) {
                IconButton(onClick = navClick(onMessages), modifier = Modifier.background(
                    if (inMessages) colors.primary else Color.Transparent, CircleShape
                )) {
                    BadgedBox(badge = { if (unread > 0) Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) {
                        Icon(Icons.Outlined.MailOutline, "Messages", tint = if (inMessages) colors.onPrimary else colors.onSurface)
                    }
                }
            }
        }
        Row(Modifier.glass(32.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = navClick(onSearch)) { Icon(Icons.Outlined.Search, "Search") }
            if (!website || canRead) {
                VerticalDivider(Modifier.height(20.dp), color = colors.outlineVariant)
                IconButton(onClick = navClick(onReader)) {
                    if (website) Icon(Icons.AutoMirrored.Outlined.MenuBook, "Open in reader", tint = colors.primary)
                    else Icon(Icons.Outlined.Language, "Open full website", tint = colors.primary)
                }
            }
            IconButton(onClick = navClick(onMenu)) { Icon(Icons.Outlined.Widgets, "Explore and page tools") }
        }
    }
}

internal fun fitHomeTitle(availablePx: Int, measure: (Int) -> Int): Int =
    (24 downTo 10).firstOrNull { measure(it) <= availablePx } ?: 10

@Composable
private fun HomeBrand(modifier: Modifier = Modifier) {
    val name = "Head-Fi"
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val style = LocalTextStyle.current.copy(
        fontWeight = FontWeight.Bold, letterSpacing = (-.035f).em, lineHeight = 1.2.em
    )
    BoxWithConstraints(
        modifier.padding(start = 4.dp, end = 8.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        // Use the same font, scaling and pixel rounding as Text, including vendor fonts.
        val size = fitHomeTitle(constraints.maxWidth) {
            measurer.measure(name, style.copy(fontSize = it.sp), softWrap = false, maxLines = 1).size.width
        }
        Text(name, style = style.copy(fontSize = size.sp), maxLines = 2)
    }
}

@Composable
internal fun AppDock(
    rail: Boolean,
    items: List<BottomBarItem>,
    session: UserSessionState,
    url: String,
    selected: HeadFiSection?,
    canBack: Boolean,
    canForward: Boolean,
    scrolling: Boolean,
    onAction: (BottomBarItem, Boolean) -> Unit,
    onProfile: () -> Unit
) {
    val actions = items.filter { it.isVisibleTo(session.isSignedIn) }.ifEmpty { listOf(BottomBarItem.HOME) }
    val path = url.substringBefore('#').substringBefore('?')
    val activeIndex = actions.indexOfFirst { option ->
        when (option) {
            BottomBarItem.ALERTS -> path.contains("/account/alerts")
            BottomBarItem.BOOKMARKS -> path.contains("/account/bookmarks")
            BottomBarItem.WATCHED_THREADS -> path.contains("/watched/threads")
            BottomBarItem.CONVERSATIONS -> path.contains("/conversations") || path.contains("/direct-messages")
            else -> selected != null && option.section == selected
        }
    }
    val frosted = LocalGlassDock.current
    val tint by animateFloatAsState(
        if (!scrolling) 1f else if (frosted) .79f else .9f,
        tween(if (scrolling) 130 else 210), label = "Dock glass tint"
    )
    @Composable fun item(index: Int, modifier: Modifier, compact: Boolean = false, iconsOnly: Boolean = false) {
        val option = actions.getOrNull(index)
        val active = activeIndex == index
        val count = when (option) {
            null -> session.totalUnread
            BottomBarItem.ALERTS -> session.unreadAlerts
            BottomBarItem.CONVERSATIONS -> session.unreadConversations
            else -> 0
        }
        val enabled = when (option) {
            BottomBarItem.BACK -> canBack
            BottomBarItem.FORWARD -> canForward
            else -> true
        }
        DockButton(modifier, option?.shortLabel ?: "Profile", option?.label ?: "Profile and settings",
            (if (active) option?.selectedIcon else option?.icon) ?: Icons.Outlined.PersonOutline,
            count, active, enabled, compact, iconsOnly) {
            if (option == null) onProfile() else onAction(option, active)
        }
    }
    if (rail) {
        BoxWithConstraints {
            val count = actions.size + 1
            val compact = maxHeight < 32.dp + 58.dp * count + 6.dp * (count - 1)
            // Budget the space around the buttons first. Short landscape screens
            // can fit all five destinations without reducing the 48 dp touch targets.
            val spare = (maxHeight - 48.dp * count).coerceAtLeast(0.dp)
            val edge = if (compact) minOf(6.dp, spare / 5) else 10.dp
            val inner = minOf(6.dp, spare / 5)
            val gap = if (compact) minOf(2.dp, spare / (5 * count)) else 6.dp
            val height = ((maxHeight - (edge + inner) * 2 - gap * (count - 1)) / count).coerceIn(48.dp, 58.dp)
            val iconsOnly = height < 32.dp + 14.dp * LocalDensity.current.fontScale
            Column(Modifier.padding(start = 10.dp, top = edge, bottom = edge).width(88.dp)
                .glass(36.dp, elevated = true, tintStrength = tint).verticalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = inner),
                verticalArrangement = Arrangement.spacedBy(gap)) {
                repeat(count) { item(it, Modifier.fillMaxWidth().height(height), compact, iconsOnly) }
            }
        }
    } else {
        // The two edges settle at slightly different speeds to stretch the lens
        // as the selected tab changes and spring it back into place.
        val start by animateFloatAsState(activeIndex.coerceAtLeast(0).toFloat(), spring(.8f, 470f), label = "Lens start")
        val end by animateFloatAsState(activeIndex.coerceAtLeast(0).toFloat(), spring(.78f, 800f), label = "Lens end")
        val primary = MaterialTheme.colorScheme.primary
        Row(Modifier.widthIn(max = 580.dp).fillMaxWidth().padding(dockPadding)
            .glass(40.dp, elevated = true, frosted = frosted, tintStrength = tint).padding(5.dp).drawBehind {
                if (activeIndex >= 0) {
                    val w = size.width / (actions.size + 1)
                    val right = (maxOf(start, end) + 1) * w
                    val left = minOf(start, end) * w
                    val x = if (layoutDirection == LayoutDirection.Ltr) left else size.width - right
                    drawRoundRect(primary.copy(.34f), Offset(x, 0f), Size(right - left, size.height),
                        CornerRadius(size.height / 2))
                }
            }, verticalAlignment = Alignment.CenterVertically) {
            repeat(actions.size + 1) { item(it, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun DockButton(
    modifier: Modifier, label: String, name: String, icon: ImageVector,
    count: Int, active: Boolean, enabled: Boolean, compact: Boolean, iconsOnly: Boolean, click: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val tint by animateColorAsState(when {
        !enabled -> colors.onSurface.copy(.4f)
        active -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }, label = "dock icon")
    val scale by animateFloatAsState(if (active) 1.07f else 1f, spring(.65f, 480f), label = "dock scale")
    val selection by animateFloatAsState(if (active) 1f else 0f, label = "dock lens")
    Column(modifier.clip(CircleShape)
        .background(Brush.linearGradient(listOf(
            colors.primary.copy(alpha = selection * .78f), colors.primary.copy(alpha = selection),
            colors.primary.copy(alpha = selection * .9f)
        )))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(.68f * selection),
            Color.Transparent, Color.White.copy(.23f * selection))), CircleShape)
        .selectable(selected = active, enabled = enabled, role = Role.Tab, onClick = navClick(click))
        .semantics { contentDescription = name }
        .heightIn(min = if (compact) 48.dp else 58.dp).padding(vertical = if (compact) 3.dp else 6.dp, horizontal = 1.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        BadgedBox(badge = { if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
            Icon(icon, null, Modifier.size(23.dp).graphicsLayer { scaleX = scale; scaleY = scale }, tint = tint)
        }
        if (!iconsOnly) {
            Spacer(Modifier.height(3.dp))
            Text(label, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, color = tint)
        }
    }
}

@Composable
internal fun FindBar(
    query: String, change: (String) -> Unit, status: String,
    step: (Boolean) -> Unit, dismiss: () -> Unit
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).glass(30.dp).fillMaxWidth().padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(query, change, Modifier.weight(1f).focusRequester(focus),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            singleLine = true, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { step(true) }),
            decorationBox = { input ->
                if (query.isEmpty()) Text("Find in page", maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                input()
            })
        Text(status, style = MaterialTheme.typography.labelSmall)
        IconButton(onClick = { step(false) }) { Icon(Icons.Outlined.KeyboardArrowUp, "Previous match") }
        IconButton(onClick = { step(true) }) { Icon(Icons.Outlined.KeyboardArrowDown, "Next match") }
        IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, "Close find") }
    }
}
