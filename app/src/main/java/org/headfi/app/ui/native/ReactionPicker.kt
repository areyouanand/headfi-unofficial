package org.headfi.app.ui.native

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.headfi.app.net.xenforo.ReactionChoice
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.theme.GlassPanel

// Artwork is presentation only. Neither availability nor submitted IDs depend on these labels.
private fun ReactionChoice.symbol() = when (label.lowercase()) {
    "like" -> "👍"
    "love" -> "❤️"
    "haha", "laugh", "funny" -> "😂"
    "wow", "surprised" -> "😮"
    "sad" -> "😢"
    "angry" -> "😠"
    "thanks", "thank you" -> "🙏"
    "agree" -> "🤝"
    "helpful", "useful", "informative" -> "💡"
    "dislike" -> "👎"
    else -> "💬"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReactionButton(
    key: String, selectedId: Int, count: Int, choices: List<ReactionChoice>, enabled: Boolean,
    click: () -> Unit, picker: (() -> Unit)?
) {
    val view = LocalView.current
    val selected = choices.find { it.id == selectedId }
    val active = selectedId != 0
    val pulse = remember(key) { Animatable(1f) }
    var previous by remember(key) { mutableIntStateOf(selectedId) }
    // Only acknowledge a server-confirmed change, never initial load or rejection.
    LaunchedEffect(key, selectedId) {
        val added = active && previous != selectedId
        previous = selectedId
        if (added) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            pulse.animateTo(1.18f, tween(100, easing = LinearOutSlowInEasing))
            pulse.animateTo(1f, tween(160))
        } else pulse.snapTo(1f)
    }
    val label = if (active) selected?.label ?: "Reacted" else choices.firstOrNull { it.id == 1 }?.label
        ?: choices.firstOrNull()?.label ?: "Like"
    val tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(CircleShape)
            .combinedClickable(
                enabled = enabled, role = Role.Button, onClick = click,
                onClickLabel = if (active) "Remove reaction" else label,
                onLongClickLabel = if (picker != null) "Choose reaction" else null,
                onLongClick = if (picker != null) ({
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    picker()
                }) else null
            ).semantics {
                if (active) stateDescription = "Your reaction, $label"
                if (count > 0) contentDescription = "$count " + if (count == 1) "reaction" else "reactions"
            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(Modifier.graphicsLayer { scaleX = pulse.value; scaleY = scaleX }) {
            if (selected != null && selected.id != 1) Text(selected.symbol(), fontSize = 18.sp,
                modifier = Modifier.clearAndSetSemantics {})
            else Icon(if (active) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                null, Modifier.size(19.dp), tint)
        }
        Text(if (count > 0) count.toString() else label, Modifier.weight(1f, fill = false),
            color = tint, style = MaterialTheme.typography.labelMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (picker != null) Icon(Icons.Outlined.ExpandMore, null, Modifier.size(14.dp), tint)
    }
}

@Composable
internal fun ReactionPicker(
    options: List<ReactionChoice>, selectedId: Int, choose: (Int) -> Unit, close: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val columns = if (LocalDensity.current.fontScale > 1.25f || options.size == 4) 2 else 3
    AppSheet("Choose reaction", close) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                options.chunked(columns).forEachIndexed { row, choices ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        choices.forEachIndexed { i, item ->
                            val progress = remember(item) { Animatable(0f) }
                            LaunchedEffect(item) {
                                progress.animateTo(1f, tween(170, delayMillis = minOf(7, row * columns + i) * 28,
                                    easing = LinearOutSlowInEasing))
                            }
                            val active = item.id == selectedId
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.large)
                                    .background(if (active) colors.primaryContainer else colors.surface.copy(.32f))
                                    .semantics { selected = active }
                                    .clickable(role = Role.Button, onClickLabel = if (active) "Remove reaction" else item.label) {
                                        choose(item.id)
                                    }.padding(vertical = 12.dp, horizontal = 3.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(item.symbol(), fontSize = 28.sp, lineHeight = 34.sp,
                                    modifier = Modifier.clearAndSetSemantics {}.graphicsLayer {
                                        alpha = progress.value
                                        scaleX = .72f + .28f * progress.value
                                        scaleY = scaleX
                                        translationY = (1f - progress.value) * 8.dp.toPx()
                                    })
                                Text(item.label, style = MaterialTheme.typography.labelLarge, maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (active) colors.onPrimaryContainer else colors.onSurface)
                            }
                        }
                    }
                }
            }
        }
        if (selectedId != 0) OutlinedButton(onClick = { choose(0) }, modifier = Modifier.fillMaxWidth()) {
            Text("Remove reaction")
        }
    }
}
