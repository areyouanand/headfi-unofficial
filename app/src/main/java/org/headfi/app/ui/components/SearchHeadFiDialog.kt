package org.headfi.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.headfi.app.net.xenforo.XenForoUrls
import org.headfi.app.ui.theme.GlassPanel
import org.headfi.app.ui.theme.oceanBackground
import org.headfi.app.webview.SiteLinks

internal fun searchTarget(query: String, titles: Boolean): String {
    val term = query.trim()
    if (term.isEmpty()) return "${XenForoUrls.BASE}/search/"
    SiteLinks.internalUrl(term)?.let { return it }
    return "${XenForoUrls.BASE}/search/search".toHttpUrl().newBuilder()
        .addQueryParameter("keywords", term)
        .apply { if (titles) addQueryParameter("c[title_only]", "1") }
        .build().toString()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppSheet(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface, dragHandle = null) {
        Column(Modifier.fillMaxWidth().oceanBackground().imePadding().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 9.dp)) {
                Surface(Modifier.size(36.dp, 4.dp), shape = CircleShape, color = MaterialTheme.colorScheme.outlineVariant) {}
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 4.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                FilledTonalIconButton(onClick = close) { Icon(Icons.Outlined.Close, "Close") }
            }
            body()
        }
    }
}

@Composable
internal fun SheetLink(title: String, icon: ImageVector, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = 54.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SearchHeadFiDialog(
    onDismiss: () -> Unit,
    onExecuteSearchUrl: (String) -> Unit,
    onWebsite: (String) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var titles by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val submit = { onExecuteSearchUrl(searchTarget(query, titles)) }
    AppSheet("Search Head-Fi", onDismiss) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, shape = CircleShape,
            modifier = Modifier.fillMaxWidth().focusRequester(focus),
            placeholder = { Text("Keywords or a Head-Fi link", maxLines = 1) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, "Clear search") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() })
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(selected = titles, onClick = { titles = !titles }, label = { Text("Titles only") },
                leadingIcon = if (titles) {{ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }} else null)
            Spacer(Modifier.weight(1f))
            Button(onClick = submit) { Text(if (query.isBlank()) "All filters" else "Search") }
        }
        GlassPanel(Modifier.fillMaxWidth()) {
            SheetLink("Advanced search", Icons.Outlined.Tune) { onWebsite("${XenForoUrls.BASE}/search/") }
        }
        Text("Browse forums", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium)
        GlassPanel(Modifier.fillMaxWidth()) {
            fun forum(path: String) = onExecuteSearchUrl("${XenForoUrls.BASE}/forums/$path/")
            SheetLink("Full-size headphones", Icons.Outlined.Headphones) { forum("headphones-full-size.4") }
            SheetLink("IEMs & portable audio", Icons.Outlined.Earbuds) { forum("portable-headphones-earphones-and-in-ear-monitors.103") }
            SheetLink("Headphone amplifiers", Icons.Outlined.GraphicEq) { forum("headphone-amps-full-size.5") }
            SheetLink("Sources & DACs", Icons.Outlined.Speaker) { forum("dedicated-source-components.7") }
        }
    }
}
