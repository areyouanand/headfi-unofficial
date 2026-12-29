package org.headfi.app.net.xenforo

import org.headfi.app.net.xenforo.TextSpan.Kind
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

internal class SignatureHtml(val body: RichText, val canEdit: Boolean, val hasImages: Boolean) {
    override fun toString() = "SignatureHtml(redacted)"
}

/** Read the decoded signature_html field locally. Never load resources from the signature. */
internal fun parseSignatureHtml(html: String): SignatureHtml =
    SignatureReader().read(Jsoup.parseBodyFragment(html, XenForoUrls.HOME).body())

private val signatureTags = setOf(
    "p", "div", "br", "span", "b", "strong", "i", "em", "u", "s", "strike", "del", "code", "a"
)
private val entirelyExcluded = setOf(
    "script", "style", "link", "meta", "base", "template", "noscript", "form", "textarea", "input",
    "select", "button", "iframe", "object", "embed", "svg", "math", "picture", "img", "video", "audio"
)

private class SignatureReader {
    private val text = StringBuilder()
    private val spans = mutableListOf<TextSpan>()
    private var editable = true
    private var pendingBreak = false

    fun read(root: Element): SignatureHtml {
        val images = root.selectFirst("img, picture, svg") != null ||
            root.select("[style]").any { it.attr("style").contains("url(", ignoreCase = true) }
        children(root, emptySet(), null, 0)
        return SignatureHtml(RichText(text.toString(), spans.mergedSpans()), editable && !images, images)
    }

    private fun children(parent: Element, styles: Set<Kind>, link: String?, depth: Int) {
        // An empty Froala paragraph contains one placeholder break.
        val placeholder = (parent.normalName() == "p" || parent.normalName() == "div" || depth == 0) &&
            parent.childNodeSize() == 1 && parent.childNode(0).nodeName() == "br"
        for (node in parent.childNodes()) {
            when (node) {
                is TextNode -> {
                    val value = node.wholeText
                    if (value.isBlank() && '\n' in value && node.nextToBlock()) continue
                    if (pendingBreak) newLine()
                    val start = text.length
                    text.append(value)
                    if (text.length == start) continue
                    for (kind in styles) spans += TextSpan(start, text.length, kind)
                    if (link != null) spans += TextSpan(start, text.length, Kind.LINK, link)
                }
                is Element -> {
                    if (placeholder && node.attributesSize() == 0) continue
                    visit(node, styles, link, depth + 1)
                }
                else -> editable = false
            }
        }
    }

    private fun Node.nextToBlock() = (previousSibling() as? Element)?.isBlock == true ||
        (nextSibling() as? Element)?.isBlock == true

    private fun newLine() {
        text.append('\n')
        pendingBreak = false
    }

    private fun visit(node: Element, inherited: Set<Kind>, parentUrl: String?, depth: Int) {
        val name = node.normalName()
        if (depth > 64 || name in entirelyExcluded || node.hasAttr("hidden") || node.attr("aria-hidden") == "true") {
            editable = false
            return
        }
        // Only controls reproducible by RichText.toForumHtml may be submitted natively.
        // Unsupported markup still contributes its safe text to the preview.
        if (name !in signatureTags || node.attributes().any {
                it.key != "style" && !(name == "a" && it.key == "href")
            }) editable = false
        val styles = inherited.toMutableSet()
        when (name) {
            "b", "strong" -> styles += Kind.BOLD
            "i", "em" -> styles += Kind.ITALIC
            "u" -> styles += Kind.UNDERLINE
            "s", "strike", "del" -> styles += Kind.STRIKETHROUGH
            "code" -> styles += Kind.CODE
        }
        if (node.hasAttr("style") && !style(node.attr("style"), styles)) return
        if (name == "br") {
            newLine()
            return
        }
        val url = if (name == "a") {
            val href = node.attr("href")
            val absolute = forumLink(href)
            if (absolute == null || parentUrl != null) editable = false
            absolute ?: if (href.startsWith('/') && !href.startsWith("//")) forumLink(XenForoUrls.BASE + href) else null
        } else parentUrl
        if (node.isBlock && (pendingBreak || text.isNotEmpty() && text.last() != '\n')) newLine()
        val start = text.length
        children(node, styles, url, depth)
        if (name == "a" && text.length == start) editable = false
        if (node.isBlock) pendingBreak = text.length == start || text.last() != '\n'
    }

    /** Recognize only the inline CSS equivalents of toolbar marks. No CSS is rendered. */
    private fun style(source: String, styles: MutableSet<Kind>): Boolean {
        for (declaration in source.lowercase().split(';')) {
            if (declaration.isBlank()) continue
            val key = declaration.substringBefore(':').trim()
            val value = declaration.substringAfter(':', "").trim()
            when {
                key == "font-weight" && value in setOf("bold", "700") -> styles += Kind.BOLD
                key == "font-style" && value == "italic" -> styles += Kind.ITALIC
                key == "text-decoration" || key == "text-decoration-line" ->
                    for (token in value.split(Regex("""\s+"""))) when (token) {
                        "underline" -> styles += Kind.UNDERLINE
                        "line-through" -> styles += Kind.STRIKETHROUGH
                        else -> editable = false
                    }
                else -> {
                    editable = false
                    if (key == "display" && value.startsWith("none") ||
                        key == "visibility" && value.startsWith("hidden")) return false
                }
            }
        }
        return true
    }
}
