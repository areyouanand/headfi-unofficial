package org.headfi.app.net.xenforo

import org.headfi.app.net.SiteSubmission
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Cached with the discussion. Keep the action URL and live token out of this model. */
data class ThreadPoll(
    val pageUrl: String,
    val question: String,
    val options: List<ThreadPollOption>,
    val maxChoices: Int,
    val note: String?,
    val total: String?,
    val canVote: Boolean,
    internal val pollId: String?,
    val resultsUrl: String? = null
)

data class ThreadPollOption(
    val text: String,
    val value: String? = null,
    val selected: Boolean = false,
    val count: String? = null,
    val percent: Float? = null
)

internal class ThreadVote(val source: String, val action: String, val fields: List<Pair<String, String>>)

private const val OUTSIDE = SiteFormParser.USER_CONTENT +
    ", .message, .message--post, .p-body-sidebar, .notice, noscript, [hidden], [aria-hidden=true], .u-hidden, .is-hidden"
private val id = Regex("[1-9][0-9]*")
private val choiceName = Regex("""(?:responses|(?:poll_)?response_ids?)(?:\[\])?""")
private val fraction = Regex("""(\d+(?:[.,]\d+)?)\s*%""")
private val limit = Regex("""(?:up to|maximum(?: of)?|at most)\s+(\d+)""", RegexOption.IGNORE_CASE)
private val closed = Regex("""poll (?:is |was |has )?(?:closed|ended)|voting (?:is |has )?(?:closed|ended)""", RegexOption.IGNORE_CASE)

private fun Element.visible(selector: String) = select(selector).filter { it.closest(OUTSIDE) == null }
private fun Element.caption(selector: String) = visible(selector).firstNotNullOfOrNull { it.text().ifBlank { null } }

internal fun parseThreadPoll(doc: Document, pageUrl: String): ThreadPoll? =
    readPoll(doc, pageUrl)?.first

/** A live page may have a different poll, permissions, choices or vote limits. Never replay a cached form. */
internal fun freshThreadVote(
    displayed: ThreadPoll, selected: Set<String>, doc: Document, pageUrl: String
): ThreadVote? {
    if (!displayed.canVote || !XenForoUrls.isSiteUrl(pageUrl) ||
        XenForoUrls.threadId(pageUrl) != XenForoUrls.threadId(displayed.pageUrl)) return null
    val (current, vote) = readPoll(doc, pageUrl) ?: return null
    if (vote == null || displayed.copy(pageUrl = pageUrl) != current ||
        selected.size !in 1..current.maxChoices) return null
    val options = current.options.mapNotNull { it.value }.filter { it in selected }
    if (selected.size != options.size) return null
    return ThreadVote(pageUrl, vote.action, vote.hidden + options.map { vote.name to it })
}

private class Vote(val action: String, val name: String, val hidden: List<Pair<String, String>>)

private fun resultLink(url: String, thread: String): Boolean {
    val target = url.toHttpUrlOrNull() ?: return false
    val root = XenForoUrls.threadRoot(url) ?: return false
    return XenForoUrls.isSiteUrl(url) && target.query == null && target.fragment == null &&
        target.encodedPath.trimEnd('/') == XenForoUrls.pathOf(root) + "poll/results" &&
        XenForoUrls.threadId(url) == XenForoUrls.threadId(thread)
}

internal fun pollResults(poll: ThreadPoll, doc: Document, finalUrl: String): ThreadPoll {
    if (poll.resultsUrl == null || !resultLink(finalUrl, poll.pageUrl)) {
        throw XenForoParseException("Unexpected poll results")
    }
    val results = parseThreadPoll(doc, poll.pageUrl)
    if (results == null || results.options.isEmpty() || results.options.none { it.percent != null || it.count != null } ||
        results.options.map { it.text }.sorted() != poll.options.map { it.text }.sorted()) {
        throw XenForoParseException("The poll has changed")
    }
    return results
}

