package org.headfi.app.net.xenforo

import org.headfi.app.net.xenforo.TextSpan.Kind

/** Ranges use the same UTF-16, exclusive-end offsets as Compose's text field. */
private fun String.splitsPair(at: Int) =
    at in 1 until length && this[at - 1].isHighSurrogate() && this[at].isLowSurrogate()

private inline fun <T> RichText.selection(a: Int, b: Int, block: (Int, Int) -> T): T {
    val start = minOf(a, b).coerceIn(0, text.length)
    val end = maxOf(a, b).coerceIn(0, text.length)
    return block(if (text.splitsPair(start)) start - 1 else start,
        if (text.splitsPair(end)) end + 1 else end)
}

/** Merge adjacent fragments so typing never accumulates one span per keystroke. */
internal fun List<TextSpan>.mergedSpans(): List<TextSpan> {
    if (size < 2) return this
    val result = mutableListOf<TextSpan>()
    for (span in sortedWith(compareBy({ it.kind }, { it.start }))) {
        val last = result.lastOrNull()
        if (last != null && last.kind == span.kind && last.url == span.url && last.end >= span.start) {
            result[result.lastIndex] = last.copy(end = maxOf(last.end, span.end))
        } else {
            result += span
        }
    }
    return result.sortedBy { it.start }
}

private fun TextSpan.covers(from: Int, to: Int): Boolean = when {
    from != to -> start <= from && end >= to
    // Typing after a link must not accidentally extend the link target.
    kind == Kind.LINK -> start < from && end > from
    else -> (start < from || from == 0 && start == 0) && end >= from
}

internal fun RichText.activeStyles(start: Int, end: Int): Set<Kind> = selection(start, end) { from, to ->
    spans.filter { it.covers(from, to) }.mapTo(mutableSetOf()) { it.kind }
}

/** Preserve both sides of a removed range. A replacement moves the right half by delta. */
private fun RichText.cut(from: Int, to: Int, delta: Int = 0, kind: Kind? = null) = buildList {
    for (span in spans) {
        if (kind != null && span.kind != kind) {
            add(span)
            continue
        }
        if (span.start < from) add(span.copy(end = minOf(span.end, from)))
        if (span.end > to) add(span.copy(start = maxOf(span.start, to) + delta, end = span.end + delta))
    }
}

internal fun RichText.clearStyles(start: Int, end: Int): RichText = selection(start, end) { from, to ->
    if (from == to) this else copy(spans = cut(from, to))
}

/** A URL sets or replaces the target. Passing no URL unlinks the selected text. */
internal fun RichText.toggleStyle(start: Int, end: Int, kind: Kind, url: String? = null): RichText =
    selection(start, end) { from, to ->
        if (from == to) return this
        val target = if (kind == Kind.LINK && url != null) forumLink(url) ?: return this else null
        val enable = if (kind == Kind.LINK) target != null else kind !in activeStyles(from, to)
        val remainder = cut(from, to, kind = kind)
        val updated = if (enable) remainder + TextSpan(from, to, kind, target) else remainder
        copy(spans = updated.mergedSpans())
    }

/**
 * A keyboard sends the whole string and can replace text outside the previous
 * selection (autocorrect, composition, backspace). Prefer a matching selection,
 * then isolate the changed range nearest the caret, including repeated letters.
 */
internal fun RichText.editBody(
    newText: String, selectionStart: Int, selectionEnd: Int, typing: Set<Kind>? = null
): RichText = selection(selectionStart, selectionEnd) { from, to ->
    if (newText == text) return this
    if (spans.isEmpty() && typing.isNullOrEmpty()) return RichText(newText)
    val delta = newText.length - text.length
    var start = from
    var suffix = text.length - to
    if (to + delta < start || !text.regionMatches(0, newText, 0, start) ||
        !text.regionMatches(to, newText, to + delta, suffix)
    ) {
        val common = minOf(text.length, newText.length)
        var prefix = 0
        while (prefix < common && text[prefix] == newText[prefix]) prefix++
        suffix = 0
        while (suffix < common && text[text.lastIndex - suffix] == newText[newText.lastIndex - suffix]) suffix++
        start = minOf(prefix, maxOf(common - suffix, from + minOf(delta, 0)))
        suffix = minOf(suffix, common - start)
        if (text.splitsPair(start) || newText.splitsPair(start)) start--
        if (text.splitsPair(text.length - suffix) || newText.splitsPair(newText.length - suffix)) suffix--
    }
    val oldEnd = text.length - suffix
    val newEnd = newText.length - suffix
    val ranges = cut(start, oldEnd, delta).toMutableList()
    if (newEnd > start) {
        val styles = typing ?: activeStyles(start, oldEnd)
        for (kind in styles) {
            val link = if (kind == Kind.LINK) {
                spans.firstOrNull { it.kind == kind && it.covers(start, oldEnd) }?.url ?: continue
            } else null
            ranges += TextSpan(start, newEnd, kind, link)
        }
    }
    RichText(newText, ranges.mergedSpans())
}
