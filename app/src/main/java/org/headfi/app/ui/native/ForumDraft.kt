package org.headfi.app.ui.native

import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.headfi.app.net.xenforo.*
import org.headfi.app.net.xenforo.TextSpan.Kind
import org.jsoup.nodes.Entities

/** The source quote keeps the site's post and member IDs, even when the preview is collapsed. */
internal data class ForumQuote(
    val source: String, val author: String, val content: RichText, val attachments: Int, val postId: Int? = null
) {
    override fun toString() = "ForumQuote(redacted)"
}

private val quoteTag = Regex("""\[(/?)QUOTE(?:=([^\]\r\n]*))?]""", RegexOption.IGNORE_CASE)
private val quoteOrLiteral = Regex("""\[(/?)(QUOTE|PLAIN|CODE|ICODE)(?:=[^\]\r\n]*)?]""", RegexOption.IGNORE_CASE)
private val postReference = Regex("""(?:^|,)\s*post:\s*(\d+)\s*(?=,|$)""", RegexOption.IGNORE_CASE)
private val attribution = Regex(""",\s*(?:post|member):\s*\d+""", RegexOption.IGNORE_CASE)
private val quotedMedia = Regex(
    """\[(ATTACH|IMG|MEDIA)(?:[= ][^\]\r\n]*)?][^\[]*\[/\1]""", RegexOption.IGNORE_CASE
)
private val emptyLink = Regex("""\[URL(?:=[^\]\r\n]*)?]\s*\[/URL]""", RegexOption.IGNORE_CASE)
private val extraBreaks = Regex("""(?:\r?\n[ \t]*){3,}""")

/** Collapse embedded media only in the excerpt. Keep the exact source for posting. */
private fun quotePreview(source: String, metadata: String, excerpt: String): ForumQuote {
    val author = metadata.take(attribution.find(metadata)?.range?.first ?: metadata.length).trim().ifBlank { "Quoted post" }
    val id = postReference.find(metadata)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }
    var count = 0
    val text = quotedMedia.replace(excerpt) {
        count++
        " "
    }.replace(emptyLink, "").replace(extraBreaks, "\n\n").trim()
    val fallback = if (count == 1) "One attachment" else "$count attachments"
    val content = if (text.isEmpty() && count > 0) RichText(fallback) else parseForumBody(text)
    return ForumQuote(source, author, content, count, id)
}

/** Read exactly one leading block. Nested quotes stay with the post that contains them. */
private fun quoteAt(input: String, start: Int): ForumQuote? {
    val opening = quoteTag.matchAt(input, start) ?: return null
    if (opening.groupValues[1].isNotEmpty()) return null
    val bodyStart = opening.range.last + 1
    var depth = 1
    var literal: String? = null
    for (tag in quoteOrLiteral.findAll(input, bodyStart)) {
        val closing = tag.groupValues[1].isNotEmpty()
        val name = tag.groupValues[2].uppercase()
        if (literal != null) {
            if (closing && name == literal) literal = null
        } else if (name != "QUOTE") {
            if (!closing) literal = name
        } else {
            depth += if (closing) -1 else 1
            if (depth != 0) continue
            val excerpt = input.substring(bodyStart, tag.range.first)
            if (excerpt.isBlank()) return null
            return quotePreview(
                input.substring(start, tag.range.last + 1), opening.groupValues[2].trim().trim('"', '\''),
                excerpt.replace(quoteTag, "")
            )
        }
    }
    return null
}

internal class ForumDocument(val quotes: List<ForumQuote>, val body: RichText)

private fun parseDocument(source: String, firstOnly: Boolean = false): ForumDocument {
    val quotes = mutableListOf<ForumQuote>()
    var offset = 0
    while (offset < source.length) {
        var start = offset
        while (start < source.length && source[start].isWhitespace()) start++
        val quote = quoteAt(source, start) ?: break
        quotes += quote
        offset = start + quote.source.length
        // Consume only the quote separator. Preserve indentation and extra blank lines in the draft.
        repeat(2) {
            if (source.startsWith("\r\n", offset)) offset += 2
            else if (source.getOrNull(offset) == '\n') offset++
        }
        if (firstOnly) break
    }
    return ForumDocument(quotes, parseForumBody(source.substring(offset)))
}

