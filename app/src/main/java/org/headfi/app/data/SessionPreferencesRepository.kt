package org.headfi.app.data

import android.content.Context
import android.webkit.CookieManager
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.headfi.app.model.AppPreferences
import org.headfi.app.model.BottomBarItem
import org.headfi.app.model.PollInterval
import org.headfi.app.model.SiteLayout
import org.headfi.app.model.TextSize
import org.headfi.app.model.ThemeMode
import org.headfi.app.webview.SiteLinks
import org.headfi.app.net.xenforo.XenForoUrls
import org.json.JSONArray
import org.json.JSONObject

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "headfi_prefs")

/**
 * Session secrets live in their own DataStore so they can be excluded from
 * cloud backup and device transfer (see res/xml/backup_rules.xml). Keeping them
 * in the preferences file would upload the user's `xf_user` / `cf_clearance`
 * cookies to Google Drive along with harmless settings.
 */
private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "headfi_session")

class SessionPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AMOLED_BLACK = booleanPreferencesKey("amoled_black")
        val INJECT_WEB_DARK = booleanPreferencesKey("inject_web_dark")
        val AD_BLOCKER = booleanPreferencesKey("ad_blocker")
        val BLOCK_IMAGES = booleanPreferencesKey("block_images")
        val REMEMBER_LAST_PAGE = booleanPreferencesKey("remember_last_page")
        val LAST_VISITED_URL = stringPreferencesKey("last_visited_url")
        val SAVED_USERNAME = stringPreferencesKey("saved_username")
        val PROFILE_URL = stringPreferencesKey("profile_url")
        val SAVED_AVATAR_URL = stringPreferencesKey("saved_avatar_url")
        /** Legacy location of the vault; migrated into [SessionKeys] on first use. */
        val COOKIE_BACKUP_JSON = stringPreferencesKey("cookie_backup_json")
        val UNREAD_NOTIFICATIONS = booleanPreferencesKey("unread_notifications")
        val POLL_INTERVAL = stringPreferencesKey("poll_interval")
        val TEXT_SIZE = stringPreferencesKey("text_size")
        val SITE_LAYOUT = stringPreferencesKey("site_layout")
        val MARKET_GRID = booleanPreferencesKey("market_grid")
        val BOTTOM_BAR_ITEMS = stringPreferencesKey("bottom_bar_items")
        val SIGN_IN_PROMPT_DISMISSED = booleanPreferencesKey("sign_in_prompt_dismissed")
        val ORIGINAL_STYLE = booleanPreferencesKey("original_style")
        val NATIVE_READER = booleanPreferencesKey("native_reader")
        val LAST_NOTIFIED_ALERTS = intPreferencesKey("last_notified_alerts")
        val LAST_NOTIFIED_CONVERSATIONS = intPreferencesKey("last_notified_conversations")
        val LAST_NOTIFIED_WATCHED = stringPreferencesKey("last_notified_watched")
    }

    private object SessionKeys {
        val HISTORY = stringPreferencesKey("reading_progress")
        val COOKIE_BACKUP_JSON = stringPreferencesKey("cookie_backup_json")
    }

    val preferencesFlow: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.SYSTEM)
        AppPreferences(
            themeMode = themeMode,
            amoledBlack = prefs[Keys.AMOLED_BLACK] ?: false,
            injectWebDarkTheme = prefs[Keys.INJECT_WEB_DARK] ?: true,
            adBlockerEnabled = prefs[Keys.AD_BLOCKER] ?: true,
            rememberLastPage = prefs[Keys.REMEMBER_LAST_PAGE] ?: true,
            lastVisitedUrl = prefs[Keys.LAST_VISITED_URL] ?: "https://www.head-fi.org/",
            savedUsername = prefs[Keys.SAVED_USERNAME] ?: "",
            unreadNotificationsEnabled = prefs[Keys.UNREAD_NOTIFICATIONS] ?: false,
            pollInterval = PollInterval.fromName(prefs[Keys.POLL_INTERVAL]),
            textSize = TextSize.fromName(prefs[Keys.TEXT_SIZE]),
            blockImages = prefs[Keys.BLOCK_IMAGES] ?: false,
            siteLayout = SiteLayout.fromName(prefs[Keys.SITE_LAYOUT]),
            marketGrid = prefs[Keys.MARKET_GRID] ?: true,
            bottomBarItems = BottomBarItem.fromNames(prefs[Keys.BOTTOM_BAR_ITEMS]),
            signInPromptDismissed = prefs[Keys.SIGN_IN_PROMPT_DISMISSED] ?: false,
            nativeReaderEnabled = prefs[Keys.NATIVE_READER] ?: true,
            originalStyle = prefs[Keys.ORIGINAL_STYLE] ?: false
        )
    }

    val savedUserFlow: Flow<Triple<String, String, String>> = context.dataStore.data.map { prefs ->
        Triple(
            prefs[Keys.SAVED_USERNAME] ?: "",
            prefs[Keys.SAVED_AVATAR_URL] ?: "",
            prefs[Keys.PROFILE_URL] ?: ""
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAmoledBlack(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AMOLED_BLACK] = enabled }
    }

    suspend fun setInjectWebDarkTheme(enabled: Boolean) {
        context.dataStore.edit { it[Keys.INJECT_WEB_DARK] = enabled }
    }

    suspend fun setAdBlockerEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AD_BLOCKER] = enabled }
    }

    suspend fun setOriginalStyle(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ORIGINAL_STYLE] = enabled }
    }

    suspend fun setRememberLastPage(enabled: Boolean) {
        context.dataStore.edit {
            it[Keys.REMEMBER_LAST_PAGE] = enabled
            if (!enabled) it.remove(Keys.LAST_VISITED_URL)
        }
        if (!enabled) clearReadingHistory()
    }

    private fun history(prefs: Preferences) = runCatching {
        val array = JSONArray(prefs[SessionKeys.HISTORY] ?: "[]")
        (0 until array.length()).map { index ->
            val entry = array.getJSONObject(index)
            RecentThread(entry.getString("url"), entry.getString("title"))
        }.filter { SiteLinks.isSite(it.url) && XenForoUrls.threadId(it.url) != null }
    }.getOrDefault(emptyList())

    val readingHistory = context.sessionDataStore.data.map(::history)

    suspend fun clearReadingHistory() {
        context.sessionDataStore.edit { it.remove(SessionKeys.HISTORY) }
        context.dataStore.edit { it.remove(Keys.LAST_VISITED_URL) }
    }

    suspend fun rememberPost(url: String, title: String) {
        if (context.dataStore.data.first()[Keys.REMEMBER_LAST_PAGE] == false) return
        context.sessionDataStore.edit { prefs ->
            val next = history(prefs).record(RecentThread(url, title.take(256)))
            val json = JSONArray()
            next.forEach { entry ->
                json.put(JSONObject().put("title", entry.title).put("url", entry.url))
            }
            prefs[SessionKeys.HISTORY] = json.toString()
        }
        saveLastVisitedUrl(url)
    }

    suspend fun setUnreadNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.UNREAD_NOTIFICATIONS] = enabled }
    }

    suspend fun setPollInterval(interval: PollInterval) {
        context.dataStore.edit { it[Keys.POLL_INTERVAL] = interval.name }
    }

    suspend fun setTextSize(size: TextSize) {
        context.dataStore.edit { it[Keys.TEXT_SIZE] = size.name }
    }

    suspend fun setBlockImages(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BLOCK_IMAGES] = enabled }
    }

    suspend fun setSiteLayout(layout: SiteLayout) {
        context.dataStore.edit { it[Keys.SITE_LAYOUT] = layout.name }
    }

    suspend fun setMarketGrid(grid: Boolean) {
        context.dataStore.edit { it[Keys.MARKET_GRID] = grid }
    }

    suspend fun setSignInPromptDismissed(dismissed: Boolean) {
        context.dataStore.edit { it[Keys.SIGN_IN_PROMPT_DISMISSED] = dismissed }
    }

    suspend fun setNativeReaderEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NATIVE_READER] = enabled }
    }

    suspend fun setBottomBarItems(items: List<BottomBarItem>) {
        val stored = items
            .distinct()
            .take(BottomBarItem.MAX_SELECTED)
            .joinToString(",") { it.name }
        context.dataStore.edit { it[Keys.BOTTOM_BAR_ITEMS] = stored }
    }

    /**
     * Unread counts the user has already been told about (or already seen in the
     * app). Used by the background poller to only notify about *new* items.
     */
    suspend fun lastNotifiedCounts(): Pair<Int, Int> {
        val prefs = context.dataStore.data.first()
        return (prefs[Keys.LAST_NOTIFIED_ALERTS] ?: 0) to
            (prefs[Keys.LAST_NOTIFIED_CONVERSATIONS] ?: 0)
    }

    suspend fun updateLastNotified(alerts: Int?, conversations: Int?) {
        context.dataStore.edit { prefs ->
            alerts?.let { prefs[Keys.LAST_NOTIFIED_ALERTS] = it.coerceAtLeast(0) }
            conversations?.let {
                prefs[Keys.LAST_NOTIFIED_CONVERSATIONS] = it.coerceAtLeast(0)
            }
        }
    }

    /** Watched-thread URLs that were unread at the last background poll. */
    suspend fun lastNotifiedWatchedUrls(): Set<String> = runCatching {
        val stored = context.dataStore.data.first()[Keys.LAST_NOTIFIED_WATCHED]
            ?: return@runCatching emptySet()
        val array = JSONArray(stored)
        (0 until array.length()).mapNotNull { index ->
            array.optString(index).takeIf { it.isNotBlank() }
        }.toSet()
    }.getOrDefault(emptySet())

    suspend fun updateLastNotifiedWatchedUrls(urls: Set<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_NOTIFIED_WATCHED] = JSONArray(urls.toList()).toString()
        }
    }

    suspend fun saveLastVisitedUrl(url: String) {
        if (url != SiteLinks.HOME && SiteLinks.returnPage(url) == null) return
        context.dataStore.edit {
            if (it[Keys.REMEMBER_LAST_PAGE] != false) it[Keys.LAST_VISITED_URL] = url
        }
    }

    suspend fun saveUserIdentity(username: String, avatarUrl: String, profileUrl: String) {
        context.dataStore.edit {
            it[Keys.SAVED_USERNAME] = username
            if (profileUrl.isNotBlank()) it[Keys.PROFILE_URL] = profileUrl
            if (avatarUrl.isNotBlank()) {
                it[Keys.SAVED_AVATAR_URL] = avatarUrl
            }
        }
    }

    /**
     * Moves a vault written by an older build out of `headfi_prefs` (which is
     * backed up) and into the non-backed-up session store. Safe to call often.
     */
    private suspend fun migrateLegacyCookieVault() {
        runCatching {
            val legacy = context.dataStore.data.first()[Keys.COOKIE_BACKUP_JSON] ?: return
            context.sessionDataStore.edit { prefs ->
                if (prefs[SessionKeys.COOKIE_BACKUP_JSON].isNullOrBlank()) {
                    prefs[SessionKeys.COOKIE_BACKUP_JSON] = legacy
                }
            }
            context.dataStore.edit { it.remove(Keys.COOKIE_BACKUP_JSON) }
        }
    }

    /**
     * Flushes Android WebView's CookieManager to SQLite disk and backs up critical
     * Head-Fi XenForo authentication cookies (`xf_user`, `xf_tfa_trust`)
     * to DataStore with persistent expiration so login survives app restarts and device reboots.
     */
    suspend fun syncAndBackupCookies() = withContext(Dispatchers.IO) {
        runCatching {
            migrateLegacyCookieVault()
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.flush()

            val urls = listOf("https://www.head-fi.org", "https://head-fi.org")
            val backupArray = JSONArray()
            var hasXfUser = false

            for (domainUrl in urls) {
                val rawCookieHeader = cookieManager.getCookie(domainUrl) ?: continue
                val pairs = rawCookieHeader.split(";")
                for (pair in pairs) {
                    val trimmed = pair.trim()
                    val eqIdx = trimmed.indexOf('=')
                    if (eqIdx <= 0) continue
                    val name = trimmed.substring(0, eqIdx).trim()
                    val value = trimmed.substring(eqIdx + 1).trim()

                    if (name == "xf_user" || name == "xf_tfa_trust") {
                        if (name == "xf_user" && value.isNotBlank()) {
                            hasXfUser = true
                        }
                        val obj = JSONObject().apply {
                            put("url", domainUrl)
                            put("name", name)
                            put("value", value)
                        }
                        backupArray.put(obj)
                    }
                }
            }

            context.sessionDataStore.edit { prefs ->
                if (hasXfUser && backupArray.length() > 0) {
                    prefs[SessionKeys.COOKIE_BACKUP_JSON] = backupArray.toString()
                } else prefs.remove(SessionKeys.COOKIE_BACKUP_JSON)
            }
        }
    }

    /**
     * Restores backed-up Head-Fi XenForo authentication cookies into CookieManager on cold boot
     * if the WebView cookie store was cleared or lost session cookies across a reboot.
     */
    suspend fun restoreCookiesIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)

            val currentCookies = cookieManager.getCookie("https://www.head-fi.org").orEmpty()
            if (currentCookies.contains("xf_user=")) {
                migrateLegacyCookieVault()
                cookieManager.flush()
                return@withContext true
            }

            migrateLegacyCookieVault()
            val prefs = context.sessionDataStore.data.first()
            val backupJson = prefs[SessionKeys.COOKIE_BACKUP_JSON] ?: return@withContext false
            val array = JSONArray(backupJson)
            if (array.length() == 0) return@withContext false

            // 1 year max-age for persistent login across reboots
            val persistentAttributes = "; Domain=.head-fi.org; Path=/; Max-Age=31536000; Secure; SameSite=Lax"
            var restoredAny = false

            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val url = item.optString("url", "https://www.head-fi.org")
                val name = item.optString("name")
                val value = item.optString("value")
                if ((name == "xf_user" || name == "xf_tfa_trust") && value.isNotBlank() && SiteLinks.isSite(url)) {
                    cookieManager.setCookie(url, "$name=$value$persistentAttributes; HttpOnly")
                    restoredAny = true
                }
            }

            if (restoredAny) {
                cookieManager.flush()
            }
            restoredAny
        }.getOrDefault(false)
    }

    /**
     * Rebuilds a `Cookie:` header for authenticated requests made outside the
     * WebView (e.g. the background unread poller).
     *
     * Prefers the live WebView cookie store; falls back to the DataStore vault so
     * polling still works after the OS has trimmed the cookie database.
     */
    suspend fun cookieHeader(): String? = withContext(Dispatchers.IO) {
        runCatching {
            migrateLegacyCookieVault()
            CookieManager.getInstance().getCookie("https://www.head-fi.org")
                ?.takeIf { it.contains("xf_user=") }
                ?.let { return@runCatching it }

            val prefs = context.sessionDataStore.data.first()
            val backupJson = prefs[SessionKeys.COOKIE_BACKUP_JSON] ?: return@runCatching null
            val array = JSONArray(backupJson)

            val names = LinkedHashSet<String>()
            val values = LinkedHashMap<String, String>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val name = item.optString("name")
                val value = item.optString("value")
                if (name.isNotBlank() && value.isNotBlank() && names.add(name)) {
                    values[name] = value
                }
            }
            if (values.isEmpty() || !values.keys.any { it == "xf_user" }) {
                null
            } else {
                values.entries.joinToString("; ") { "${it.key}=${it.value}" }
            }
        }.getOrNull()
    }

    /** True when a persistent (`xf_user`) session has been backed up. */
    suspend fun hasStoredSession(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            migrateLegacyCookieVault()
            if (CookieManager.getInstance()
                    .getCookie("https://www.head-fi.org")
                    ?.contains("xf_user=") == true
            ) {
                return@runCatching true
            }
            migrateLegacyCookieVault()
            val prefs = context.sessionDataStore.data.first()
            prefs[SessionKeys.COOKIE_BACKUP_JSON]?.contains("\"xf_user\"") == true
        }.getOrDefault(false)
    }

    /** Cookie names held in the session vault, for the Session health screen. */
    suspend fun cookieNames(): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            migrateLegacyCookieVault()
            val json = context.sessionDataStore.data.first()[SessionKeys.COOKIE_BACKUP_JSON]
                ?: return@runCatching emptyList()
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                array.getJSONObject(index)
                    .optString("name")
                    .takeIf { it.isNotBlank() }
            }.distinct()
        }.getOrDefault(emptyList())
    }

    /**
     * Explicitly clears all cookies and saved session backup when the user chooses to log out.
     */
    suspend fun forgetIdentity() {
        context.sessionDataStore.edit { it.clear() }
        context.dataStore.edit {
            it.remove(Keys.COOKIE_BACKUP_JSON)
            it.remove(Keys.LAST_VISITED_URL)
            it.remove(Keys.SAVED_USERNAME)
            it.remove(Keys.PROFILE_URL)
            it.remove(Keys.SAVED_AVATAR_URL)
            it.remove(Keys.LAST_NOTIFIED_WATCHED)
            it.remove(Keys.LAST_NOTIFIED_ALERTS)
            it.remove(Keys.LAST_NOTIFIED_CONVERSATIONS)
        }
    }

    suspend fun clearSessionData() = withContext(Dispatchers.IO) {
        runCatching {
            val cookieManager = CookieManager.getInstance()
            withContext(Dispatchers.Main) {
                kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                    cookieManager.removeAllCookies { continuation.resumeWith(Result.success(Unit)) }
                }
                android.webkit.WebStorage.getInstance().deleteAllData()
            }
            cookieManager.flush()
            forgetIdentity()
        }
    }

    fun hasRememberMeCookie(): Boolean {
        return runCatching {
            val cookies = CookieManager.getInstance().getCookie("https://www.head-fi.org").orEmpty()
            cookies.contains("xf_user=")
        }.getOrDefault(false)
    }
}
