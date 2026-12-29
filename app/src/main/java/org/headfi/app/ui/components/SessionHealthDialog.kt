package org.headfi.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.CancellationException
import org.headfi.app.data.ContentRepository
import org.headfi.app.model.UserSessionState
import org.headfi.app.net.HeadFiUserAgent
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.oceanBackground

/** Keep the native reader's response separate from the identity stored on the phone. */
@Composable
fun SessionHealthDialog(
    session: UserSessionState,
    repository: ContentRepository,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    val userAgent = remember(context) { HeadFiUserAgent.mobile(context) }
    var attempt by remember { mutableIntStateOf(0) }
    var result by remember(attempt, repository) { mutableStateOf<String?>(null) }
    var cookieNames by remember(attempt, repository) { mutableStateOf<List<String>?>(null) }
    var copied by remember(attempt) { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }

    LaunchedEffect(attempt, repository) {
        try {
            cookieNames = repository.storedCookieNames()
            result = repository.probe()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            result = "The session check could not finish."
        }
    }

    val probe = result
    val (title, detail) = when {
        probe == null ->
            "Checking Head-Fi…" to "Requesting the forum index with the native reader."
        "challenge page" in probe ->
            "Verification needed" to "Open the full website, complete the check and try again."
        "parser failed" in probe ->
            "Reader unavailable" to "Head-Fi returned a page the reader couldn’t display. Use the full website."
        "loggedIn=true" in probe ->
            "Account recognized" to "The reader received a signed-in forum page."
        "loggedIn=false" in probe && session.isSignedIn ->
            "Sign in again" to "The reader received a guest page. Open the full website to check your sign-in."
        "loggedIn=false" in probe ->
            "Guest access" to "Public forums are available. Sign in for member features."
        else ->
            "Unable to check" to "Check your connection or open the full website, then try again."
    }
    val stored = cookieNames?.joinToString(", ")?.ifBlank { "None" }
        ?: if (probe == null) "Checking…" else "Unavailable"

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.extraLarge).oceanBackground()
                .semantics { paneTitle = "Session health" }
                .verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Session health", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Outlined.Close, "Close session health")
                }
            }
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (probe == null) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 3.dp)
                    } else {
                        Icon(
                            if ("parsed " in probe) Icons.Outlined.CheckCircle else Icons.Outlined.Info,
                            null, tint = colors.primary
                        )
                    }
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
            }
            HealthField(
                "Account on this device",
                when {
                    session.isLoggedIn -> session.username.ifBlank { "Signed in" }
                    session.hasRememberMeCookie -> "Saved sign-in"
                    else -> "Guest"
                }
            )
            Button(
                enabled = probe != null, onClick = { attempt++ },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Check again")
            }
            TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.fillMaxWidth()) {
                Text(if (showDetails) "Hide diagnostics" else "Show diagnostics")
            }
            AnimatedVisibility(showDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HealthField("Saved cookie names", stored)
                    HealthField("Reader user agent", userAgent)
                    HealthField("Forum response", probe ?: "Checking…")
                    Text(
                        "The report includes cookie names only. Your username and cookie values stay out of the clipboard.",
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant
                    )
                    OutlinedButton(
                        enabled = probe != null,
                        onClick = {
                            val report = buildString {
                                appendLine("Head-Fi session health")
                                appendLine("Signed in: ${session.isLoggedIn}")
                                appendLine("Remember-me cookie: ${session.hasRememberMeCookie}")
                                appendLine("Saved cookie names: $stored")
                                appendLine("User agent: $userAgent")
                                appendLine("Forum response: $probe")
                            }
                            clipboard.setText(AnnotatedString(report))
                            copied = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (copied) "Report copied" else "Copy diagnostics")
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthField(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
