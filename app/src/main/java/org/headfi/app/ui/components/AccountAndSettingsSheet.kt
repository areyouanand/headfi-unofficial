package org.headfi.app.ui.components

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.headfi.app.model.AppPreferences
import org.headfi.app.model.BottomBarItem
import org.headfi.app.model.PollInterval
import org.headfi.app.model.QuickDestination
import org.headfi.app.model.SiteLayout
import org.headfi.app.model.TextSize
import org.headfi.app.model.ThemeMode
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.oceanBackground
import kotlin.math.abs
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountAndSettingsSheet(
    sessionState: UserSessionState,
    preferences: AppPreferences,
    onDismiss: () -> Unit,
    onNavigateUrl: (String) -> Unit,
    onLoginClick: () -> Unit,
    onLogoutClick: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAmoledBlackChange: (Boolean) -> Unit,
    onInjectWebDarkChange: (Boolean) -> Unit,
    onAdBlockerChange: (Boolean) -> Unit,
    onRememberLastPageChange: (Boolean) -> Unit,
    onUnreadNotificationsChange: (Boolean) -> Unit,
    onPollIntervalChange: (PollInterval) -> Unit,
    onTextSizeChange: (TextSize) -> Unit,
    onBlockImagesChange: (Boolean) -> Unit,
    onSiteLayoutChange: (SiteLayout) -> Unit,
    onNativeReaderChange: (Boolean) -> Unit,
    onBottomBarItemsChange: (List<BottomBarItem>) -> Unit,
    onSessionHealthClick: () -> Unit,
    onCheckUnreadNowClick: () -> Unit,
    originalStyle: Boolean = false,
    onOriginalStyleChange: (Boolean) -> Unit = {},
    onDraftsClick: (() -> Unit)? = null
) {
    var settings by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable { mutableStateOf(false) }
    val profileScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val open: (String) -> Unit = { route ->
        onDismiss()
        onNavigateUrl(XenForoUrls.absolute(route))
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = colors.surface.copy(alpha = .98f),
        dragHandle = null
    ) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(.92f)
                .semantics { paneTitle = if (about) "About Head-Fi" else "Profile and settings" }
                .oceanBackground()
                .padding(horizontal = 16.dp)
        ) {
            BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
            if (about) {
                AboutHeadFi(back = { about = false }, close = onDismiss)
                return@Column
            }
            SheetTabs(settings, { settings = it }, onDismiss)
            Column(
                Modifier.weight(1f).fillMaxWidth()
                    .verticalScroll(if (settings) settingsScroll else profileScroll)
                    .padding(top = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (settings) {
                    val reader = if (preferences.nativeReaderEnabled) "Native reader" else "Full website"
                    PreferenceGroup(
                        Icons.AutoMirrored.Outlined.MenuBook, "Reading",
                        "$reader · ${preferences.textSize.label} text"
                    ) {
                        ToggleOption(
                            "Native reader", "Turn off to always use the full website.",
                            preferences.nativeReaderEnabled, onNativeReaderChange
                        )
                        ToggleOption(
                            "Resume on launch", "Keep the last 12 threads and resume on launch. Turn off to clear history.",
                            preferences.rememberLastPage, onRememberLastPageChange
                        )
                        ToggleOption(
                            "Data saver",
                            if (originalStyle) "Skip reader images on metered connections." else "Skip images on metered connections.",
                            preferences.blockImages, onBlockImagesChange
                        )
                        Choices(
                            if (originalStyle) "Reader text size" else "Text size",
                            TextSize.entries, preferences.textSize, { it.label }, onTextSizeChange
                        )
                        Text(
                            "Posts will use this text size.",
                            fontSize = (16 * preferences.textSize.scale).sp,
                            lineHeight = (23 * preferences.textSize.scale).sp,
                            color = colors.onSurfaceVariant
                        )
                    }
                    PreferenceGroup(
                        Icons.Outlined.Language, "Website",
                        preferences.siteLayout.label + if (originalStyle) " · Original style" else " · App styling"
                    ) {
                        Choices("Site layout", SiteLayout.entries, preferences.siteLayout, { it.label }, onSiteLayoutChange)
                        ToggleOption(
                            "Original website",
                            "Keep Head-Fi’s colors, text size and images. Disable ad blocking on the site. Refresh to restore blocked content.",
                            originalStyle, onOriginalStyleChange
                        )
                        ToggleOption(
                            "Dark web pages", "Match the site to the app in dark mode.",
                            preferences.injectWebDarkTheme && !originalStyle, onInjectWebDarkChange, !originalStyle
                        )
                        ToggleOption(
                            "Block ads and trackers", "Filter known ad and tracking domains.",
                            preferences.adBlockerEnabled && !originalStyle, onAdBlockerChange, !originalStyle
                        )
                    }
                    PreferenceGroup(Icons.Outlined.Palette, "Appearance", preferences.themeMode.label) {
                        Choices("Theme", ThemeMode.entries, preferences.themeMode, { it.label }, onThemeModeChange)
                        ToggleOption(
                            "AMOLED black", "Use a pure black background in dark mode.",
                            preferences.amoledBlack, onAmoledBlackChange
                        )
                    }
                    PreferenceGroup(
                        Icons.Outlined.DashboardCustomize, "Navigation",
                        "${preferences.bottomBarItems.size} of ${BottomBarItem.MAX_SELECTED} shortcuts"
                    ) {
                        ShortcutEditor(preferences.bottomBarItems, sessionState.isSignedIn, onBottomBarItemsChange)
                    }
                    PreferenceGroup(
                        Icons.Outlined.NotificationsNone, "Notifications",
                        when {
                            !sessionState.isSignedIn -> "Sign in to get updates"
                            preferences.unreadNotificationsEnabled -> preferences.pollInterval.label
                            else -> "Off"
                        }
                    ) {
                        NotificationOptions(
                            preferences, sessionState.isSignedIn, onUnreadNotificationsChange, onPollIntervalChange,
                            onCheckUnreadNowClick, { onDismiss(); onLoginClick() }
                        )
                    }
                    GlassPanel(Modifier.fillMaxWidth()) {
                        ActionRow(
                            Icons.Outlined.Info, "About Head-Fi", "Check for updates",
                            onClick = { about = true }
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 16.dp),
                            color = colors.outlineVariant.copy(alpha = .45f))
                        ActionRow(
                            Icons.Outlined.MonitorHeart, "Session health", "Check connectivity and saved sign-in",
                            onClick = onSessionHealthClick
                        )
                    }
                } else {
                    AccountOverview(
                        sessionState, preferences, open,
                        onDraftsClick = onDraftsClick,
                        onCheckSession = onSessionHealthClick,
                        onSignIn = { onDismiss(); onLoginClick() },
                        onSignOut = { onDismiss(); onLogoutClick() }
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetTabs(settings: Boolean, onSelect: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(if (settings) 1f else 0f, label = "Profile tab")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(28.dp))
                .background(colors.primary.copy(alpha = .09f))
                .padding(4.dp).selectableGroup()
                .drawBehind {
                    val slot = size.width / 2f
                    val fraction = if (layoutDirection == LayoutDirection.Rtl) 1f - position else position
                    drawRoundRect(
                        color = colors.surface,
                        topLeft = Offset(slot * fraction, 0f),
                        size = Size(slot, size.height),
                        cornerRadius = CornerRadius(24.dp.toPx())
                    )
                }
        ) {
            listOf("Profile", "Settings").forEachIndexed { index, label ->
                val selected = settings == (index == 1)
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                        .selectable(selected, role = Role.Tab, onClick = { onSelect(index == 1) })
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label, color = if (selected) colors.primary else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
        FilledTonalIconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Outlined.Close, "Close profile and settings")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountOverview(
    session: UserSessionState,
    preferences: AppPreferences,
    open: (String) -> Unit,
    onDraftsClick: (() -> Unit)?,
    onCheckSession: () -> Unit,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val signedIn = session.isSignedIn
    val name = session.username.ifBlank { preferences.savedUsername }.ifBlank { "Head-Fi member" }
    var confirmSignOut by rememberSaveable { mutableStateOf(false) }
    GlassPanel(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth()
                .background(Brush.linearGradient(listOf(colors.primaryContainer.copy(alpha = .75f), colors.surface.copy(alpha = .1f))))
                .drawBehind {
                    val step = 5.dp.toPx()
                    val y = size.height * .25f
                    for (i in 0..24) {
                        val x = size.width - i * step
                        val amplitude = (4f + 32f * abs(sin(i * .43f)) * abs(sin(i * 1.4f))) * density
                        drawLine(
                            colors.primary.copy(alpha = (1 - i / 24f) * .19f),
                            Offset(x, y - amplitude), Offset(x, y + amplitude),
                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round
                        )
                    }
                }.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(colors.primary),
                    contentAlignment = Alignment.Center
                ) {
                    HeadFiMonochromeLogoIcon(size = 38.dp, tint = colors.onPrimary)
                    if (signedIn && session.avatarUrl.isNotBlank() && !preferences.blockImages) {
                        AsyncImage(
                            session.avatarUrl, null, modifier = Modifier.matchParentSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        if (signedIn) name else "Welcome to Head-Fi",
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    Caption(
                        when {
                            session.isLoggedIn -> "Signed in"
                            signedIn -> "Saved sign-in"
                            else -> "Follow discussions, message members and save posts."
                        }
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Button(onClick = { if (signedIn) open(session.profileUrl.ifBlank { "/account/" }) else onSignIn() }) {
                    Text(if (!signedIn) "Sign in" else if (session.profileUrl.isNotBlank()) "My profile" else "My account")
                }
                OutlinedButton(onClick = { open(if (signedIn) "/conversations/add" else "/register/") }) {
                    Text(if (signedIn) "New message" else "Register")
                }
            }
        }
    }
    if (signedIn) {
        SectionLabel("Your activity")
        GlassPanel(Modifier.fillMaxWidth()) {
            if (onDraftsClick != null) ActionRow(Icons.Outlined.EditNote, "Forum drafts", "Saved on this device", onClick = onDraftsClick)
            ActionRow(Icons.Outlined.Groups, "Members") { open("/members/") }
            ActionRow(Icons.Outlined.NotificationsNone, "Alerts", count = session.unreadAlerts) {
                open(QuickDestination.ALERTS.url)
            }
            ActionRow(Icons.Outlined.MailOutline, "Messages", count = session.unreadConversations) {
                open(QuickDestination.CONVERSATIONS.url)
            }
            ActionRow(Icons.Outlined.BookmarkBorder, "Bookmarks") { open(QuickDestination.BOOKMARKS.url) }
            ActionRow(Icons.Outlined.Visibility, "Watched threads") { open(QuickDestination.WATCHED_THREADS.url) }
            ActionRow(Icons.Outlined.Forum, "Watched forums") { open(QuickDestination.WATCHED_FORUMS.url) }
        }
        SectionLabel("Head-Fi settings")
        GlassPanel(Modifier.fillMaxWidth()) {
            ActionRow(Icons.Outlined.PersonOutline, "Account details", "Profile and avatar") { open("/account/") }
            ActionRow(Icons.Outlined.Tune, "Site preferences", "Alerts, emails and site options") { open("/account/preferences") }
            ActionRow(Icons.Outlined.Edit, "Signature") { open("/account/signature") }
            ActionRow(Icons.Outlined.VisibilityOff, "Privacy") { open("/account/privacy") }
            ActionRow(Icons.Outlined.Lock, "Password and security") { open("/account/security") }
        }
        TextButton(
            onClick = { confirmSignOut = true },
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.AutoMirrored.Outlined.Logout, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sign out on this device")
        }
    } else {
        SectionLabel("Explore Head-Fi")
        GlassPanel(Modifier.fillMaxWidth()) {
            ActionRow(Icons.Outlined.Explore, "New posts") { open(QuickDestination.NEW_POSTS.url) }
            ActionRow(Icons.Outlined.Groups, "Members") { open("/members/") }
            ActionRow(Icons.AutoMirrored.Outlined.Article, "Articles and CanJam") { open(QuickDestination.ARTICLES.url) }
            ActionRow(Icons.AutoMirrored.Outlined.HelpOutline, "Help center") { open("/help/") }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            ActionRow(Icons.Outlined.MonitorHeart, "Session health", "Check a sign-in problem", onClick = onCheckSession)
        }
        TextButton(onClick = { open("/lost-password/") }, modifier = Modifier.fillMaxWidth()) {
            Text("Forgot your password?")
        }
    }
    if (signedIn && confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out of Head-Fi?") },
            text = { Text("This removes your saved sign-in on this device and stops updates until you sign in again.") },
            confirmButton = { TextButton(onClick = onSignOut) { Text("Sign out", color = colors.error) } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun NotificationOptions(
    preferences: AppPreferences,
    signedIn: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onIntervalChange: (PollInterval) -> Unit,
    onCheckNow: () -> Unit,
    onSignIn: () -> Unit
) {
    val context = LocalContext.current
    ToggleOption(
        "Background notifications", "Check for alerts, messages and replies in watched threads.",
        preferences.unreadNotificationsEnabled, onEnabledChange, signedIn || preferences.unreadNotificationsEnabled
    )
    if (!signedIn) {
        OutlinedButton(onClick = onSignIn) { Text("Sign in for updates") }
    } else if (preferences.unreadNotificationsEnabled) {
        Choices("Check frequency", PollInterval.entries, preferences.pollInterval, { it.label }, onIntervalChange)
        Caption("Android may delay checks to save battery.")
        FilledTonalButton(onClick = onCheckNow, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Check now")
        }
    }
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    TextButton(onClick = {
        runCatching { context.startActivity(intent) }.onFailure {
            android.widget.Toast.makeText(context, "Notification settings are unavailable", android.widget.Toast.LENGTH_SHORT).show()
        }
    }, modifier = Modifier.fillMaxWidth()) {
        Text("Android notification settings")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutEditor(
    selected: List<BottomBarItem>,
    signedIn: Boolean,
    update: (List<BottomBarItem>) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Caption("Move or remove shortcuts to make room for others. Profile always stays at the end.")
    selected.forEachIndexed { index, item ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(item.label, style = MaterialTheme.typography.titleSmall)
                if (!item.isVisibleTo(signedIn)) Caption("Hidden until sign-in")
            }
            IconButton(enabled = index > 0, onClick = { update(selected.moveShortcut(index, index - 1)) }) {
                Icon(Icons.Outlined.KeyboardArrowUp, "Move ${item.label} up")
            }
            IconButton(enabled = index < selected.lastIndex, onClick = { update(selected.moveShortcut(index, index + 1)) }) {
                Icon(Icons.Outlined.KeyboardArrowDown, "Move ${item.label} down")
            }
            IconButton(enabled = selected.size > 1, onClick = { update(selected - item) }) {
                Icon(Icons.Outlined.RemoveCircleOutline, "Remove ${item.label}")
            }
        }
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f))
    Text("Available shortcuts", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BottomBarItem.entries.filter { it !in selected && it.isVisibleTo(signedIn) }.forEach { item ->
            AssistChip(
                enabled = selected.size < BottomBarItem.MAX_SELECTED,
                onClick = { update(selected + item) },
                leadingIcon = { Icon(item.icon, null, modifier = Modifier.size(18.dp)) },
                label = { Text(item.label) }
            )
        }
    }
    TextButton(
        onClick = { update(BottomBarItem.DEFAULT) }, enabled = selected != BottomBarItem.DEFAULT,
        modifier = Modifier.fillMaxWidth()
    ) { Text("Restore defaults") }
}

private fun List<BottomBarItem>.moveShortcut(from: Int, to: Int) =
    toMutableList().apply { add(to, removeAt(from)) }

@Composable
private fun PreferenceGroup(
    icon: ImageVector,
    title: String,
    summary: String,
    content: @Composable ColumnScope.() -> Unit
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "Section arrow")
    GlassPanel(Modifier.fillMaxWidth()) {
        ActionRow(
            icon, title, summary,
            modifier = Modifier.semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
            affordance = { Icon(Icons.Outlined.KeyboardArrowDown, null, modifier = Modifier.rotate(rotation)) }
        ) { expanded = !expanded }
        AnimatedVisibility(visible = expanded) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
                content()
            }
        }
    }
}

@Composable
internal fun ActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    count: Int = 0,
    modifier: Modifier = Modifier,
    affordance: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    },
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape).background(colors.primary.copy(alpha = .09f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = colors.primary, modifier = Modifier.size(20.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Caption(subtitle)
        }
        if (count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) }
        affordance()
    }
}

@Composable
private fun ToggleOption(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleSmall,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = .65f)
            )
            Caption(subtitle)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(label(option)) },
                    shape = CircleShape
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(
        title, modifier = Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
