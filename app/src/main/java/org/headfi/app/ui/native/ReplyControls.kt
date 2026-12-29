package org.headfi.app.ui.native

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.headfi.app.net.xenforo.PageNav
import org.headfi.app.net.xenforo.SiteField
import org.headfi.app.net.xenforo.SiteForm
import kotlin.math.abs

/** Only the live editor owns a draft. Never persist private text in saved state. */
internal class ReplyDraft {
    var pendingQuote by mutableStateOf<String?>(null)
    var hasContent by mutableStateOf(false)
    val needsConfirmation get() = hasContent || pendingQuote != null
}

internal val SiteField.isReplyBody: Boolean
    get() = !hidden && !readOnly && (name == "message" || name == "message_html")

internal fun SiteForm.protectReply(values: List<List<String>>, files: Boolean, pending: Boolean) =
    pending || files || fields.indices.any { i ->
        fields[i].isReplyBody && values[i].any { it.isNotBlank() }
    }

// The fragment is local to the reader and doesn't change the server's page URL.
internal fun PageNav.latestPageUrl(): String? =
    (if (hasLast) lastUrl else nextUrl)?.substringBefore('#')?.plus("#latest")

// Ignore pagination controls below the last bubble. A partly visible message
// still has content below the fold even if it's the last item on the page.
internal fun moreMessagesBelow(last: Int, tail: Int, bottom: Int, viewportEnd: Int) =
    tail < last || tail == last && bottom > viewportEnd

@Composable
internal fun QuoteSwipe(
    quote: String?, onQuote: (String) -> Unit, modifier: Modifier, contentAlignment: Alignment,
    content: @Composable () -> Unit
) {
    if (quote == null) {
        Box(modifier, contentAlignment = contentAlignment) { content() }
        return
    }
    val commit by rememberUpdatedState(onQuote)
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    var distance by remember(quote) { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(
        distance, if (distance > 0f) snap() else tween(160, easing = LinearOutSlowInEasing),
        label = "Return quoted message"
    )
    Box(modifier.pointerInput(quote, threshold) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            // Keep the system's back gesture clear, even on gesture-navigation phones.
            val edge = 24.dp.toPx()
            if (down.position.x < edge || down.position.x > size.width - edge) return@awaitEachGesture
            val start = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                val delta = change.position - down.position
                // Give vertical scrolling and text selection first refusal.
                if (over > 0 && delta.x > 1.5f * abs(delta.y)) change.consume()
            } ?: return@awaitEachGesture
            try {
                distance = (start.position.x - down.position.x).coerceIn(0f, threshold)
                val released = horizontalDrag(start.id) { change ->
                    distance = (change.position.x - down.position.x).coerceIn(0f, threshold)
                    change.consume()
                }
                if (released && distance >= threshold) commit(quote)
            } finally {
                distance = 0f
            }
        }
    }) {
        val colors = MaterialTheme.colorScheme
        Icon(
            Icons.Outlined.FormatQuote, null,
            Modifier.align(Alignment.CenterStart).graphicsLayer {
                val progress = (offset / threshold).coerceIn(0f, 1f)
                alpha = progress
                scaleX = .72f + .28f * progress
                scaleY = scaleX
            }.size(40.dp).background(colors.primary, CircleShape).padding(9.dp), tint = colors.onPrimary
        )
        Box(Modifier.fillMaxWidth().graphicsLayer { translationX = offset }, contentAlignment = contentAlignment) {
            content()
        }
    }
}
