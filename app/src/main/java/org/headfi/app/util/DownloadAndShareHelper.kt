package org.headfi.app.util

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.webkit.URLUtil
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.headfi.app.net.HeadFiHttpClient
import org.headfi.app.net.HeadFiUserAgent
import org.headfi.app.webview.SiteLinks
import java.io.InputStream
import java.util.UUID

object DownloadAndShareHelper {
    private val transfers by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }

    private val imageTypes = mapOf(
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
        "webp" to "image/webp", "gif" to "image/gif", "avif" to "image/avif",
        "heic" to "image/heic", "heif" to "image/heif", "bmp" to "image/bmp"
    )

    /** Head-Fi attachment URLs can end with either photo.webp or photo-webp.12345/. */
    internal fun imageType(url: String): String? {
        val leaf = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotEmpty() } ?: return null
        val name = if (leaf.substringAfterLast('.').toLongOrNull() != null) leaf.substringBeforeLast('.') else leaf
        return imageTypes[name.substringAfterLast('.').substringAfterLast('-').lowercase()]
    }

    internal fun typedName(name: String, type: String): String {
        val safe = safeName(name)
        val extension = imageTypes.entries.firstOrNull { it.value == type }?.key ?: return safe
        if (imageTypes[safe.substringAfterLast('.').lowercase()] == type) return safe
        return safe.substringBeforeLast('.').take(159 - extension.length) + "." + extension
    }

    fun downloadFileOrImage(
        context: Context,
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null
    ) {
        val address = url.toHttpUrlOrNull()
        if (address == null || !address.isHttps || address.username.isNotEmpty() ||
            address.password.isNotEmpty()
        ) {
            context.notice("Unable to save this link. Try opening the page in a browser.")
            return
        }
        val app = context.applicationContext
        val agent = userAgent?.takeIf { it.isNotBlank() } ?: HeadFiUserAgent.mobile(app)
        val type = mimeType?.substringBefore(';')?.trim()?.lowercase()?.takeIf { '/' in it && it != "application/octet-stream" }
            ?: imageType(url) ?: "application/octet-stream"
        val name = typedName(URLUtil.guessFileName(url, contentDisposition, type), type)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startTransfer(app, url, agent, type, name, null)
        } else {
            // Android 8–9: let the user choose the target, without broad storage permission.
            val activity = context.findActivity()
            if (activity == null) {
                context.notice("Open this page to choose a download location.")
                return
            }
            lateinit var launcher: ActivityResultLauncher<String>
            launcher = activity.activityResultRegistry.register(
                "save-headfi-" + UUID.randomUUID(),
                ActivityResultContracts.CreateDocument(type)
            ) { target ->
                launcher.unregister()
                if (target != null) startTransfer(app, url, agent, type, name, target)
            }
            runCatching { launcher.launch(name) }.onFailure {
                launcher.unregister()
                context.notice("No file picker is available.")
            }
        }
    }

    private fun startTransfer(
        app: Context, url: String, agent: String, type: String, name: String, target: Uri?
    ) {
        app.notice("Saving $name…")
        transfers.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // The cookie jar evaluates each redirect separately. Never attach a
                    // raw session header to a system download that could change hosts.
                    val client = HeadFiHttpClient.get(app).newBuilder()
                        .cache(null)
                        .followSslRedirects(false)
                        .apply {
                            if (SiteLinks.internalUrl(url) == null) cookieJar(CookieJar.NO_COOKIES)
                        }
                        .build()
                    val request = Request.Builder().url(url).header("User-Agent", agent).build()
                    client.newCall(request).execute().use { response ->
                        check(response.isSuccessful)
                        check(!SiteLinks.needsSession(response.request.url.toString()))
                        val body = checkNotNull(response.body)
                        val actual = (response.header("Content-Type") ?: body.contentType()?.toString())
                            ?.substringBefore(';')?.trim()?.lowercase()?.takeIf { '/' in it && it != "application/octet-stream" }
                            ?: type
                        check(actual != "text/html" || type == "text/html")
                        if (target != null) {
                            app.copyTo(target, body.byteStream())
                            name
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val file = typedName(
                                URLUtil.guessFileName(
                                    url, response.header("Content-Disposition") ?: "attachment; filename=\"$name\"",
                                    actual
                                ), actual
                            )
                            app.saveToDownloads(file, actual, body.byteStream())
                            file
                        } else error("No file selected")
                    }
                }
            }
            app.notice(result.fold({ "Saved $it" }, { "Unable to save $name. Check your connection and sign-in." }))
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun Context.saveToDownloads(file: String, mime: String, input: InputStream) {
        val record = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = checkNotNull(
            contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, record)
        )
        try {
            copyTo(uri, input)
            val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
            check(contentResolver.update(uri, done, null, null) > 0)
        } catch (failure: Exception) {
            contentResolver.delete(uri, null, null)
            throw failure
        }
    }

    private fun Context.copyTo(target: Uri, input: InputStream) {
        checkNotNull(contentResolver.openOutputStream(target)).use { output ->
            input.copyTo(output)
        }
    }

    internal fun safeName(name: String): String = name
        .substringAfterLast('/')
        .substringAfterLast('\\')
        .filterNot { it.isISOControl() || it in "\u202a\u202b\u202c\u202d\u202e\"" }
        .trim { it == '.' || it.isWhitespace() }
        .take(160)
        .ifBlank { "Head-Fi download" }

    fun sharePage(context: Context, title: String, url: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, "$title\n$url")
        }
        runCatching { context.startActivity(Intent.createChooser(shareIntent, "Share page")) }
            .onFailure { context.notice("No sharing app is available.") }
    }

    fun openInCustomTab(context: Context, url: String) {
        val uri = Uri.parse(url)
        runCatching {
            when (uri.scheme?.lowercase()) {
                "https", "http" -> {
                    val parsed = checkNotNull(url.toHttpUrlOrNull())
                    check(parsed.username.isEmpty() && parsed.password.isEmpty())
                    CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, uri)
                }
                "mailto", "sms", "smsto" -> context.startActivity(Intent(Intent.ACTION_SENDTO, uri))
                "tel" -> context.startActivity(Intent(Intent.ACTION_DIAL, uri))
                "geo" -> context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                else -> context.notice("This link cannot be opened.")
            }
        }.onFailure { context.notice("No app is available for this link.") }
    }

    private tailrec fun Context.findActivity(): ComponentActivity? = when (this) {
        is ComponentActivity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private fun Context.notice(message: String) =
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
}