internal fun splitForumQuote(source: String): Pair<ForumQuote?, RichText> =
    parseDocument(source, firstOnly = true).let { it.quotes.firstOrNull() to it.body }

/** History and selection stay in memory. Only the document is needed for draft restoration. */
internal open class RichDraft(initial: ForumDocument) {
    constructor(initial: Pair<ForumQuote?, RichText>) : this(ForumDocument(listOfNotNull(initial.first), initial.second))

    private class Frame(val body: RichText, val quotes: List<ForumQuote>, val input: TextFieldValue)
    private var frame by mutableStateOf(Frame(initial.body, initial.quotes,
        TextFieldValue(initial.body.text, TextRange(initial.body.text.length))))
    private val undoStack = mutableStateListOf<Frame>()
    private val redoStack = mutableStateListOf<Frame>()
    private var typing by mutableStateOf<Set<Kind>?>(null)
    val body get() = frame.body
    val quotes get() = frame.quotes
    val quote get() = quotes.firstOrNull()
    val input get() = frame.input
    val selectedText get() = body.text.substring(input.selection.min, input.selection.max)
    val styles get() = typing ?: body.activeStyles(input.selection.start, input.selection.end)
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    private fun change(next: Frame) {
        if (undoStack.size >= 60) undoStack.removeAt(0)
        undoStack.add(frame)
        redoStack.clear()
        frame = next
    }

    private fun restore(from: MutableList<Frame>, to: MutableList<Frame>) {
        if (from.isEmpty()) return
        to.add(frame)
        val old = from.removeAt(from.lastIndex)
        frame = Frame(old.body, old.quotes, old.input.copy(composition = null))
        typing = null
    }

    fun undo() = restore(undoStack, redoStack)
    fun redo() = restore(redoStack, undoStack)
    fun removeQuote() = removeQuote(0)

    fun removeQuote(index: Int) {
        if (index !in quotes.indices) return
        change(Frame(body, quotes.toMutableList().apply { removeAt(index) }, input))
    }

    fun moveQuote(from: Int, to: Int) {
        if (from !in quotes.indices || to !in quotes.indices || from == to) return
        change(Frame(body, quotes.toMutableList().apply { add(to, removeAt(from)) }, input))
    }

    /** Never append a server-side draft that might follow the requested quote. */
    fun addQuote(source: String): Boolean {
        val next = quoteAt(source.trimStart(), 0) ?: return false
        if (quotes.any { it.source == next.source || next.postId != null && it.postId == next.postId }) return false
        change(Frame(body, quotes + next, input))
        return true
    }

    /** Dropping a photo removes all of its placeholders in one undoable operation. */
    fun removeToken(token: String): Boolean {
        if (token.isEmpty() || token !in body.text) return false
        var edited = body
        var range = input.selection
        var start = edited.text.lastIndexOf(token)
        while (start >= 0) {
            val end = start + token.length
            fun shift(index: Int) = index - (index - start).coerceIn(0, token.length)
            range = TextRange(shift(range.start), shift(range.end))
            edited = edited.editBody(edited.text.removeRange(start, end), start, end)
            start = edited.text.lastIndexOf(token, start - 1)
        }
        change(Frame(edited, quotes, TextFieldValue(edited.text, range)))
        return true
    }

    open fun update(next: TextFieldValue) {
        val selection = input.selection
        if (next.text == body.text) {
            if (next.selection != selection) typing = null
            frame = Frame(body, quotes, next)
        } else {
            val edited = body.editBody(next.text, selection.start, selection.end, typing)
            change(Frame(edited, quotes, next))
        }
    }

    fun toggle(kind: Kind) {
        val range = input.selection
        if (range.collapsed) {
            typing = if (kind in styles) styles - kind else styles + kind
        } else {
            typing = null
            change(Frame(body.toggleStyle(range.start, range.end, kind), quotes, input.copy(composition = null)))
        }
    }

    fun clear() {
        val range = input.selection
        if (range.collapsed) typing = emptySet()
        else {
            change(Frame(body.clearStyles(range.start, range.end), quotes, input.copy(composition = null)))
            typing = null
        }
    }

