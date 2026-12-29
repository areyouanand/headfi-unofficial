package org.headfi.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.headfi.app.data.SessionPreferencesRepository
import org.headfi.app.model.AppPreferences
import org.headfi.app.model.BottomBarItem
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.ForumDraftStore
import org.headfi.app.net.HeadFiHttpClient
import coil.imageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.headfi.app.model.PollInterval
import org.headfi.app.model.SiteLayout
import org.headfi.app.model.TextSize
import org.headfi.app.model.ThemeMode
import org.headfi.app.model.UserSessionState
import org.headfi.app.notifications.HeadFiNotifications
import org.headfi.app.notifications.UnreadPollScheduler

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SessionPreferencesRepository(application.applicationContext)

    private val _preferences = MutableStateFlow(AppPreferences())
    val preferences = _preferences.asStateFlow()
    private val _sessionState = MutableStateFlow(UserSessionState())
    val sessionState = _sessionState.asStateFlow()
    private val _isSessionReady = MutableStateFlow(false)
    val isSessionReady = _isSessionReady.asStateFlow()
    val history = repository.readingHistory.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val content = ContentRepository(application)
    private val _accountEpoch = MutableStateFlow(0)
    val accountEpoch = _accountEpoch.asStateFlow()
    private var signingOut = false

    init {
        viewModelScope.launch {
            repository.restoreCookiesIfNeeded()
            val (savedName, savedAvatar, savedProfile) = repository.savedUserFlow.first()
            val signedIn = repository.hasRememberMeCookie()
            _sessionState.value = UserSessionState(
                hasRememberMeCookie = signedIn,
                username = if (signedIn) savedName else "",
                avatarUrl = if (signedIn) savedAvatar else "",
                profileUrl = if (signedIn) savedProfile else ""
            )
            repository.preferencesFlow.collect {
                _preferences.value = it
                _isSessionReady.value = true
            }
        }
    }

    fun onUrlChanged(url: String) {
        if (!signingOut) viewModelScope.launch { repository.saveLastVisitedUrl(url) }
    }

    fun onReadPost(url: String, title: String) {
        if (!signingOut && preferences.value.rememberLastPage) {
            viewModelScope.launch { repository.rememberPost(url, title) }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { repository.clearReadingHistory() }
    }

    fun onXenForoSessionDetected(
        isLoggedIn: Boolean,
        username: String,
        avatarUrl: String,
        unreadAlerts: Int,
        unreadConversations: Int,
        profileUrl: String
    ) {
        if (signingOut) return
        viewModelScope.launch {
            val previous = sessionState.value
            val changedUser = isLoggedIn && username.isNotBlank() &&
                previous.username.isNotBlank() && previous.username != username
            if ((previous.isSignedIn && !isLoggedIn) || changedUser) {
                repository.forgetIdentity()
                clearPrivateState()
            }
            if (signingOut) return@launch
            if (isLoggedIn) {
                if (!previous.isSignedIn) content.invalidateAll()
                repository.syncAndBackupCookies()
                if (username.isNotBlank()) repository.saveUserIdentity(username, avatarUrl, profileUrl)
            }
            repository.updateLastNotified(unreadAlerts, unreadConversations)
            if (unreadAlerts == 0) HeadFiNotifications.clear(getApplication(), HeadFiNotifications.ID_ALERTS)
            if (unreadConversations == 0) HeadFiNotifications.clear(getApplication(), HeadFiNotifications.ID_CONVERSATIONS)
            if (unreadAlerts + unreadConversations == 0) HeadFiNotifications.clear(getApplication(), HeadFiNotifications.ID_SUMMARY)
            if (signingOut) return@launch
            _sessionState.value = if (isLoggedIn) UserSessionState(
                isLoggedIn = true,
                username = username.ifBlank { previous.username },
                avatarUrl = avatarUrl.ifBlank { if (changedUser) "" else previous.avatarUrl },
                profileUrl = profileUrl.ifBlank { if (changedUser) "" else previous.profileUrl },
                unreadAlerts = unreadAlerts, unreadConversations = unreadConversations,
                hasRememberMeCookie = repository.hasRememberMeCookie()
            ) else UserSessionState()
        }
    }

    fun onAppPausedOrStopped() {
        if (!signingOut && _isSessionReady.value && sessionState.value.isSignedIn) {
            viewModelScope.launch { repository.syncAndBackupCookies() }
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    private suspend fun clearPrivateState() {
        content.invalidateAll()
        val app = getApplication<Application>()
        _sessionState.value = UserSessionState()
        _accountEpoch.value++
        ForumDraftStore.clear(app)
        withContext(Dispatchers.IO) {
            runCatching { HeadFiHttpClient.get(app).cache?.evictAll() }
            runCatching { app.imageLoader.memoryCache?.clear() }
            runCatching { app.imageLoader.diskCache?.clear() }
        }
        with(HeadFiNotifications) {
            listOf(ID_ALERTS, ID_CONVERSATIONS, ID_WATCHED, ID_SUMMARY).forEach { clear(app, it) }
        }
    }

    fun logoutAndClearSession(onComplete: () -> Unit) {
        if (signingOut) return
        signingOut = true
        viewModelScope.launch {
            try {
                repository.clearSessionData()
                repository.setSignInPromptDismissed(false)
                clearPrivateState()
                onComplete()
            } finally {
                signingOut = false
            }
        }
    }

    fun setOriginalStyle(enabled: Boolean) {
        viewModelScope.launch { repository.setOriginalStyle(enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch { repository.setAmoledBlack(enabled) }
    }

    fun setInjectWebDarkTheme(enabled: Boolean) {
        viewModelScope.launch { repository.setInjectWebDarkTheme(enabled) }
    }

    fun setAdBlockerEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAdBlockerEnabled(enabled) }
    }

    fun setRememberLastPage(enabled: Boolean) {
        viewModelScope.launch { repository.setRememberLastPage(enabled) }
    }

    fun setTextSize(size: TextSize) {
        viewModelScope.launch { repository.setTextSize(size) }
    }

    fun setBlockImages(enabled: Boolean) {
        viewModelScope.launch { repository.setBlockImages(enabled) }
    }

    fun setSiteLayout(layout: SiteLayout) {
        viewModelScope.launch { repository.setSiteLayout(layout) }
    }

    fun setMarketGrid(grid: Boolean) {
        viewModelScope.launch { repository.setMarketGrid(grid) }
    }

    fun setNativeReaderEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setNativeReaderEnabled(enabled) }
    }

    fun setBottomBarItems(items: List<BottomBarItem>) {
        viewModelScope.launch { repository.setBottomBarItems(items) }
    }

    fun dismissSignInPrompt() {
        viewModelScope.launch { repository.setSignInPromptDismissed(true) }
    }

    fun checkUnreadNow() {
        UnreadPollScheduler.checkNow(getApplication())
    }

    fun setUnreadNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setUnreadNotificationsEnabled(enabled)
            UnreadPollScheduler.sync(
                context = getApplication(),
                enabled = enabled,
                interval = repository.preferencesFlow.first().pollInterval
            )
        }
    }

    fun setPollInterval(interval: PollInterval) {
        viewModelScope.launch {
            repository.setPollInterval(interval)
            val preferences = repository.preferencesFlow.first()
            if (preferences.unreadNotificationsEnabled) {
                UnreadPollScheduler.sync(
                    context = getApplication(),
                    enabled = true,
                    interval = interval
                )
            }
        }
    }
}