private fun readPoll(doc: Document, pageUrl: String): Pair<ThreadPoll, Vote?>? {
    val block = doc.visible("form.block[method=post][action]").firstOrNull { form ->
        SiteSubmission.actionUrl(pageUrl, form.absUrl("action"))?.let(SiteSubmission::isPollVote) == true
    } ?: doc.visible(".block--poll, .pollBlock, .js-pollContainer, [data-xf-init~=^poll-block$]")
        .firstOrNull() ?: doc.visible(".pollResult, .pollResults-result").firstOrNull()?.closest(".block") ?: return null
    val heading = block.caption(".pollBlock-question, .poll-question, .block-header, .block-minorHeader, legend")
    val question = heading ?: "Thread poll"
    val note = block.visible(".pollBlock-footer, .pollBlock-info, .block-footer-note, .formRow-explain, .block-desc, .pollNotice, .block-row--separated")
        .map { it.text() }.filter { it.isNotBlank() && it.length <= 320 }.distinct().joinToString(" ").ifBlank { null }
    val total = block.caption(".pollResult-total, .pollBlock-total, .pollResults-total, .pollResult-voters, .block-footer-counter")
        ?: block.visible(".block-footer, .block-row").firstOrNull {
            it.text().startsWith("Total vot", true) && it.text().length < 80
        }?.text()
    val form = (block.visible("form[method=post][action]") +
        listOfNotNull(block.closest("form[method=post][action]"))).distinct().singleOrNull()
    val inputs = block.visible("input[type=radio], input[type=checkbox]")
    val options = inputs.mapNotNull { input ->
        val label = input.closest("label") ?: block.visible("label[for]").firstOrNull {
            input.id().isNotEmpty() && it.attr("for") == input.id()
        }
        val text = label?.caption(".iconic-label") ?: label?.text()?.ifBlank { null }
            ?: input.attr("aria-label").ifBlank { null } ?: return@mapNotNull null
        ThreadPollOption(text, input.attr("value"), input.hasAttr("checked"))
    }
    val results = block.visible(".pollResult, .pollResults-result").mapNotNull(::result)
    val ids = buildList {
        block.visible("[data-poll-id]").forEach { add(it.attr("data-poll-id")) }
        if (block.id().startsWith("poll-")) add(block.id().removePrefix("poll-"))
        form?.select("input[type=hidden][name=poll_id]")?.forEach { add(it.attr("value")) }
    }.distinct()
    val pollId = ids.singleOrNull()
    val maximum = block.visible("[data-max-choices], [data-max-responses], [data-max-selections]").firstNotNullOfOrNull {
        it.attr("data-max-choices").ifBlank { it.attr("data-max-responses") }
            .ifBlank { it.attr("data-max-selections") }.toIntOrNull()
    } ?: limit.find(block.text())?.groupValues?.get(1)?.toIntOrNull()
    val max = if (inputs.firstOrNull()?.attr("type").equals("radio", true)) 1
        else maximum?.takeIf { it > 0 }?.coerceAtMost(options.size) ?: options.size
    val vote = if (heading != null && form != null && results.isEmpty() && inputs.size == options.size &&
        ids.size <= 1 && !closed.containsMatchIn(note.orEmpty()) &&
        doc.selectFirst("html")?.attr("data-logged-in") == "true"
    ) readVote(form, inputs, pageUrl, pollId) else null
    val resultsUrl = if (results.isNotEmpty()) null else block.visible("a[href]").firstNotNullOfOrNull { link ->
        link.absUrl("href").takeIf { resultLink(it, pageUrl) }
    }
    return ThreadPoll(pageUrl, question, results.ifEmpty { options }, max, note, total, vote != null, pollId, resultsUrl) to vote
}

private fun readVote(form: Element, inputs: List<Element>, pageUrl: String, pollId: String?): Vote? {
    val target = SiteSubmission.actionUrl(pageUrl, form.absUrl("action").ifBlank { form.attr("action") }) ?: return null
    if (!SiteSubmission.isPollVote(target) || pollId != null && !id.matches(pollId)) return null
    if (target.pathSegments.first() == "polls" && pollId != target.pathSegments.getOrNull(1)) return null
    if (inputs.size < 2 || inputs.any {
            it.closest("form") !== form || it.closest("[disabled], [aria-disabled=true]") != null ||
                it.hasAttr("form") || !id.matches(it.attr("value"))
        } || inputs.distinctBy { it.attr("type") }.size != 1 ||
        inputs.distinctBy { it.attr("value") }.size != inputs.size) return null
    val name = inputs.map { it.attr("name") }.distinct().singleOrNull()?.takeIf(choiceName::matches) ?: return null
    if (form.visible("button:not([type]), button[type=submit], input[type=submit]").none {
            it.closest("[disabled], [aria-disabled=true]") == null && !it.hasAttr("formaction")
        }) return null
    val tokens = form.select("input[type=hidden][name=_xfToken]").map { it.attr("value") } +
        target.queryParameterValues("_xfToken").filterNotNull()
    val token = if (tokens.isEmpty()) form.ownerDocument()?.selectFirst("html")?.attr("data-csrf")
        else tokens.distinct().singleOrNull()
    if (token.isNullOrBlank()) return null
    return Vote(target.toString(), name, buildList {
        add("_xfToken" to token)
        if (pollId != null && (target.pathSegments.first() == "polls" || form.selectFirst("input[name=poll_id]") != null)) {
            add("poll_id" to pollId)
        }
    })
}

private fun result(row: Element): ThreadPollOption? {
    val label = row.caption(".pollResult-response, .pollResult-label, .pollResult-text, .pollResult-title") ?: return null
    // Adjacent inline vote and percentage spans may concatenate their digits in row.text().
    val figure = row.caption(".pollResult-percentage, .pollResult-percent")
        ?: row.caption(".pollResult-figure, .pollResult-votes")
    val bar = row.visible(".pollResult-bar [style], .pollResult-bar[style], .pollResult-barInner[style]").firstOrNull()
    val percent = sequenceOf(figure, row.text().removePrefix(label), bar?.attr("style"))
        .filterNotNull().firstNotNullOfOrNull {
            fraction.find(it)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()?.takeIf { v -> v in 0f..100f }
        }
    val count = row.caption(".pollResult-votes, .pollResult-voteCount, .pollResult-count")
        ?.replace(fraction, "")?.trim(' ', '(', ')', '·')?.takeIf { it.any(Char::isDigit) }
    val marked = row.hasClass("pollResult--voted") || row.hasClass("is-voted") ||
        row.selectFirst(".pollResult-voted, .fa-check, input[checked]") != null
    return ThreadPollOption(label, selected = marked, count = count, percent = percent)
}
