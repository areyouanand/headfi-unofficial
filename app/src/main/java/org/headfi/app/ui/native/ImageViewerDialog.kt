package org.headfi.app.ui.native

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.headfi.app.ui.theme.glass
import org.headfi.app.util.DownloadAndShareHelper

@Composable
fun ImageViewerDialog(
    url: String,
    onDismiss: () -> Unit,
    onOpenExternal: (String) -> Unit,
    gallery: List<String> = listOf(url),
    onSelect: (String) -> Unit = {}
) {
    val photos = remember(gallery, url) { if (url in gallery) gallery.distinct() else listOf(url) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        // A floating dialog can still be fitted inside both system bars while Compose
        // measures the full display. Give the photo the full window and inset only the controls.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) {
            if (Build.VERSION.SDK_INT >= 30 && window != null) {
                window.attributes = window.attributes.apply { fitInsetsTypes = 0 }
            }
        }
        key(photos) {
            PhotoViewer(photos, url, onDismiss, onOpenExternal, onSelect)
        }
    }
}

@Composable
private fun PhotoViewer(
    photos: List<String>, url: String, onDismiss: () -> Unit,
    onOpenExternal: (String) -> Unit, onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = photos.indexOf(url)) { photos.size }
    val index = pager.settledPage
    val current = photos[index]
    val zooms = remember { List(photos.size) { ImageZoom() } }
    val zoom = zooms[index]
    var controls by remember { mutableStateOf(true) }
    val select by rememberUpdatedState(onSelect)
    val requested by rememberUpdatedState(url)

    // Keep the inline gallery in sync only after a swipe completes, never mid-drag.
    LaunchedEffect(url) {
        if (current != url) pager.scrollToPage(photos.indexOf(url))
    }
    LaunchedEffect(pager) {
        var previous = index
        snapshotFlow { pager.settledPage }.collect { page ->
            if (previous != page) {
                zooms[previous].reset()
                previous = page
                if (photos[page] != requested) select(photos[page])
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF061117))) {
        HorizontalPager(
            state = pager, modifier = Modifier.fillMaxSize(), pageSpacing = 12.dp,
            userScrollEnabled = photos.size > 1 && !zoom.zoomed
        ) { page ->
            ZoomImage(photos[page], zooms[page], controls) { controls = !controls }
        }
        AnimatedVisibility(
            visible = controls, enter = fadeIn(tween(150)), exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            val settled = !pager.isScrollInProgress
            Row(
                Modifier.safeDrawingPadding().padding(12.dp).glass(32.dp, elevated = true)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, "Close image") }
                VerticalDivider(Modifier.height(20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                IconButton(onClick = { zoom.toggle(scope) }, enabled = settled && zoom.loaded) {
                    if (zoom.zoomed) Icon(Icons.Outlined.ZoomOut, "Reset zoom")
                    else Icon(Icons.Outlined.ZoomIn, "Zoom in")
                }
                IconButton(
                    onClick = { DownloadAndShareHelper.downloadFileOrImage(context, current) },
                    enabled = settled
                ) { Icon(Icons.Outlined.Download, "Download image") }
                IconButton(
                    onClick = { DownloadAndShareHelper.sharePage(context, "Head-Fi image", current) },
                    enabled = settled
                ) { Icon(Icons.Outlined.Share, "Share image link") }
                IconButton(onClick = { onOpenExternal(current) }, enabled = settled) {
                    Icon(Icons.Outlined.Language, "Open image in browser")
                }
            }
        }
        AnimatedVisibility(
            visible = controls, enter = fadeIn(tween(150)), exit = fadeOut(tween(120)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Row(
                Modifier.safeDrawingPadding().padding(16.dp).glass(32.dp, elevated = true).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (photos.size > 1) {
                    IconButton(
                        onClick = { scope.launch { pager.animateScrollToPage(index - 1) } },
                        enabled = index > 0 && !pager.isScrollInProgress
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "Previous image") }
                    Text("${index + 1} of ${photos.size}", style = MaterialTheme.typography.labelLarge)
                    IconButton(
                        onClick = { scope.launch { pager.animateScrollToPage(index + 1) } },
                        enabled = index < photos.lastIndex && !pager.isScrollInProgress
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, "Next image") }
                } else {
                    Text(
                        if (zoom.zoomed) "Drag to move · Double tap to reset" else "Double tap or pinch to zoom",
                        style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }
    }
}

/** The pinch focus and translation are viewport pixels, relative to its centre. */
internal data class ImagePose(val scale: Float = 1f, val pan: Offset = Offset.Zero) {
    fun transform(focus: Offset, delta: Offset, multiplier: Float): ImagePose {
        val next = (scale * multiplier).coerceIn(1f, 6f)
        if (next == 1f) return ImagePose()
        return ImagePose(next, focus + (pan - focus) * (next / scale) + delta)
    }

    fun bounded(view: IntSize, image: IntSize): ImagePose {
        if (scale <= 1f || view.width <= 0 || view.height <= 0) return ImagePose()
        // ContentScale.Fit leaves empty space beside tall images or above wide ones.
        val picture = if (image.width > 0 && image.height > 0) image else view
        val fit = minOf(view.width.toFloat() / picture.width, view.height.toFloat() / picture.height)
        val limitX = ((picture.width * fit * scale - view.width) / 2f).coerceAtLeast(0f)
        val limitY = ((picture.height * fit * scale - view.height) / 2f).coerceAtLeast(0f)
        return copy(pan = Offset(pan.x.coerceIn(-limitX, limitX), pan.y.coerceIn(-limitY, limitY)))
    }
}

private class ImageZoom {
    private var view = IntSize.Zero
    private var picture = IntSize.Zero
    private var animation: Job? = null
    var loaded by mutableStateOf(false)
        private set
    var pose by mutableStateOf(ImagePose())
        private set
    val zoomed by derivedStateOf { pose.scale > 1f }

    fun resize(size: IntSize) {
        view = size
        pose = pose.bounded(view, picture)
    }

    fun ready(size: IntSize) {
        picture = size
        loaded = true
        pose = pose.bounded(view, picture)
    }

    fun reset() {
        animation?.cancel()
        pose = ImagePose()
    }

    fun move(centroid: Offset, pan: Offset, factor: Float) {
        animation?.cancel()
        val focus = centroid - Offset(view.width / 2f, view.height / 2f)
        pose = pose.transform(focus, pan, factor).bounded(view, picture)
    }

    fun toggle(scope: CoroutineScope, point: Offset? = null) {
        if (!loaded) return
        animation?.cancel()
        val start = pose
        val focus = point?.minus(Offset(view.width / 2f, view.height / 2f)) ?: Offset.Zero
        val target = if (zoomed) ImagePose() else start.transform(focus, Offset.Zero, 2.5f).bounded(view, picture)
        animation = scope.launch {
            animate(0f, 1f, animationSpec = tween(230, easing = FastOutSlowInEasing)) { t, _ ->
                pose = ImagePose(
                    start.scale + (target.scale - start.scale) * t,
                    start.pan + (target.pan - start.pan) * t
                ).bounded(view, picture)
            }
        }
    }
}

@Composable
private fun ZoomImage(url: String, zoom: ImageZoom, controls: Boolean, onTap: () -> Unit) {
    val scope = rememberCoroutineScope()
    val toggleControls by rememberUpdatedState(onTap)
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged(zoom::resize)
            .semantics {
                onClick(if (controls) "Hide controls" else "Show controls") { toggleControls(); true }
            }
            .pointerInput(zoom) {
                detectTapGestures(onTap = { toggleControls() }, onDoubleTap = { zoom.toggle(scope, it) })
            }
            .pointerInput(zoom) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!zoom.loaded) return@awaitEachGesture
                    var transforming = false
                    do {
                        val event = awaitPointerEvent()
                        // Reserve multi-touch for the picture. At fit, a one-finger drag
                        // belongs to the pager. Once claimed, keep panning until all fingers lift.
                        if (!transforming) {
                            val multiple = event.changes.count { it.pressed } > 1
                            val pastSlop = (event.changes.first().position - down.position).getDistance() >
                                viewConfiguration.touchSlop
                            if (pastSlop && !multiple && !zoom.zoomed) return@awaitEachGesture
                            transforming = multiple || (pastSlop && zoom.zoomed)
                        }
                        if (transforming) {
                            val focus = event.calculateCentroid(useCurrent = false)
                            if (focus.isSpecified) zoom.move(focus, event.calculatePan(), event.calculateZoom())
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = url, contentDescription = "Post image", contentScale = ContentScale.Fit,
            onError = { failed = true },
            onSuccess = {
                failed = false
                val image = it.result.drawable
                zoom.ready(IntSize(image.intrinsicWidth, image.intrinsicHeight))
            },
            modifier = Modifier.fillMaxSize().graphicsLayer {
                val pose = zoom.pose
                scaleX = pose.scale
                scaleY = pose.scale
                translationX = pose.pan.x
                translationY = pose.pan.y
            }
        )
        if (failed) Text("Couldn't load this image.", color = Color.White)
        else if (!zoom.loaded) CircularProgressIndicator(color = Color.White)
    }
}
