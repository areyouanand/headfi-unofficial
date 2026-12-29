package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.xenforo.TextSpan.Kind
import org.jsoup.nodes.Entities

/** Link destinations must be safe in both a URL tag parameter and an HTML attribute. */
internal fun forumLink(raw: String): String? {
    val value = raw.trim()
    if (!value.startsWith("https://", true) && !value.startsWith("http://", true)) return null
    if (value.any { it.isISOControl() || it.isWhitespace() || it in "[]<>\"\\" }) return null
    val url = value.toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    return url.toString().replace("'", "%27")
}

private enum class Mark(val kind: Kind, val bb: String, val html: String) {
    LINK(Kind.LINK, "URL", "a"),
    BOLD(Kind.BOLD, "B", "b"),
    ITALIC(Kind.ITALIC, "I", "i"),
    UNDERLINE(Kind.UNDERLINE, "U", "u"),
    STRIKE(Kind.STRIKETHROUGH, "S", "s"),
    CODE(Kind.CODE, "ICODE", "code")
}

private val tags = Regex(
    """\[(/?)(B|I|U|S|ICODE|URL|PLAIN|CODE|QUOTE)(?:=([^\]\[\r\n]*))?]""",
    RegexOption.IGNORE_CASE
)

private val rawUrl = Regex("""\[URL(?:=([^\]\r\n]*))?]""", RegexOption.IGNORE_CASE)

private fun String.linkArgument() = trim().removeSurrounding("\"").removeSurrounding("'")

/** A pasted, unsupported URL tag is text. Never turn its parameter into a live link. */
private fun String.safeBbCodeText() = rawUrl.replace(this) { match ->
    val url = match.groups[1]?.value?.linkArgument()
    if (url != null && forumLink(url) != null) match.value
    else "[PLAIN][[/PLAIN]" + match.value.drop(1)
}

private data class OpenMark(val mark: Mark, val offset: Int, val url: String?)

/** Read the formatting the native editor understands. Preserve unfamiliar or broken drafts. */
internal fun parseForumBody(bbCode: String): RichText {
    val text = StringBuilder()
    val spans = mutableListOf<TextSpan>()
    val stack = mutableListOf<OpenMark>()
    var cursor = 0
    var opaque: String? = null
    var depth = 0
    for (match in tags.findAll(bbCode)) {
        val name = match.groupValues[2].uppercase()
        val closing = match.groupValues[1] == "/"
        val argument = match.groups[3]?.value
        // These blocks may contain examples of tags. Keep their original source intact.
        if (opaque != null) {
            if (name == opaque) {
                depth += if (closing) -1 else 1
                if (depth == 0) opaque = null
            }
            continue
        }
        if (stack.lastOrNull()?.mark == Mark.CODE && !(closing && name == "ICODE")) continue
        val mark = Mark.entries.firstOrNull { it.bb == name }
        if (mark == null) {
            if (!closing) {
                opaque = name
                depth = 1
            }
            continue
        }
        text.append(bbCode, cursor, match.range.first)
        cursor = match.range.last + 1
        if (!closing) {
            if (argument != null && mark != Mark.LINK) return RichText(bbCode)
            if (mark == Mark.LINK && stack.any { it.mark == Mark.LINK }) return RichText(bbCode)
            val url = argument?.linkArgument()
            stack += OpenMark(mark, text.length, url)
        } else {
            val open = stack.removeLastOrNull() ?: return RichText(bbCode)
            if (argument != null || open.mark != mark || open.offset == text.length) return RichText(bbCode)
            val target = if (mark == Mark.LINK) {
                forumLink(open.url ?: text.substring(open.offset)) ?: return RichText(bbCode)
            } else null
            spans += TextSpan(open.offset, text.length, mark.kind, target)
        }
    }
    if (stack.isNotEmpty()) return RichText(bbCode)
    text.append(bbCode, cursor, bbCode.length)
    return RichText(text.toString(), spans.mergedSpans())
}

internal fun RichText.toForumBbCode(): String = renderForum(html = false)
internal fun RichText.toForumHtml(): String = renderForum(html = true)

private data class Segment(val span: TextSpan, val mark: Mark, val url: String?) {
    fun open(html: Boolean) = when {
        url != null && html -> "<a href=\"${Entities.escape(url)}\">"
        url != null -> "[URL=$url]"
        html -> "<${mark.html}>"
        else -> "[${mark.bb}]"
    }
    fun close(html: Boolean) = if (html) "</${mark.html}>" else "[/${mark.bb}]"
}

/**
 * Sweep span boundaries, closing and reopening crossing styles in a consistent
 * order. Keep links outermost so changing emphasis never splits a destination.
 */
private fun RichText.renderForum(html: Boolean): String {
    val segments = spans.mergedSpans().mapNotNull { span ->
        if (span.start < 0 || span.end > text.length || span.end <= span.start) return@mapNotNull null
        val mark = Mark.entries.first { it.kind == span.kind }
        val url = if (mark == Mark.LINK) forumLink(span.url.orEmpty()) ?: return@mapNotNull null else null
        Segment(span, mark, url)
    }
    val starts = segments.groupBy { it.span.start }
    val boundaries = (starts.keys + segments.map { it.span.end } + text.length).sorted()
    var cursor = 0
    var active = emptyList<Segment>()
    return buildString {
        for (index in boundaries) {
            val part = text.substring(cursor, index)
            append(when {
                html -> Entities.escape(part).replace("\n", "<br>")
                active.lastOrNull()?.mark == Mark.CODE -> part
                else -> part.safeBbCodeText()
            })
            cursor = index
            val next = (active.filter { it.span.end > index } + starts[index].orEmpty()).sortedBy { it.mark }
            var shared = 0
            while (shared < minOf(active.size, next.size) && next[shared] == active[shared]) shared++
            for (i in active.lastIndex downTo shared) append(active[i].close(html))
            for (i in shared until next.size) append(next[i].open(html))
            active = next
        }
    }
}
