package org.headfi.app.ui.native

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import org.headfi.app.data.RecentThread
import org.headfi.app.data.ContentRepository
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.xenforo.ThreadSummary
import org.headfi.app.net.xenforo.XenForoUrls

/**
 * Dispatches the native navigation stack to the matching screen.
 *
 * Links enter typed native destinations first. The website remains available
 * for sign-in, verification and pages without a compatible native renderer.
 */
@Composable
fun NativeContentHost(
    navigator: NativeNavigator,
    repository: ContentRepository,
    refreshToken: Int,
    textScale: Float,
    loadImages: Boolean,
    session: UserSessionState,
    onRefresh: () -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenExternal: (String) -> Unit,
    history: List<RecentThread>,
    onClearHistory: () -> Unit,
    onReadPost: (String, String) -> Unit,
    onResolvedUrl: (String) -> Unit,
    canCheckUpdates: Boolean
) {
    val canGoBack = navigator.canGoBack
    val onBack: () -> Unit = { navigator.back() }

    val listStateFor: (String) -> LazyListState = navigator::listState

    val openDestination: (NativeDestination) -> Unit = { navigator.open(it) }
    val openUrl: (String) -> Unit = { url ->
        if (!navigator.openUrl(url)) onOpenWeb(url)
    }
    val openThread: (ThreadSummary) -> Unit = { thread ->
        val target = thread.readingTarget(history)
        if (nativeDestinationFor(target) is NativeDestination.Thread) {
            val starter = thread.authorProfileUrl.takeIf { thread.snippet == null }
            navigator.open(NativeDestination.Thread(target, thread.title, starter))
        } else onOpenWeb(target)
    }

    when (val destination = navigator.current) {
        is NativeDestination.ForumReply -> {
            val fallback = when (WritingMode.forUrl(destination.url)) {
                WritingMode.REPLY -> XenForoUrls.threadRoot(destination.url)?.let { NativeDestination.Thread(it, destination.title) }
                WritingMode.EDIT -> XenForoUrls.postId(destination.url)?.let { NativeDestination.Thread(XenForoUrls.postUrl(it)) }
                WritingMode.THREAD -> NativeDestination.ThreadList(destination.url.substringBefore("/post-thread") + "/")
            }
            val leave = {
                navigator.completeForm(if (navigator.canGoBack) null else fallback)
            }
            ForumReplyScreen(
                destination, repository, session, loadImages, onCancel = leave,
                onWebsite = { url -> leave(); onOpenWeb(url) },
                onPosted = { url ->
                    repository.invalidateAll()
                    val target = url?.let(::nativeDestinationFor) as? NativeDestination.Thread
                    navigator.completeForm(target ?: fallback)
                    onRefresh()
                }
            )
        }
        is NativeDestination.Market,
        is NativeDestination.Messages, is NativeDestination.Form -> FeatureHost(
            destination, navigator, repository, session, loadImages, textScale,
            refreshToken, onOpenWeb, onOpenExternal, onRefresh
        )

        is NativeDestination.Home -> HomeScreen(
            repository = repository,
            refreshToken = refreshToken,
            session = session,
            listState = listStateFor(destination.url),
            onRefresh = onRefresh,
            history = history,
            loadImages = loadImages,
            onClearHistory = onClearHistory,
            onOpenWeb = onOpenWeb,
            onOpenUrl = openUrl,
            onOpenThread = openThread
        )

        is NativeDestination.Forums -> ForumsScreen(
            repository = repository,
            refreshToken = refreshToken,
            canGoBack = canGoBack,
            listState = listStateFor(destination.url),
            onBack = onBack,
            onRefresh = onRefresh,
            onOpenWeb = onOpenWeb,
            onOpenForum = { forum ->
                openDestination(NativeDestination.ThreadList(forum.url, forum.title))
            }
        )

        is NativeDestination.ThreadList -> ThreadListScreen(
            destination = destination,
            loadImages = loadImages,
            repository = repository,
            refreshToken = refreshToken,
            canGoBack = canGoBack,
            listState = listStateFor(destination.url),
            onBack = onBack,
            onRefresh = onRefresh,
            onOpenWeb = onOpenWeb,
            onOpenDestination = openDestination,
            onOpenThread = openThread,
            onOpenProfile = openUrl
        )

        is NativeDestination.Thread, is NativeDestination.Member -> {
            val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    val sign = if (initialState is NativeDestination.Member && targetState is NativeDestination.Thread)
                        -direction else direction
                    val enter = fadeIn(tween(180)) +
                        slideInHorizontally(tween(240, easing = LinearOutSlowInEasing)) { sign * it / 9 }
                    val exit = fadeOut(tween(125)) +
                        slideOutHorizontally(tween(150, easing = FastOutLinearInEasing)) { -sign * it / 24 }
                    enter togetherWith exit
                },
                label = "Reader navigation"
            ) { entry ->
                if (entry is NativeDestination.Thread) {
                    ThreadScreen(
                        destination = entry, repository = repository, refreshToken = refreshToken,
                        canGoBack = canGoBack, textScale = textScale, loadImages = loadImages,
                        listState = listStateFor(entry.url), onBack = onBack, onRefresh = onRefresh,
                        onOpenWeb = onOpenWeb, onOpenDestination = openDestination, onOpenExternal = onOpenExternal,
                        history = history, canCheckUpdates = canCheckUpdates && entry == destination,
                        onReadPost = { url, title -> if (entry == navigator.current) onReadPost(url, title) },
                        onResolvedUrl = { if (entry == navigator.current) onResolvedUrl(it) }
                    )
                } else {
                    FeatureHost(
                        entry, navigator, repository, session, loadImages, textScale,
                        refreshToken, onOpenWeb, onOpenExternal, onRefresh
                    )
                }
            }
        }

        is NativeDestination.Alerts -> AlertsScreen(
            destination = destination,
            repository = repository,
            refreshToken = refreshToken,
            canGoBack = canGoBack,
            listState = listStateFor(destination.url),
            onBack = onBack,
            onRefresh = onRefresh,
            onOpenWeb = onOpenWeb,
            onOpenUrl = openUrl
        )
    }
}
