package org.headfi.app.ui.native

import android.animation.ValueAnimator
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.headfi.app.ui.theme.GlassPanel

private enum class Placeholder(val rows: Int) {
    FEED(3), LIST(4), PROFILE(3), GRID(2), LISTING(3), FORM(1)
}

@Composable
fun LoadingState(label: String, modifier: Modifier = Modifier, requestedUrl: String? = null) {
    // Cached pages normally arrive before this delay. Don't flash or announce a loader for them.
    var visible by remember(requestedUrl, label) { mutableStateOf(false) }
    LaunchedEffect(requestedUrl, label) {
        delay(120)
        visible = true
    }
    if (!visible) return
    val destination = remember(requestedUrl) { requestedUrl?.let(::nativeDestinationFor) }
    val style = when (destination) {
        is NativeDestination.Market -> if (LocalMarketLayout.current.grid) Placeholder.GRID else Placeholder.LISTING
        is NativeDestination.Member -> Placeholder.PROFILE
        is NativeDestination.Alerts, is NativeDestination.Messages, is NativeDestination.Forums -> Placeholder.LIST
        is NativeDestination.Form -> Placeholder.FORM
        else -> Placeholder.FEED
    }
    val animate = ValueAnimator.areAnimatorsEnabled()
    val pulse = if (animate) rememberInfiniteTransition(label = "Loading").animateFloat(
        initialValue = .66f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1050, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "Placeholder contrast"
    ) else null
    BoxWithConstraints(modifier.fillMaxWidth().progressSemantics()
        .semantics { contentDescription = label.ifBlank { "Loading…" } }
        .padding(horizontal = 16.dp, vertical = 6.dp)) {
        val columns = if (style != Placeholder.GRID) 1 else {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            ((maxWidth.value + 12f) / (148f * scale)).toInt().coerceIn(1, 4)
        }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            repeat(style.rows) { row ->
                val reveal = remember { Animatable(if (animate) 0f else 1f) }
                LaunchedEffect(animate) {
                    if (animate) reveal.animateTo(1f, tween(180, row * 40, LinearOutSlowInEasing))
                    else reveal.snapTo(1f)
                }
                Row(Modifier.fillMaxWidth().graphicsLayer { alpha = reveal.value },
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(columns) { column ->
                        GlassPanel(Modifier.weight(1f), radius = 22.dp) {
                            // Read the shared pulse while drawing, without remeasuring the cards.
                            Column(Modifier.fillMaxWidth().graphicsLayer { alpha = pulse?.value ?: 1f }
                                .padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                PlaceholderCard(style, row, column)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceholderCard(style: Placeholder, row: Int, column: Int) {
    val colors = MaterialTheme.colorScheme
    val tile = colors.primary.copy(alpha = .18f)
    val shape = MaterialTheme.shapes.medium
    val length = if ((row + column) % 2 == 0) .86f else .71f
    when (style) {
        Placeholder.GRID -> {
            Spacer(Modifier.fillMaxWidth().aspectRatio(1.24f).background(tile, shape))
            SkeletonLine(.42f, prominent = true)
            SkeletonLine(length)
        }
        Placeholder.FORM -> {
            SkeletonLine(.35f, prominent = true)
            Spacer(Modifier.fillMaxWidth().height(48.dp).background(tile, shape))
            Spacer(Modifier.fillMaxWidth().height(128.dp).background(tile, shape))
            SkeletonLine(.68f)
        }
        else -> {
            val hero = style == Placeholder.PROFILE && row == 0
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (style == Placeholder.LISTING) Spacer(Modifier.size(86.dp).background(tile, shape))
                else Spacer(Modifier.size(if (hero) 72.dp else 40.dp).background(tile, CircleShape))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    SkeletonLine(if (style == Placeholder.FEED) .48f else length, prominent = true)
                    SkeletonLine(if (row % 2 == 0) .56f else .36f)
                }
            }
            if (hero || style == Placeholder.FEED) {
                SkeletonLine(.96f)
                SkeletonLine(length)
            }
        }
    }
}

@Composable
private fun SkeletonLine(length: Float, prominent: Boolean = false) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (prominent) .23f else .13f)
    Spacer(Modifier.fillMaxWidth(length).height(if (prominent) 13.dp else 10.dp).background(tint, CircleShape))
}
