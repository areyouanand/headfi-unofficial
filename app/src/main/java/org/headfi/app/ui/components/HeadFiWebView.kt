package org.headfi.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import org.headfi.app.net.HeadFiUserAgent
import org.headfi.app.util.DownloadAndShareHelper
import org.headfi.app.webview.AdBlockEngine
import org.headfi.app.webview.HeadFiJsBridge
import org.headfi.app.webview.HeadFiScripts
import org.headfi.app.webview.SessionReturn
import org.headfi.app.webview.SiteLinks

@Composable
fun HeadFiWebView(
    initialUrl: String,
    enableDarkCss: Boolean,
    amoledBlack: Boolean,
    adBlockerEnabled: Boolean,
    textScale: Float,
    loadImages: Boolean,
    desktopMode: Boolean,
    refreshAccentColor: Int,
    refreshBackgroundColor: Int,
    onWebViewReady: (WebView) -> Unit,
    onUrlChanged: (String) -> Unit,
    onTitleChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onLoadingStateChanged: (Boolean) -> Unit,
    onNavigationStateChanged: (canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    onNetworkError: (String?) -> Unit,
    onSessionUpdate: (isLoggedIn: Boolean, username: String, avatarUrl: String, alerts: Int, convs: Int, profile: String) -> Unit,
    onFileChooserRequested: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean,
    onImageLongPressed: (String) -> Unit,
    onWebViewScrolled: (scrollY: Int, oldScrollY: Int) -> Unit,
    onFindMatchCount: (activeMatchOrdinal: Int, numberOfMatches: Int) -> Unit,
    modifier: Modifier = Modifier,
    originalStyle: Boolean = false
) {
    val callbacks by rememberUpdatedState(
        SiteEvents(
            onWebViewReady, onUrlChanged, onTitleChanged, onProgressChanged, onLoadingStateChanged,
            onNavigationStateChanged, onNetworkError, onSessionUpdate, onFileChooserRequested,
            onImageLongPressed, onWebViewScrolled, onFindMatchCount
        )
    )
    val options = SiteOptions(
        enableDarkCss, amoledBlack, adBlockerEnabled && !originalStyle,
        if (originalStyle) 100 else (textScale * 100).toInt().coerceIn(50, 300),
        loadImages || originalStyle, desktopMode, originalStyle
    )
    val site = remember { SiteWindow(initialUrl, options) { callbacks } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, site) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> site.pause()
                Lifecycle.Event.ON_RESUME -> site.resume()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    Column(modifier.fillMaxSize()) {
        site.returnTo?.let { url ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("After signing in or verifying", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { site.returnToPage(url) }) { Text("Return to page") }
                    IconButton(onClick = { site.clearReturn() }) {
                        Icon(Icons.Outlined.Close, "Dismiss")
                    }
                }
            }
        }
        AndroidView(
            factory = site::create,
            modifier = Modifier.fillMaxWidth().weight(1f),
            onRelease = site::release,
            update = {
                it.setColorSchemeColors(refreshAccentColor)
                it.setProgressBackgroundColorSchemeColor(refreshBackgroundColor)
                site.applyOptions(options)
            }
        )
    }

    site.child?.let { child ->
        key(child) {
            Dialog(
                onDismissRequest = { if (child.canGoBack()) child.goBack() else site.closeChild() },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { child.goBack() }, enabled = site.childBack) {
                                Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back in new window")
                            }
                            Text(site.childOrigin, Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            IconButton(onClick = site::closeChild) {
                                Icon(Icons.Outlined.Close, "Close new window")
                            }
                        }
                        AndroidView(factory = { child }, modifier = Modifier.fillMaxSize(),
                            onRelease = site::destroyChild)
                    }
                }
            }
        }
    }
    site.video?.let { content ->
        Dialog(
            onDismissRequest = site::hideVideo,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
        ) {
            val surface = LocalView.current
            DisposableEffect(surface) {
                val window = (surface.parent as? DialogWindowProvider)?.window
                val bars = window?.let { WindowCompat.getInsetsController(it, surface) }
                bars?.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                bars?.hide(WindowInsetsCompat.Type.systemBars())
                onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
            }
            AndroidView(
                factory = { content },
                modifier = Modifier.fillMaxSize().background(Color.Black)
            )
        }
    }
    if (site.resubmit != null) {
        AlertDialog(
            onDismissRequest = { site.resolveForm(false) },
            title = { Text("Send form again?") },
            text = { Text("Reloading could post a duplicate reply or repeat your last action.") },
            confirmButton = { TextButton(onClick = { site.resolveForm(true) }) { Text("Send again") } },
            dismissButton = { TextButton(onClick = { site.resolveForm(false) }) { Text("Cancel") } }
        )
    }
}

private data class PendingForm(val owner: WebView, val cancel: Message, val send: Message)

