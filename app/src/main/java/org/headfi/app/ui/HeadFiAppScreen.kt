package org.headfi.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.headfi.app.data.ForumDraftStore
import org.headfi.app.data.SavedForumDraft
import org.headfi.app.model.*
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.components.*
import org.headfi.app.ui.native.*
import org.headfi.app.ui.theme.oceanBackground
import org.headfi.app.util.DownloadAndShareHelper
import org.headfi.app.webview.SiteLinks

private enum class Panel { DIRECTORY, SEARCH, PROFILE, DRAFTS, HEALTH, IMAGE, NOTIFICATIONS }

@Composable
fun HeadFiAppScreen(
    viewModel: MainViewModel,
    deepLinkUrl: String?,
    onConsumeDeepLink: () -> Unit,
    onFileChooserRequested: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsState()
    val session by viewModel.sessionState.collectAsState()
    val history by viewModel.history.collectAsState()
    val epoch by viewModel.accountEpoch.collectAsState()
    val repository = viewModel.content
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val start = remember {
        SiteLinks.internalUrl(deepLinkUrl)
            ?: prefs.lastVisitedUrl.takeIf { prefs.rememberLastPage && SiteLinks.returnPage(it) != null }
            ?: SiteLinks.HOME
    }
    val navigator = remember(epoch) {
        NativeNavigator(if (epoch == 0) nativeDestinationFor(start) ?: NativeDestination.Home() else NativeDestination.Home())
    }
    val writing = remember(epoch, session.username, session.isSignedIn) {
        ForumWriting(ForumDraftStore.get(context, session))
    }
    var webStart by remember(epoch) {
        val target = if (epoch == 0) start else SiteLinks.HOME
        mutableStateOf(target.takeIf { !prefs.nativeReaderEnabled || nativeDestinationFor(target) == null })
    }
    var webPage by remember(epoch) { mutableStateOf(webStart ?: start) }
    var web by remember(epoch) { mutableStateOf<WebView?>(null) }
    var siteTitle by remember { mutableStateOf("Head-Fi") }
    var webBack by remember { mutableStateOf(false) }
    var webForward by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var resolved by remember(navigator.current) { mutableStateOf(navigator.current.url) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var image by remember { mutableStateOf("") }
    var find by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var match by remember { mutableIntStateOf(0) }
    var count by remember { mutableIntStateOf(0) }
    var dockVisible by remember { mutableStateOf(true) }
    var scrolling by remember { mutableStateOf(false) }
    val scrollEvents = remember { Channel<Unit>(Channel.CONFLATED) }
    val marketLayout = remember(prefs.marketGrid, viewModel) { MarketLayout(prefs.marketGrid, viewModel::setMarketGrid) }
    val siteOpen = webStart != null
    val writingReply = !siteOpen && navigator.current is NativeDestination.ForumReply
    val active = if (siteOpen) webPage else resolved
    val nativePage = nativeDestinationFor(active)
    val canBack = if (siteOpen) webBack || prefs.nativeReaderEnabled else navigator.canGoBack
    val canForward = if (siteOpen) webForward else navigator.canGoForward
    val online = rememberOnline()
    val loadImages = !prefs.blockImages || !online.metered
    val showNotice: (String) -> Unit = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }

    fun closeFind() {
        find = false
        query = ""
        web?.clearMatches()
        count = 0
    }

    fun refreshPage() {
        if (siteOpen) {
            error = null
            web?.reload()
        } else {
            repository.invalidateAll()
            refresh++
        }
    }

    fun leaveSite() {
        closeFind()
        webStart = null
        web = null
        error = null
        webBack = false
        webForward = false
        dockVisible = true
        repository.invalidateAll()
        refresh++
    }

    fun website(raw: String) {
        panel = null
        val url = SiteLinks.internalUrl(raw)
        if (url == null) {
            DownloadAndShareHelper.openInCustomTab(context, raw)
            return
        }
        closeFind()
        dockVisible = true
        error = null
        webPage = url
        if (webStart == null || web == null) {
            webStart = url
            siteTitle = "Head-Fi"
        } else web?.loadUrl(url)
    }

    fun open(raw: String, section: Boolean = false) {
        panel = null
        val target = SiteLinks.internalUrl(raw)
        val native = if (prefs.nativeReaderEnabled && target != null) nativeDestinationFor(target) else null
        if (native == null) website(raw) else {
            if (webStart != null) leaveSite()
            if (section) {
                if (navigator.current == native) scope.launch { navigator.listState(native.url).animateScrollToItem(0) }
                navigator.reset(native)
            } else navigator.open(native)
            dockVisible = true
        }
    }

    fun resumeDraft(draft: SavedForumDraft) {
        panel = null
        if (siteOpen) leaveSite()
        navigator.open(NativeDestination.ForumReply(draft.url, draft.title))
    }

    fun togglePage() {
        panel = null
        if (!siteOpen) website(active)
        else if (nativePage != null) {
            if (!prefs.nativeReaderEnabled) viewModel.setNativeReaderEnabled(true)
            leaveSite()
            if (active != resolved && nativePage.url != navigator.current.url) navigator.open(nativePage)
        }
    }

    fun goBack() {
        when {
            find -> closeFind()
            siteOpen && web?.canGoBack() == true -> web?.goBack()
            siteOpen && prefs.nativeReaderEnabled -> leaveSite()
            !siteOpen -> navigator.back()
            else -> website(SiteLinks.HOME)
        }
    }

    fun onAction(option: BottomBarItem) {
        panel = null
        when (option) {
            BottomBarItem.BACK -> goBack()
            BottomBarItem.FORWARD -> if (siteOpen) web?.goForward() else navigator.forward()
            BottomBarItem.SEARCH -> panel = Panel.SEARCH
            BottomBarItem.FIND_IN_PAGE -> {
                if (!siteOpen) website(active)
                find = true
            }
            BottomBarItem.REFRESH -> refreshPage()
            BottomBarItem.WATCHED_THREADS -> open(QuickDestination.WATCHED_THREADS.url)
            BottomBarItem.ALERTS -> open(QuickDestination.ALERTS.url)
            BottomBarItem.BOOKMARKS -> website(QuickDestination.BOOKMARKS.url)
            BottomBarItem.CONVERSATIONS -> open(QuickDestination.CONVERSATIONS.url)
            BottomBarItem.SHARE -> DownloadAndShareHelper.sharePage(context, if (siteOpen) siteTitle else "Head-Fi", active)
            BottomBarItem.OPEN_EXTERNAL -> DownloadAndShareHelper.openInCustomTab(context, active)
            else -> option.section?.let { open(it.url, true) }
        }
    }

    fun onDockTap(option: BottomBarItem, selected: Boolean) {
        if (selected) {
            // A highlighted tab can represent a nested thread or listing. Keep its stack
            // intact while scrolling. At the top, another tap can return to the section.
            dockVisible = true
            if (siteOpen) {
                val browser = web ?: return
                if (browser.scrollY > 0) {
                    browser.pageUp(true)
                    return
                }
            } else {
                val current = navigator.listState(navigator.current.url)
                if (current.canScrollBackward) {
                    scope.launch { current.animateScrollToItem(0) }
                    return
                }
            }
            if (option.isRootPage(active)) return
        }
        onAction(option)
    }

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!it) panel = Panel.NOTIFICATIONS
    }
    fun notifications(enabled: Boolean) {
        viewModel.setUnreadNotificationsEnabled(enabled)
        if (!enabled) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) panel = Panel.NOTIFICATIONS
    }

    BackHandler(enabled = panel == null && (find || canBack)) { goBack() }
    LaunchedEffect(deepLinkUrl) {
        deepLinkUrl?.let {
            if (it != active) open(it)
            onConsumeDeepLink()
        }
    }
    LaunchedEffect(navigator.current, siteOpen) {
        if (!siteOpen && !writingReply) viewModel.onUrlChanged(resolved)
        dockVisible = true
    }
    LaunchedEffect(online.available) {
        if (online.available && (error != null || !siteOpen && online.reconnected)) refreshPage()
    }
    LaunchedEffect(web, find, query, loading) {
        if (find && !loading) {
            if (query.isBlank()) { web?.clearMatches(); count = 0 } else web?.findAllAsync(query)
        }
    }
    // Collapse high-frequency scroll callbacks into a single start and stop transition.
    LaunchedEffect(scrollEvents) {
        for (event in scrollEvents) {
            scrolling = true
            do { delay(100) } while (scrollEvents.tryReceive().isSuccess)
            scrolling = false
        }
    }
    val density = LocalDensity.current
    val scroll = remember(navigator.current, density) {
        object : NestedScrollConnection {
            val hideAt = with(density) { 28.dp.toPx() }
            val revealAt = with(density) { 7.dp.toPx() }
            var delta = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (consumed.y != 0f) scrollEvents.trySend(Unit)
                if (consumed.y * delta < 0) delta = 0f
                delta += consumed.y
                if (delta < -hideAt) dockVisible = false
                if (delta > revealAt || available.y > revealAt) dockVisible = true
                return Offset.Zero
            }
        }
    }
    val section = when {
        active == SiteLinks.HOME || active.trimEnd('/') == XenForoUrls.BASE -> HeadFiSection.HOME
        active.contains("/posts/") -> HeadFiSection.FORUMS
        else -> HeadFiSection.fromUrl(active).takeUnless { it == HeadFiSection.HOME }
    }
    val ime = WindowInsets.ime.getBottom(density) > 0
    val reading = !siteOpen && navigator.current is NativeDestination.Thread
    BoxWithConstraints(Modifier.fillMaxSize().oceanBackground().safeDrawingPadding()) {
        val rail = maxWidth >= 680.dp || (maxWidth >= 530.dp && maxHeight < 480.dp)
        @Composable fun Dock() = AppDock(rail, prefs.bottomBarItems, session, active, section, canBack, canForward,
            scrolling, ::onDockTap, onProfile = { panel = Panel.PROFILE })
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (rail && !writingReply) Dock()
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (find) FindBar(query, { query = it }, if (query.isEmpty()) "" else "${if (count > 0) match + 1 else 0}/$count",
                    { web?.findNext(it) }, ::closeFind)
                else if (!writingReply) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !reading || dockVisible,
                        enter = expandVertically(tween(210), expandFrom = Alignment.Bottom) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(190), shrinkTowards = Alignment.Bottom) + fadeOut(tween(140))
                    ) {
                        AppToolbar(siteOpen, siteTitle, nativePage != null, ::togglePage, ::goBack,
                            { panel = Panel.SEARCH }, { panel = Panel.DIRECTORY },
                            { open(QuickDestination.CONVERSATIONS.url) }, session.unreadConversations,
                            nativePage is NativeDestination.Messages)
                    }
                }
                MinimizedComposer(writing, !writingReply && !siteOpen && !ime && (!reading || dockVisible), ::resumeDraft)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    if (siteOpen) {
                        key(epoch) {
                            HeadFiWebView(
                                initialUrl = webStart!!, enableDarkCss = prefs.injectWebDarkTheme && colors.surface.luminance() < .4f,
                                amoledBlack = prefs.amoledBlack, adBlockerEnabled = prefs.adBlockerEnabled,
                                textScale = prefs.textSize.scale, loadImages = loadImages,
                                desktopMode = prefs.siteLayout == SiteLayout.DESKTOP,
                                refreshAccentColor = colors.primary.toArgb(), refreshBackgroundColor = colors.surface.toArgb(),
                                onWebViewReady = { web = it },
                                onUrlChanged = {
                                    if (error != null) error = null
                                    webPage = it
                                    viewModel.onUrlChanged(it)
                                    dockVisible = true
                                },
                                onTitleChanged = { siteTitle = it.substringBefore(" | ").trim().ifBlank { "Head-Fi" } },
                                onProgressChanged = { progress = it }, onLoadingStateChanged = { loading = it },
                                onNavigationStateChanged = { back, forward -> webBack = back; webForward = forward },
                                onNetworkError = { error = it },
                                onSessionUpdate = viewModel::onXenForoSessionDetected,
                                onFileChooserRequested = onFileChooserRequested,
                                onImageLongPressed = { image = it; panel = Panel.IMAGE },
                                onWebViewScrolled = { y, old ->
                                    if (y != old) scrollEvents.trySend(Unit)
                                    if (y < 90 || y < old - 4) dockVisible = true
                                    else if (y > 220 && y > old + 5) dockVisible = false
                                },
                                onFindMatchCount = { current, total -> match = current; count = total },
                                originalStyle = prefs.originalStyle
                            )
                        }
                        if (loading) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(3.dp))
                        if (error != null) {
                            Surface(color = colors.errorContainer, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Couldn’t load this page", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    TextButton(onClick = ::refreshPage) { Text("Retry") }
                                    IconButton(onClick = { error = null }) { Icon(Icons.Outlined.Close, "Dismiss error") }
                                }
                            }
                        }
                    } else {
                        Box(Modifier.widthIn(max = 900.dp).fillMaxSize().nestedScroll(scroll)) {
                            ReaderViewport(!rail && !ime && !writingReply, dockVisible, { Dock() }) {
                                CompositionLocalProvider(LocalMarketLayout provides marketLayout, LocalForumWriting provides writing) {
                                    NativeContentHost(
                                        navigator, repository, refresh, prefs.textSize.scale, loadImages, session,
                                        ::refreshPage, ::website, { DownloadAndShareHelper.openInCustomTab(context, it) },
                                        history, viewModel::clearHistory, viewModel::onReadPost, { resolved = it },
                                        canCheckUpdates = online.available && loadImages && panel == null
                                    )
                                }
                            }
                        }
                    }
                }
                androidx.compose.animation.AnimatedVisibility(siteOpen && !rail && dockVisible && !ime,
                    enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { Dock() }
            }
        }
    }

    val close: () -> Unit = { panel = null }
    when (panel) {
        Panel.DIRECTORY -> SiteDirectory(
            session, web, canBack, canForward, close, ::onAction, { open(it) }, ::website,
            { panel = Panel.PROFILE }, ::togglePage, nativePage != null,
            prefs.siteLayout == SiteLayout.DESKTOP,
            { viewModel.setSiteLayout(if (prefs.siteLayout == SiteLayout.DESKTOP) SiteLayout.MOBILE else SiteLayout.DESKTOP) },
            prefs.originalStyle, { viewModel.setOriginalStyle(!prefs.originalStyle) }
        )
        Panel.PROFILE -> AccountAndSettingsSheet(
            sessionState = session, preferences = prefs, onDismiss = close, onNavigateUrl = { open(it) },
            onDraftsClick = if (writing.store != null && prefs.nativeReaderEnabled) ({ panel = Panel.DRAFTS }) else null,
            onLoginClick = { website("${XenForoUrls.BASE}/login/") },
            onLogoutClick = {
                web?.stopLoading()
                web?.clearCache(true)
                web?.clearHistory()
                viewModel.logoutAndClearSession { showNotice("Signed out on this device") }
            },
            onThemeModeChange = viewModel::setThemeMode, onAmoledBlackChange = viewModel::setAmoledBlack,
            onInjectWebDarkChange = viewModel::setInjectWebDarkTheme, onAdBlockerChange = viewModel::setAdBlockerEnabled,
            onRememberLastPageChange = viewModel::setRememberLastPage, onUnreadNotificationsChange = ::notifications,
            onPollIntervalChange = viewModel::setPollInterval, onTextSizeChange = viewModel::setTextSize,
            onBlockImagesChange = viewModel::setBlockImages, onSiteLayoutChange = viewModel::setSiteLayout,
            onNativeReaderChange = { enabled ->
                viewModel.setNativeReaderEnabled(enabled)
                if (!enabled && !siteOpen) website(active)
                else if (enabled && siteOpen && nativePage != null) togglePage()
            },
            onBottomBarItemsChange = viewModel::setBottomBarItems, onSessionHealthClick = { panel = Panel.HEALTH },
            onCheckUnreadNowClick = { viewModel.checkUnreadNow(); showNotice("Checking for new activity…") },
            originalStyle = prefs.originalStyle, onOriginalStyleChange = viewModel::setOriginalStyle
        )
        Panel.DRAFTS -> if (writing.store != null) {
            ForumDraftManager(writing.store, ::resumeDraft, close)
        } else LaunchedEffect(Unit) { close() }
        Panel.HEALTH -> SessionHealthDialog(session, repository, close)
        Panel.SEARCH -> SearchHeadFiDialog(close, { open(it) }, ::website)
        Panel.IMAGE -> AppSheet("Image", close) {
            SheetLink("Save image", Icons.Outlined.Download) {
                close()
                DownloadAndShareHelper.downloadFileOrImage(context, image, web?.settings?.userAgentString)
            }
            SheetLink("Share link", Icons.Outlined.Share) { close(); DownloadAndShareHelper.sharePage(context, "Head-Fi image", image) }
            SheetLink("Open in browser", Icons.Outlined.OpenInBrowser) { close(); DownloadAndShareHelper.openInCustomTab(context, image) }
        }
        Panel.NOTIFICATIONS -> AlertDialog(
            onDismissRequest = close, title = { Text("Notifications are blocked") },
            text = { Text("Allow notifications in Android settings to receive updates from Head-Fi.") },
            confirmButton = { TextButton(onClick = {
                close()
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Settings") } },
            dismissButton = { TextButton(onClick = close) { Text("Later") } }
        )
        null -> Unit
    }
}

private data class Connectivity(val available: Boolean, val metered: Boolean, val reconnected: Boolean = false)

@Composable
private fun rememberOnline(): Connectivity {
    val manager = LocalContext.current.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    var status by remember { mutableStateOf(Connectivity(manager.activeNetwork != null, manager.isActiveNetworkMetered)) }
    DisposableEffect(manager) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                status = Connectivity(true, manager.isActiveNetworkMetered, !status.available)
            }
            override fun onLost(network: Network) {
                status = status.copy(available = false)
            }
            override fun onCapabilitiesChanged(network: Network, caps: android.net.NetworkCapabilities) {
                status = status.copy(metered = !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        onDispose { manager.unregisterNetworkCallback(callback) }
    }
    return status
}
