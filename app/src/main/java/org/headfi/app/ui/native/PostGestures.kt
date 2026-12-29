package org.headfi.app.ui.native

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun rightwardPostSwipe(dx: Float, dy: Float) = dx > 1.5f * abs(dy)

/** Count a burst of taps as at most one like, even before the request starts. */
internal class PostTaps(private val intervalMs: LongRange, private val radius: Float) {
    private var previousUp: Long? = null
    private var previousPoint = Offset.Zero
    private var lastLike: Long? = null

    fun cancel() { previousUp = null }

    fun released(down: Long, up: Long, point: Offset): Boolean {
        val first = previousUp
        previousUp = null
        if (lastLike?.let { down - it <= intervalMs.last } == true) return false
        if (first != null && down - first in intervalMs && (previousPoint - point).getDistance() <= radius) {
            lastLike = up
            return true
        }
        previousUp = up
        previousPoint = point
        return false
    }
}

/** Only the body gets shortcuts. The header and footer keep their own touch targets. */
@Composable
internal fun PostGestureBody(
    permalink: String, onLongPress: () -> Unit, onQuote: (() -> Unit)?, onLike: (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit
) {
    val view = LocalView.current
    val quote by rememberUpdatedState(onQuote)
    val like by rememberUpdatedState(onLike)
    val actions by rememberUpdatedState(onLongPress)
    val density = LocalDensity.current
    val threshold = with(density) { 56.dp.toPx() }
    var drag by remember(permalink) { mutableFloatStateOf(0f) }
    var startY by remember(permalink) { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(
        drag, if (drag > 0f) snap() else tween(160, easing = LinearOutSlowInEasing),
        label = "Return post after swipe"
    )
    Box(Modifier.fillMaxWidth().pointerInput(permalink, threshold, onLike != null, onQuote != null) {
        detectPostGestures(
            onLike = if (like == null) null else { { like?.invoke() } },
            onLongPress = { actions() }, canQuote = quote != null, threshold = threshold,
            onDrag = { x, y -> drag = x; startY = y },
            onQuote = {
                quote?.let {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    it()
                }
            }
        )
    }) {
        if (offset > 0f) {
            val colors = MaterialTheme.colorScheme
            // Keep the cue close to the finger even on posts taller than the screen.
            Box(Modifier.matchParentSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
                Icon(Icons.Outlined.FormatQuote, null, Modifier.absoluteOffset(x = 10.dp).size(34.dp)
                    .graphicsLayer {
                        val progress = (offset / threshold).coerceIn(0f, 1f)
                        alpha = progress
                        scaleX = .75f + .25f * progress
                        scaleY = scaleX
                        translationY = (startY - size.height / 2).coerceAtLeast(0f)
                    }.background(colors.primary, CircleShape).padding(7.dp), tint = colors.onPrimary)
            }
        }
        Column(
            Modifier.fillMaxWidth().absoluteOffset { IntOffset(offset.roundToInt(), 0) }
                .padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp), content = content
        )
    }
}

// One recognizer keeps a swipe, long press and double tap mutually exclusive.
private suspend fun PointerInputScope.detectPostGestures(
    onLike: (() -> Unit)?, onLongPress: () -> Unit, canQuote: Boolean,
    threshold: Float, onDrag: (Float, Float) -> Unit, onQuote: () -> Unit
) {
    val edge = 24.dp.toPx()
    val slop = viewConfiguration.touchSlop
    val taps = PostTaps(viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis, 24.dp.toPx())
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        // Links, images and buttons that handled the down own the whole gesture.
        if (down.isConsumed || currentEvent.changes.size != 1) {
            taps.cancel()
            return@awaitEachGesture
        }
        val swipe = canQuote && down.position.x in edge..(size.width - edge)
        var start: PointerInputChange? = null
        var tap: PointerInputChange? = null
        val completed = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.isConsumed || change.id != down.id) break
                val delta = change.position - down.position
                if (delta.getDistance() > slop) {
                    if (swipe && change.pressed && rightwardPostSwipe(delta.x, delta.y)) {
                        change.consume()
                        start = change
                    }
                    break
                }
                if (!change.pressed) {
                    tap = change
                    break
                }
            }
            true
        }
        val up = tap
        if (up != null && onLike != null) {
            if (taps.released(down.uptimeMillis, up.uptimeMillis, up.position)) {
                up.consume()
                onLike()
            }
            return@awaitEachGesture
        }
        taps.cancel()
        if (completed == null) {
            onLongPress()
            return@awaitEachGesture
        }
        val initial = start ?: return@awaitEachGesture
        val cueY = down.position.y.coerceAtMost(size.height - 17.dp.toPx())
        try {
            onDrag((initial.position.x - down.position.x).coerceIn(0f, threshold), cueY)
            while (true) {
                val change = awaitPointerEvent().changes.singleOrNull() ?: break
                if (change.isConsumed || change.id != down.id) break
                val delta = change.position - down.position
                change.consume()
                if (!change.pressed) {
                    if (delta.x >= threshold && rightwardPostSwipe(delta.x, delta.y)) onQuote()
                    break
                }
                onDrag(delta.x.coerceIn(0f, threshold), cueY)
            }
        } finally {
            onDrag(0f, cueY)
        }
    }
}