private data class SiteOptions(
    val dark: Boolean, val black: Boolean, val blockAds: Boolean,
    val zoom: Int, val images: Boolean, val desktop: Boolean, val original: Boolean
) {
    fun script() = HeadFiScripts.page(dark, black, blockAds, original)
}

private class SiteEvents(
    val ready: (WebView) -> Unit,
    val url: (String) -> Unit,
    val title: (String) -> Unit,
    val progress: (Int) -> Unit,
    val loading: (Boolean) -> Unit,
    val navigation: (Boolean, Boolean) -> Unit,
    val error: (String?) -> Unit,
    val status: (Boolean, String, String, Int, Int, String) -> Unit,
    val choose: (ValueCallback<Array<Uri>>, WebChromeClient.FileChooserParams?) -> Boolean,
    val image: (String) -> Unit,
    val scroll: (Int, Int) -> Unit,
    val find: (Int, Int) -> Unit
)

/** Owns the browser for the lifetime of a single Compose site destination. */
private class SiteWindow(
    private val initial: String,
    @Volatile private var options: SiteOptions,
    private val events: () -> SiteEvents
) {
    var child by mutableStateOf<WebView?>(null)
        private set
    var childOrigin by mutableStateOf("")
        private set
    var childBack by mutableStateOf(false)
        private set
    var video by mutableStateOf<View?>(null)
        private set
    var returnTo by mutableStateOf<String?>(null)
        private set
    var resubmit by mutableStateOf<PendingForm?>(null)
        private set

    private val recovery = SessionReturn(initial)
    private var main: WebView? = null
    private var refresh: SwipeRefreshLayout? = null
    private var loading = true
    private var script = options.script()
    private var videoCallback: WebChromeClient.CustomViewCallback? = null
    private var lastAddress: String? = null
    private val bridges = mutableMapOf<WebView, HeadFiJsBridge>()

    fun create(context: Context): SwipeRefreshLayout {
        val layout = SwipeRefreshLayout(context)
        refresh = layout
        val view = newView(context, popup = false)
        main = view
        layout.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        layout.setOnRefreshListener {
            if (loading) layout.isRefreshing = false else view.reload()
        }
        layout.setOnChildScrollUpCallback { _, _ -> view.canScrollVertically(-1) }
        view.setOnScrollChangeListener { _, _, y, _, old -> events().scroll(y, old) }
        view.setFindListener { index, total, _ -> events().find(index, total) }
        view.loadUrl(SiteLinks.internalUrl(initial) ?: SiteLinks.HOME)
        events().ready(view)
        return layout
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun newView(context: Context, popup: Boolean): WebView {
        val view = WebView(context)
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            builtInZoomControls = true
            displayZoomControls = false
            setSupportZoom(true)
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportMultipleWindows(!popup)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = true
            textZoom = options.zoom
            loadsImagesAutomatically = options.images
            userAgentString = desktopAgent(context)
        }
        bridges[view] = HeadFiJsBridge { signedIn, name, avatar, alerts, messages, profile ->
            events().status(signedIn, name, avatar, alerts, messages, profile)
        }.also { it.attach(view) }
        view.setDownloadListener { url, agent, disposition, type, _ ->
            DownloadAndShareHelper.downloadFileOrImage(context, url, agent, disposition, type)
        }
        view.setOnLongClickListener {
            val result = view.hitTestResult
            val url = result.extra
            if (url != null && (result.type == WebView.HitTestResult.IMAGE_TYPE ||
                    result.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) &&
                url.startsWith("https://") && !popup
            ) {
                events().image(url)
                true
            } else false
        }
        view.webViewClient = Pages(popup)
        view.webChromeClient = Chrome(popup)
        return view
    }

    private fun desktopAgent(context: Context) = if (options.desktop) {
        HeadFiUserAgent.DESKTOP
    } else HeadFiUserAgent.mobile(context)

    fun applyOptions(next: SiteOptions) {
        if (options == next) return
        val changeLayout = options.desktop != next.desktop
        options = next
        script = next.script()
        for ((view, bridge) in bridges) {
            view.settings.textZoom = next.zoom
            view.settings.loadsImagesAutomatically = next.images || SiteLinks.isVerification(view.url)
            if (changeLayout) {
                val client = view.webViewClient as? Pages
                client?.savedOffset = view.scrollY
                view.settings.userAgentString = desktopAgent(view.context)
                view.reload()
            } else {
                bridge.apply(view, script)
            }
        }
    }

    fun returnToPage(url: String) {
        clearReturn()
        main?.loadUrl(url)
    }

    fun clearReturn() {
        recovery.dismiss()
        returnTo = null
    }

    private fun address(view: WebView, url: String?, popup: Boolean) {
        if (popup) {
            childOrigin = url?.let { Uri.parse(it).host } ?: "New window"
            childBack = view.canGoBack()
            return
        }
        if (url != null && url != lastAddress && SiteLinks.internalUrl(url) != null) {
            lastAddress = url
            recovery.visit(url)
            returnTo = recovery.destination
            events().url(url)
        }
        events().navigation(view.canGoBack(), view.canGoForward())
    }

    private fun setLoading(value: Boolean) {
        if (!value) refresh?.isRefreshing = false
        loading = value
        events().loading(value)
    }

    private inner class Pages(private val popup: Boolean) : WebViewClient() {
        var savedOffset: Int? = null
        @Volatile private var challenge = false

        override fun shouldInterceptRequest(
            view: WebView, request: WebResourceRequest
        ): WebResourceResponse? {
            // Invoked off the UI thread. Never consult Compose state or block a
            // top-level navigation, even for an unfamiliar link.
            return if (!request.isForMainFrame && !challenge &&
                AdBlockEngine.shouldBlockRequest(request, options.blockAds)
            ) AdBlockEngine.emptyResponse() else null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            val target = SiteLinks.internalUrl(url)
            if (target != null) {
                // Do not refetch ordinary requests. Let WebView retain method,
                // fragment, history, form data, and the site's own redirects.
                if (target == url) return false
                view.loadUrl(target)
                return true
            }
            if (url == "about:blank") return false
            if (request.url.scheme in setOf("http", "https") || request.hasGesture()) {
                DownloadAndShareHelper.openInCustomTab(view.context, url)
            }
            if (popup && !view.canGoBack()) closeChild()
            return true
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            challenge = SiteLinks.isVerification(url)
            view.settings.loadsImagesAutomatically = options.images || challenge
            if (!popup) {
                setLoading(true)
                events().error(null)
            }
            address(view, url, popup)
        }

        override fun onPageCommitVisible(view: WebView, url: String?) {
            bridges[view]?.apply(view, script)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (url != null && view.url != url) return
            if (!popup) setLoading(false)
            address(view, url, popup)
            bridges[view]?.apply(view, script)
            savedOffset?.let { y ->
                savedOffset = null
                view.post { if (view in bridges && view.url == url) view.scrollTo(0, y) }
            }
            CookieManager.getInstance().flush()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            address(view, url, popup)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && !popup) {
                setLoading(false)
                events().error(error.description?.toString() ?: "Unable to reach Head-Fi")
            }
        }

        override fun onFormResubmission(view: WebView, dontResend: Message, resend: Message) {
            resolveForm(false)
            resubmit = PendingForm(view, dontResend, resend)
        }
    }

    private inner class Chrome(private val popup: Boolean) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (!popup) {
                events().progress(newProgress)
                if (newProgress >= 100) setLoading(false)
            }
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (!popup && !title.isNullOrBlank()) events().title(title)
        }

        override fun onShowFileChooser(
            webView: WebView, filePathCallback: ValueCallback<Array<Uri>>, fileChooserParams: FileChooserParams?
        ): Boolean {
            if (!SiteLinks.isSite(webView.url)) return false
            return events().choose(filePathCallback, fileChooserParams)
        }

        override fun onCreateWindow(
            view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
        ): Boolean {
            if (popup || !isUserGesture || child != null) return false
            val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
            // The transport carries the real target, including forms opened to
            // _blank. Hit-test results often refer to the link's thumbnail.
            val window = newView(view.context, popup = true)
            childOrigin = "New window"
            childBack = false
            child = window
            transport.webView = window
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) {
            if (window == child) closeChild()
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (video != null) {
                callback.onCustomViewHidden()
                return
            }
            videoCallback = callback
            video = view
        }

        override fun onHideCustomView() {
            videoCallback = null
            video = null
        }
    }

    fun resolveForm(send: Boolean) {
        val pending = resubmit ?: return
        resubmit = null
        (if (send) pending.send else pending.cancel).sendToTarget()
        if (!send && pending.owner == main) setLoading(false)
    }

    fun hideVideo() {
        val callback = videoCallback
        videoCallback = null
        video = null
        callback?.onCustomViewHidden()
    }

    fun closeChild() {
        val window = child ?: return
        child = null
        // A blocked popup may close before Compose attached its AndroidView.
        if (window.parent == null) main?.post {
            if (window.parent == null && window != child) destroyChild(window)
        }
    }

    fun destroyChild(view: WebView) {
        val bridge = bridges.remove(view) ?: return
        if (resubmit?.owner == view) resolveForm(false)
        bridge.close()
        view.stopLoading()
        view.webChromeClient = null
        view.webViewClient = WebViewClient()
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }

    fun pause() = bridges.keys.forEach { it.onPause() }

    fun resume() = bridges.keys.forEach { it.onResume() }

    fun release(layout: SwipeRefreshLayout) {
        hideVideo()
        child = null
        layout.setOnRefreshListener(null)
        layout.removeAllViews()
        bridges.keys.toList().forEach(::destroyChild)
        main = null
        refresh = null
        CookieManager.getInstance().flush()
    }
}
