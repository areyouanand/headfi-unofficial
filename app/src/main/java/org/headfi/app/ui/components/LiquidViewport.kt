package org.headfi.app.ui.components

import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val LocalGlassDock = compositionLocalOf { false }
val LocalDockInset = compositionLocalOf { 0.dp }
internal val dockPadding = PaddingValues(start = 12.dp, top = 5.dp, end = 12.dp, bottom = 8.dp)

internal fun visibleDockHeight(heightPx: Int, fraction: Float): Int =
    (heightPx * fraction.coerceIn(0f, 1f)).roundToInt()

/**
 * Record the native viewport once and replay just the band under the dock.
 * The blur layer never includes the dock text, icons or the WebView. Older
 * devices use the tinted material without a second draw pass.
 */
@Composable
internal fun ReaderViewport(
    dockEnabled: Boolean, showDock: Boolean, dock: @Composable () -> Unit, content: @Composable () -> Unit
) {
    val fraction by animateFloatAsState(if (showDock) 1f else 0f, tween(220), label = "Dock visibility")
    val progress = if (dockEnabled) fraction else 0f
    val frosted = Build.VERSION.SDK_INT >= 31 && progress > 0f
    val layer = rememberGraphicsLayer()
    val surface = MaterialTheme.colorScheme.surface
    val bottom = MaterialTheme.colorScheme.background
    val dockFade = remember(bottom) {
        Brush.verticalGradient(0f to bottom.copy(alpha = 0f), .54f to bottom.copy(alpha = .52f), .9f to bottom)
    }
    val record = if (!frosted) Modifier else Modifier.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
    // Measure the dock first. Its visible height positions both the dock and
    // the reader controls in the same frame, even when text scaling changes.
    SubcomposeLayout(Modifier.fillMaxSize().clipToBounds()) { constraints ->
        val bar = if (progress == 0f) null else subcompose("dock") {
            Box {
                // Fade the last line only behind the visible dock. Keep the
                // original layer for the glass, and no extra inset when hidden.
                Spacer(Modifier.matchParentSize().background(dockFade))
                if (frosted) Canvas(Modifier.matchParentSize()
                    .padding(dockPadding)
                    .clip(CircleShape).blur(11.dp)) {
                    // Opaque underlay keeps the unblurred original from showing through
                    // transparent areas of the captured viewport.
                    drawRect(surface)
                    // Slight magnification isolates the dock from the scrolling plane.
                    scale(1.045f) {
                        val top = dockPadding.calculateTopPadding().roundToPx()
                        val height = size.height + top + dockPadding.calculateBottomPadding().roundToPx()
                        val offset = height * progress - top - layer.size.height
                        translate((size.width - layer.size.width) / 2, offset) {
                            drawLayer(layer)
                        }
                    }
                }
                CompositionLocalProvider(LocalGlassDock provides frosted) { dock() }
            }
        }.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
        val inset = visibleDockHeight(bar?.height ?: 0, progress)
        val reader = subcompose("reader") {
            Box(record.fillMaxSize()) {
                CompositionLocalProvider(LocalDockInset provides inset.toDp()) { content() }
            }
        }.single().measure(constraints)
        layout(reader.width, reader.height) {
            reader.place(0, 0)
            bar?.placeWithLayer((reader.width - bar.width) / 2, reader.height - inset, zIndex = 1f) {
                alpha = progress
            }
        }
    }
}
