package org.headfi.app.ui.native

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.headfi.app.data.ContentRepository
import org.headfi.app.data.ContentResult
import org.headfi.app.net.SiteTransport
import org.headfi.app.net.Submission
import org.headfi.app.net.xenforo.ThreadPoll
import org.headfi.app.net.xenforo.ThreadPollOption
import org.headfi.app.net.xenforo.XenForoParseException
import org.headfi.app.net.xenforo.freshThreadVote
import org.headfi.app.net.xenforo.pollResults
import org.headfi.app.ui.components.AppSheet
import org.headfi.app.ui.theme.GlassPanel
import org.jsoup.Jsoup

@Composable
internal fun ThreadPollCard(poll: ThreadPoll, onRefresh: () -> Unit, onWebsite: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val app = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val single = poll.maxChoices == 1
    val initial = remember(poll) { poll.options.filter { it.selected }.mapNotNull { it.value }.toSet() }
    var selected by remember(poll) { mutableStateOf(initial) }
    var busy by remember(poll) { mutableStateOf(false) }
    var problem by remember(poll) { mutableStateOf<String?>(null) }
    var results by remember(poll) { mutableStateOf<ThreadPoll?>(null) }
    var loadingResults by remember(poll) { mutableStateOf(false) }
    // Only retain the duplicate-submission guard across row disposal. Never save ballot choices or tokens.
    var checkResult by rememberSaveable(poll) { mutableStateOf(false) }
    val enabled = !busy && !checkResult && !loadingResults
    val ready = enabled && selected.size in 1..poll.maxChoices && selected != initial

    fun cast() {
        if (busy || checkResult || !ready) return
        val choices = selected
        busy = true
        problem = null
        scope.launch {
            try {
                val live = ContentRepository(app).livePage(poll.pageUrl) { html, url ->
                    freshThreadVote(poll, choices, Jsoup.parse(html, url), url)
                        ?: throw XenForoParseException("Poll changed")
                }
                if (live !is ContentResult.Ready) {
                    problem = if (live is ContentResult.NeedsVerification) "Sign in or verify your account on Head-Fi."
                        else "Couldn’t verify this ballot. Refresh the discussion before voting."
                    return@launch
                }
                val vote = live.value
                checkResult = true
                when (val response = SiteTransport(app).submit(vote.source, vote.action, vote.fields)) {
                    is Submission.Accepted -> onRefresh()
                    is Submission.Rejected -> {
                        checkResult = response.uncertain
                        problem = response.reason
                    }
                    is Submission.NextForm -> problem = "Check this poll on Head-Fi before voting again."
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                problem = "Couldn’t confirm this ballot. Check the poll on Head-Fi."
            } finally {
                busy = false
            }
        }
    }

    GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Poll, "Poll", tint = colors.primary)
                Text(poll.question, Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            poll.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
            if (poll.canVote) {
                Text(if (single) "Choose one" else "Choose up to ${poll.maxChoices}  ·  ${selected.size} selected",
                    style = MaterialTheme.typography.labelLarge, color = colors.primary)
                Column(if (single) Modifier.selectableGroup() else Modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (option in poll.options) {
                        val value = option.value ?: continue
                        val checked = value in selected
                        val available = enabled && (single || checked || selected.size < poll.maxChoices)
                        val control = if (single) Modifier.selectable(checked, available, Role.RadioButton) {
                            selected = setOf(value)
                        } else Modifier.toggleable(checked, available, Role.Checkbox) {
                            selected = if (it) selected + value else selected - value
                        }
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                            .background(if (checked) colors.primaryContainer else colors.surface.copy(.54f))
                            .then(control).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (single) RadioButton(checked, onClick = null, enabled = available)
                            else Checkbox(checked, onCheckedChange = null, enabled = available)
                            Text(option.text, style = MaterialTheme.typography.bodyMedium,
                                color = if (checked) colors.onPrimaryContainer else colors.onSurface)
                        }
                    }
                }
                when {
                    busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    checkResult -> Text("Refresh to check your vote.", style = MaterialTheme.typography.bodyMedium)
                    else -> {
                        Text("Votes may be public.", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Button(onClick = ::cast, enabled = ready, modifier = Modifier.fillMaxWidth()) {
                            Text(if (initial.isEmpty()) "Cast vote" else "Change vote")
                        }
                    }
                }
            } else {
                poll.options.forEach { PollResult(it) }
                poll.total?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant) }
                if (poll.options.isEmpty()) Text("See voting options and results on Head-Fi.", style = MaterialTheme.typography.bodyMedium)
            }
            problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onWebsite, enabled = !busy) { Text("Poll on Head-Fi") }
                if (problem != null || checkResult) TextButton(onClick = onRefresh, enabled = !busy) { Text("Refresh") }
                else poll.resultsUrl?.let { url ->
                    TextButton(enabled = enabled, onClick = {
                        if (!loadingResults && !busy) {
                            loadingResults = true
                            scope.launch {
                                try {
                                    val response = ContentRepository(app).livePage(url) { html, final ->
                                        pollResults(poll, Jsoup.parse(html, final), final)
                                    }
                                    if (response is ContentResult.Ready) results = response.value
                                    else problem = "Couldn’t load results. View the poll on Head-Fi."
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    problem = "Couldn’t load results. View the poll on Head-Fi."
                                } finally {
                                    loadingResults = false
                                }
                            }
                        }
                    }) { Text(if (loadingResults) "Loading…" else "View results") }
                }
            }
        }
    }
    results?.let { data ->
        AppSheet("Poll results", { results = null }) {
            GlassPanel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(poll.question, style = MaterialTheme.typography.titleMedium)
                    data.options.forEach { PollResult(it) }
                    data.total?.let { Text(it, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
    }
}

@Composable
private fun PollResult(option: ThreadPollOption) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (option.selected) Icon(Icons.Outlined.Check, "Your vote", Modifier.size(18.dp), tint = colors.primary)
        Text(option.text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        option.count?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant) }
        option.percent?.let { Text(it.toString().removeSuffix(".0") + "%", style = MaterialTheme.typography.labelLarge, color = colors.primary) }
    }
    option.percent?.let { percent ->
        Box(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape).background(colors.onSurface.copy(.1f))) {
            Spacer(Modifier.fillMaxHeight().fillMaxWidth(percent / 100f)
                .background(if (option.selected) colors.primary else colors.primary.copy(.7f), CircleShape))
        }
    }
}
