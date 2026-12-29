package org.headfi.app.ui.native

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.ContentResult
import org.headfi.app.model.HeadFiSection
import org.headfi.app.model.QuickDestination
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.SiteTransport
import org.headfi.app.net.xenforo.ThreadListPage
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.components.LocalDockInset
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.webview.SiteLinks

/** All navigation and network actions in a native feature are scoped to its current entry. */
internal class FeatureScope(
    val url: String,
    val session: UserSessionState,
    val prefill: Map<String, String>,
    val loadImages: Boolean,
    val textScale: Float,
    val refreshToken: Int,
    val transport: SiteTransport,
    private val repository: ContentRepository,
    private val navigator: NativeNavigator,
    private val showSite: (String) -> Unit,
    private val showExternal: (String) -> Unit,
    private val reload: () -> Unit,
    private val login: () -> Unit
) {
    val canGoBack get() = navigator.canGoBack
    val listState: LazyListState get() = navigator.listState(url)
    fun back() { navigator.back() }
    fun refresh() = reload()

    fun website(url: String) = showSite(url)

    fun open(url: String) {
        val link = SiteLinks.internalUrl(url)
        if (link == null) showExternal(url)
        else if (link == this.url) refresh()
        else if (!navigator.openUrl(link)) showSite(link)
    }

    fun form(url: String, prefill: Map<String, String> = emptyMap()) {
        if (!SiteLinks.isSite(url)) return
        navigator.open(NativeDestination.Form(url, prefill))
    }

    fun market(url: String) {
        if (!SiteLinks.isSite(url)) return
        if (url == this.url) refresh() else navigator.open(NativeDestination.Market(url))
    }

    fun complete(redirect: String?) {
        val next = redirect?.takeIf { SiteLinks.isSite(it) && it != url }
        val destination = next?.let(::nativeDestinationFor)
        val fallback = if (navigator.canGoBack) null else when (url.toHttpUrlOrNull()?.pathSegments?.first()) {
            "conversations", "direct-messages", "conversation-messages" ->
                NativeDestination.Messages(QuickDestination.CONVERSATIONS.url)
            "classifieds" -> NativeDestination.Market(HeadFiSection.CLASSIFIEDS.url)
            else -> NativeDestination.Home()
        }
        navigator.completeForm(destination ?: fallback)
        reload()
        if (next != null && destination == null) showSite(next)
    }

    @Composable
    fun activeMembers(): Loadable<ThreadListPage> =
        rememberContent(HeadFiSection.WHATS_NEW.url, refreshToken) { repository.threadList(HeadFiSection.WHATS_NEW.url) }

    @Composable
    fun <T : Any> load(parse: (String, String) -> T): Loadable<T> =
        rememberContent(url, refreshToken) {
            val response = repository.livePage(url, parse)
            if (response is ContentResult.NeedsVerification && SiteLinks.needsSession(response.url) &&
                !SiteLinks.isVerification(response.url)) login()
            response
        }
}

@Composable
internal fun FeatureHost(
    destination: NativeDestination, navigator: NativeNavigator, repository: ContentRepository,
    session: UserSessionState, loadImages: Boolean, textScale: Float, refreshToken: Int,
    onOpenWeb: (String) -> Unit, onOpenExternal: (String) -> Unit, onRefresh: () -> Unit
) {
    val context = LocalContext.current
    val transport = remember { SiteTransport(context.applicationContext) }
    val url = destination.url
    val path = url.toHttpUrlOrNull()?.pathSegments.orEmpty()
    val messages = path.firstOrNull() in setOf("conversations", "conversation-messages", "direct-messages")
    val guest = !session.isSignedIn
    val protected = messages || (destination is NativeDestination.Form &&
        path.lastOrNull { it.isNotEmpty() } !in setOf("filters", "search"))
    var loginRequired by remember(destination, refreshToken, guest) { mutableStateOf(false) }
    val prefill = remember(destination) {
        buildMap {
            if (messages && destination is NativeDestination.Form) {
                val uri = url.toHttpUrlOrNull()
                uri?.queryParameter("to")?.let {
                    put("recipients", it)
                    put("to", it)
                }
                uri?.queryParameter("title")?.let { put("title", it) }
            }
            if (destination is NativeDestination.Form) putAll(destination.prefill)
        }
    }
    val page = FeatureScope(
        url, session, prefill, loadImages, textScale, refreshToken, transport, repository,
        navigator, onOpenWeb, onOpenExternal, onRefresh, { loginRequired = true }
    )
    key(destination) {
        when {
            guest && protected || loginRequired -> SignInGate(page, messages, loginRequired)
            destination is NativeDestination.Market -> MarketScreen(page)
            destination is NativeDestination.Member -> MemberScreen(page)
            destination is NativeDestination.Messages -> MessageScreen(page)
            destination is NativeDestination.Form -> SiteFormScreen(page)
        }
    }
}

@Composable
private fun SignInGate(page: FeatureScope, messages: Boolean, expired: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp + LocalDockInset.current)) {
        NativeHeader(if (messages) "Messages" else "Member access",
            onBack = if (page.canGoBack) page::back else null, onRefresh = page::refresh,
            onOpenBrowser = { page.website(page.url) })
        GlassPanel(Modifier.fillMaxWidth().padding(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(shape = CircleShape, color = colors.primaryContainer) {
                    Icon(if (messages) Icons.Outlined.MailOutline else Icons.Outlined.PersonOutline,
                        null, Modifier.padding(22.dp).size(36.dp))
                }
                Text(if (expired) "Sign in again" else if (messages) "Your private inbox" else "Sign in to continue",
                    style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(if (messages) "Sign in with your Head-Fi account to read conversations, send messages and share photos."
                    else "Use your Head-Fi account to access this action.",
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center)
                Button(onClick = { page.website("${XenForoUrls.BASE}/login/") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Sign in to Head-Fi")
                }
                TextButton(onClick = { page.website("${XenForoUrls.BASE}/register/") }) { Text("Create an account") }
            }
        }
    }
}