    fun insert(label: String, link: String? = null) {
        val range = input.selection
        val text = body.text.replaceRange(range.min, range.max, label)
        var edited = body.editBody(text, range.start, range.end, typing)
        val end = range.min + label.length
        if (link != null) edited = edited.toggleStyle(range.min, end, Kind.LINK, link)
        change(Frame(edited, quotes, TextFieldValue(text, TextRange(end))))
    }

    fun mention(name: String) {
        val before = body.text.take(input.selection.min)
        val space = if (before.isEmpty() || before.last().isWhitespace()) "" else " "
        insert(space + "@" + name.trim().trimStart('@') + " ")
    }

}

internal class ForumDraft(val form: SiteForm, restoredBody: String? = null) :
    RichDraft(parseDocument(restoredBody ?: form.fields.first { it.isReplyBody && it.editor }.value)) {
    val editor = form.fields.indexOfFirst { it.isReplyBody && it.editor }
    private val field = form.fields[editor]
    private val original = form.initial(emptyMap())
    private val server = if (restoredBody == null) ForumDocument(quotes, body) else parseDocument(field.value)
    var fields by mutableStateOf(original)
        private set
    val hasDraft get() = body.text.isNotBlank() || quotes.isNotEmpty() || fields != original
    val hasChanges get() = server.body != body || server.quotes != quotes || fields != original
    val limit get() = field.limit

    override fun update(next: TextFieldValue) {
        // The visible photo chip represents a longer opaque token. Backspace or
        // forward delete inside it must not leave a partial token in the post.
        if (next.selection.collapsed && body.text.length == next.text.length + 1) {
            val at = next.selection.start
            val chip = photoMarker.findAll(body.text).firstOrNull { at in it.range }
            if (chip != null && body.text.removeRange(at, at + 1) == next.text && removeToken(chip.value)) return
        }
        super.update(next)
    }

    fun option(index: Int, values: List<String>) {
        val control = form.fields.getOrNull(index) ?: return
        // A restored option cannot overwrite the new form's token, uploader or hidden fallbacks.
        if (index == editor || control.hidden || control.file || control.readOnly) return
        fields = fields.toMutableList().also { it[index] = values.toList() }
    }

    private val prefix get() = if (quotes.isEmpty()) "" else
        quotes.joinToString(separator = "\n\n", postfix = "\n\n") { it.source }
    fun asBbCode(): String = prefix + body.toForumBbCode()

    /** Use XenForo's textarea encoding, and keep hidden fields and repeated options in DOM order. */
    private fun encoded(): String = if (field.name == "message_html") {
        Entities.escape(prefix).replace("\n", "<br>") + body.toForumHtml()
    } else asBbCode()

    private fun values(message: String) = fields.toMutableList().also { it[editor] = listOf(message) }

    fun validate(files: Set<Int> = emptySet()): Map<Int, String> {
        val data = values(encoded())
        val create = ForumWriteParser.isCreate(form.sourceUrl)
        return buildMap {
            putAll(form.validate(data, files))
            if (create) {
                form.fields.forEachIndexed { index, control ->
                    if (control.hidden || control.readOnly || !form.active(index, data)) return@forEachIndexed
                    if (control.name == "title" && data[index].none { it.isNotBlank() }) put(index, "Enter a thread title.")
                    if (control.name == "prefix_id" && control.required && data[index].none { it.isNotBlank() && it != "0" }) {
                        put(index, "Choose a prefix.")
                    }
                }
                putAll(ForumWriteParser.validatePoll(form, data))
            }
            if (body.text.isBlank()) put(editor, when {
                create -> "Write your opening post."
                ForumWriteParser.isEdit(form.sourceUrl) -> "Your post cannot be empty."
                else -> "Write a reply before posting."
            })
        }
    }

    fun entries(): List<Pair<String, String>> {
        val message = encoded()
        val entries = form.entries(values(message), form.primary)
        // SiteForm escapes plain text for generic editors. This editor already produced safe HTML.
        return if (field.name != "message_html") entries else entries.map {
            if (it.first == field.name) it.first to message else it
        }
    }
}
