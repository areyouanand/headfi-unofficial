package org.headfi.app.ui.components

import android.net.ConnectivityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.headfi.app.BuildConfig
import org.headfi.app.net.AppUpdates
import org.headfi.app.net.UpdateResult
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.util.DownloadAndShareHelper

private const val DEVELOPER = "areyouanand"
private const val PROFILE = "https://github.com/$DEVELOPER"
private const val PROJECT = "$PROFILE/headfi-unofficial"

/** A detail page in the existing settings sheet. Opening it never triggers an update check. */
@Composable
internal fun ColumnScope.AboutHeadFi(back: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    BackHandler(onBack = back)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        FilledTonalIconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back to settings")
        }
        Text("About Head-Fi", Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        FilledTonalIconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close settings") }
    }
    Column(
        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(top = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        GlassPanel(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(
                colors.primaryContainer.copy(alpha = .76f), colors.surface.copy(alpha = .14f)
            ))).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Head-Fi", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Unofficial Android client", style = MaterialTheme.typography.bodyMedium)
                Text("Version ${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}",
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
            }
        }
        UpdateCheck()
        GlassPanel(Modifier.fillMaxWidth()) {
            ActionRow(Icons.Outlined.PersonOutline, DEVELOPER, "App developer · GitHub",
                affordance = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = colors.primary) }
            ) { DownloadAndShareHelper.openInCustomTab(context, PROFILE) }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant.copy(.45f))
            ActionRow(Icons.Outlined.Code, "Project on GitHub", "Source code · MIT license",
                affordance = { Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, tint = colors.primary) }
            ) { DownloadAndShareHelper.openInCustomTab(context, PROJECT) }
        }
        Text("Head-Fi.org does not sponsor or endorse this independent app. " +
            "The Head-Fi name and trademarks belong to Head-Fi.org. Site content belongs to Head-Fi and its members.",
            Modifier.padding(horizontal = 6.dp), color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun UpdateCheck() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UpdateResult?>(null) }
    var offline by remember { mutableStateOf(false) }
    val available = result as? UpdateResult.Available
    val status = when {
        checking -> "Checking GitHub for the latest release…"
        offline -> "You’re offline. Connect to the internet and try again."
        available != null -> "Version ${available.version} is available."
        result == UpdateResult.UpToDate -> "You’re up to date."
        result == UpdateResult.NoRelease -> "No stable release is available on GitHub yet."
        result == UpdateResult.Error -> "Couldn’t check for updates. Try again later."
        else -> "Check GitHub for a new release. Downloads start only when you choose one."
    }

    fun checkForUpdates() {
        if (checking) return
        val network = context.getSystemService(ConnectivityManager::class.java)
        result = null
        offline = network?.activeNetwork == null
        if (offline) return
        checking = true
        scope.launch {
            try {
                result = AppUpdates.check(BuildConfig.VERSION_NAME)
                offline = result == UpdateResult.Error && network?.activeNetwork == null
            } finally {
                checking = false
            }
        }
    }

    GlassPanel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium)
            if (available != null) {
                Button(onClick = { DownloadAndShareHelper.openInCustomTab(context, available.url) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("View release on GitHub")
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, null, Modifier.size(18.dp))
                }
            }
            val control = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            if (available != null) {
                OutlinedButton(onClick = ::checkForUpdates, modifier = control) { Text("Check again") }
            } else {
                Button(onClick = ::checkForUpdates, enabled = !checking, modifier = control) {
                    if (checking) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Outlined.SystemUpdate, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (checking) "Checking…" else "Check for updates")
                }
            }
        }
    }
}
