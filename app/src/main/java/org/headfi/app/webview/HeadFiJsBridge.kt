package org.headfi.app.webview

import android.webkit.WebView
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/**
 * The main frame can report badge changes, never call Java methods directly.
 * Older WebViews still get a snapshot from evaluateJavascript on page finish.
 */
internal class HeadFiJsBridge(
    private val onStatus: (Boolean, String, String, Int, Int, String) -> Unit
) {
    private var previous: Status? = null
    private var closed = false

    fun attach(view: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
        WebViewCompat.addWebMessageListener(
            view, "HeadFiStatus", SiteLinks.origins
        ) { sender, message, _, mainFrame, _ ->
            if (mainFrame && message.type == WebMessageCompat.TYPE_STRING && !closed) {
                read(sender, message.data)
            }
        }
    }

    fun apply(view: WebView, script: String) {
        val url = view.url
        if (closed || !SiteLinks.isSite(url) || SiteLinks.isVerification(url)) return
        view.evaluateJavascript(script) { json ->
            if (!closed && view.url == url) read(view, json)
        }
    }

    fun close() {
        closed = true
    }

    private fun read(view: WebView, json: String?) {
        if (json == null || json.length > 8192 || !SiteLinks.isSite(view.url)) return
        val body = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (!body.has("signedIn")) return
        val status = Status(
            body.optBoolean("signedIn"),
            body.optString("username").trim().take(128),
            body.optString("avatar").takeIf {
                SiteLinks.internalUrl(it) == it && it.startsWith("https://")
            }.orEmpty(),
            body.optInt("alerts").coerceIn(0, 999999),
            body.optInt("messages").coerceIn(0, 999999),
            body.optLong("userId").takeIf { it > 0 }?.let { "${SiteLinks.HOME}members/$it/" }.orEmpty()
        )
        if (status == previous) return
        previous = status
        with(status) { onStatus(signedIn, name, avatar, alerts, messages, profile) }
    }

    private data class Status(
        val signedIn: Boolean,
        val name: String,
        val avatar: String,
        val alerts: Int,
        val messages: Int,
        val profile: String
    )
}
