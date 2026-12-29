package org.headfi.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import org.headfi.app.model.ThemeMode

private val Pearl = lightColorScheme(
    primary = Color(0xFF006D63), onPrimary = Color.White,
    primaryContainer = Color(0xFFB2F3E6), onPrimaryContainer = Color(0xFF003C38),
    secondary = Color(0xFF42616B), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6EBEF), onSecondaryContainer = Color(0xFF132E37),
    tertiary = Color(0xFF405894), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFDEE5FF), onTertiaryContainer = Color(0xFF182855),
    background = Color(0xFFEDF6F7), onBackground = Color(0xFF0C222A),
    surface = Color(0xFFF5FBFC), onSurface = Color(0xFF0D252E),
    surfaceVariant = Color(0xFFDCEBEF), onSurfaceVariant = Color(0xFF465D66),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEDF6F7),
    surfaceContainer = Color(0xFFE7F1F3), surfaceContainerHigh = Color(0xFFDEECEF),
    surfaceContainerHighest = Color(0xFFD1E6E9),
    outline = Color(0xFF637A81), outlineVariant = Color(0xFFBCD1D6)
)

private val Abyss = darkColorScheme(
    primary = Color(0xFF79E3D1), onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF104F4C), onPrimaryContainer = Color(0xFFB0F5E7),
    secondary = Color(0xFFA5CDDB), onSecondary = Color(0xFF082E37),
    secondaryContainer = Color(0xFF24414B), onSecondaryContainer = Color(0xFFD1EFF7),
    tertiary = Color(0xFFB7C7FF), onTertiary = Color(0xFF102457),
    tertiaryContainer = Color(0xFF2E4269), onTertiaryContainer = Color(0xFFD6E2FF),
    background = Color(0xFF07131D), onBackground = Color(0xFFEDF9FC),
    surface = Color(0xFF0B1820), onSurface = Color(0xFFEDF9FC),
    surfaceVariant = Color(0xFF223840), onSurfaceVariant = Color(0xFFB6CCD5),
    surfaceContainerLowest = Color(0xFF041017), surfaceContainerLow = Color(0xFF101F28),
    surfaceContainer = Color(0xFF142931), surfaceContainerHigh = Color(0xFF1C333D),
    surfaceContainerHighest = Color(0xFF243E47),
    outline = Color(0xFF8BA2AC), outlineVariant = Color(0xFF34505A)
)

val ExpressiveShapes = Shapes(
    RoundedCornerShape(8.dp), RoundedCornerShape(13.dp), RoundedCornerShape(18.dp),
    RoundedCornerShape(24.dp), RoundedCornerShape(32.dp)
)

private fun heading(size: Int, line: Int, tracking: Float) = TextStyle(
    fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.sp
)

val ExpressiveTypography = Typography(
    headlineLarge = heading(34, 41, -1.15f),
    headlineMedium = heading(29, 35, -.82f),
    headlineSmall = heading(24, 30, -.6f),
    titleLarge = heading(21, 27, -.44f),
    titleMedium = heading(16, 22, -.2f),
    titleSmall = heading(14, 20, -.1f),
    labelMedium = heading(12, 16, .15f)
)

@Composable
fun HeadFiTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    amoledBlack: Boolean = false,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = when {
        !dark -> Pearl
        amoledBlack -> Abyss.copy(
            background = Color.Black, surface = Color.Black,
            surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF060E12),
            surfaceContainer = Color(0xFF0B171C)
        )
        else -> Abyss
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(colors, ExpressiveShapes, ExpressiveTypography) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface, content = content)
    }
}

@Composable
fun Modifier.oceanBackground(): Modifier {
    val base = MaterialTheme.colorScheme.background
    if (base == Color.Black) return background(base)
    val dark = base.luminance() < .4f
    return background(base).drawWithCache {
        val pool = Brush.radialGradient(
            listOf(if (dark) Color(0xFF005553) else Color(0xFF82E8D7), Color.Transparent),
            Offset(size.width * .83f, size.height * .03f), size.maxDimension * .55f
        )
        val blue = Brush.radialGradient(
            listOf(if (dark) Color(0xFF26325D) else Color(0xFFB2CBFF), Color.Transparent),
            Offset(-size.width * .18f, size.height * .53f), size.maxDimension * .62f
        )
        val tide = Brush.radialGradient(
            listOf(if (dark) Color(0xFF073D4C) else Color(0xFFADECE5), Color.Transparent),
            Offset(size.width, size.height * 1.1f), size.maxDimension * .42f
        )
        val glint = if (dark) Color(0xFF89E3FF) else Color.White
        val arc = Brush.radialGradient(
            0f to Color.Transparent, .78f to Color.Transparent, .95f to glint.copy(if (dark) .045f else .18f),
            .995f to glint.copy(if (dark) .09f else .30f), 1f to Color.Transparent,
            center = Offset(size.width * 1.18f, -size.height * .17f), radius = size.maxDimension * .58f
        )
        onDrawBehind { drawRect(pool); drawRect(blue); drawRect(tide); drawRect(arc) }
    }
}

/** A translucent material with a bright top edge and a darker lower rim. */
@Composable
fun Modifier.glass(
    radius: Dp = 24.dp, elevated: Boolean = false, frosted: Boolean = false,
    tintStrength: Float = 1f
): Modifier {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .4f
    val shape = RoundedCornerShape(radius)
    val top = if (dark) colors.surfaceContainerHigh else Color.White
    val bottom = if (dark) colors.surfaceContainer else colors.surface
    val bright = Color.White.copy(if (dark) .42f else .97f)
    val shade = colors.primary.copy(if (dark) .10f else .12f)
    val sheen = Brush.linearGradient(
        0f to bright, .25f to bright.copy(if (dark) .12f else .48f),
        .48f to shade, .8f to Color.White.copy(if (dark) .10f else .60f), 1f to bright
    )
    return shadow(
        if (elevated) 12.dp else 3.dp, shape, clip = false,
        ambientColor = Color(0x28133545), spotColor = Color(0x42132836)
    ).clip(shape).background(Brush.linearGradient(listOf(
        top.copy(alpha = tintStrength * (if (frosted) .67f else if (elevated) .91f else .80f)),
        bottom.copy(alpha = tintStrength * (if (frosted) .42f else if (elevated) .88f else .63f))
    ))).drawWithCache {
        val light = Color.White.copy(if (dark) .105f else .50f)
        val lip = Brush.verticalGradient(listOf(light, Color.Transparent),
            endY = minOf(if (elevated) 17.dp.toPx() else 10.dp.toPx(), size.height.coerceAtLeast(1f)))
        val inset = 1.4.dp.toPx()
        val edge = Brush.verticalGradient(listOf(
            Color.White.copy(if (dark) .15f else .68f), Color.Transparent, shade.copy(alpha = .09f)))
        val line = Stroke(.85.dp.toPx())
        val curve = CornerRadius((radius.toPx() - inset).coerceAtLeast(0f))
        onDrawBehind {
            drawRect(lip)
            if (size.minDimension > inset * 2) drawRoundRect(edge, Offset(inset, inset),
                Size(size.width - inset * 2, size.height - inset * 2), curve, style = line)
        }
    }.border(if (elevated) 1.2.dp else .9.dp, sheen, shape)
}

@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    radius: Dp = 24.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.glass(radius), content = content)
}
