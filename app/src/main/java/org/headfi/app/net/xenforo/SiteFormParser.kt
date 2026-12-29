package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.SiteSubmission
import org.headfi.app.webview.SiteLinks
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

data class SiteFormPage(
    val title: String,
    val form: SiteForm?,
    val categories: List<SiteOption> = emptyList(),
    val notice: String? = null
)

/** The server is authoritative for destinations, CSRF, options and the field names.
 * Site markup embedded in a post or signature cannot supply an editor. */
object SiteFormParser {
    internal const val EXISTING_HTML = "This form includes an existing rich text document. Use Head-Fi to preserve its formatting."
    internal val signatureNames = setOf("signature", "signature_html", "message", "message_html")
    private const val SIGNATURE_PATH = "/account/signature"
    private val saveLabels = setOf("save", "save changes", "save signature", "update signature", "update", "submit")
    private const val USER_MARKUP = ".bbWrapper, .message-signature, .message-userContent, .js-userContent, " +
        ".profilePost-body, .fr-element, blockquote, template, .p-nav, .p-header, .p-footer"
    internal const val USER_CONTENT = "$USER_MARKUP, .message-body"
    private const val CHROME = "$USER_CONTENT, .notice, .notices, .p-notices, .p-body-sidebar, .js-pwaInstallPrompt, " +
        ".pwaInstallPrompt, .pwaInstall, noscript, [hidden], [aria-hidden=true]"
    private const val REPLY_EXCLUSIONS = ".message--post, .message--conversationMessage, .p-body-sidebar"
    private val categoryAction = Regex("""/(add|post|create|submit|add-listing|post-listing)(?:/|$)""")
    private val unsafeValue = Regex("""password|passkey|authenticator|payment|credit_card""", RegexOption.IGNORE_CASE)
    private val multiSpace = Regex("""\s+""")

    fun parse(html: String, baseUrl: String): SiteForm =
        page(html, baseUrl).form ?: throw XenForoParseException("No supported Head-Fi form")

    fun page(html: String, baseUrl: String, requestedUrl: String = baseUrl): SiteFormPage {
        if (!SiteLinks.isSite(baseUrl)) throw XenForoParseException("Unknown form origin")
        val target = XenForoUrls.pathOf(baseUrl).trimEnd('/')
        if (XenForoUrls.pathOf(requestedUrl).trimEnd('/') == SIGNATURE_PATH && target != SIGNATURE_PATH) {
            return SiteFormPage("Signature", null)
        }
        val document = Jsoup.parse(html, baseUrl)
        // A PWA install overlay can appear before the real page and contain
        // its own headings, notices and controls. Selector lists use DOM order.
        val main = document.select(".p-body-pageContent").firstOrNull { it.closest(CHROME) == null }
            ?: document.selectFirst("main") ?: document
        val pageTitle = fixedTitle(target) ?: document.pageHeading()
        val forms = main.select("form").filter { it.closest(CHROME) == null }.mapNotNull(::from)
        val best = forms.maxByOrNull { candidate ->
            val path = XenForoUrls.pathOf(candidate.action).trimEnd('/')
            when {
                path == target -> 6
                target.substringBeforeLast('/') == path.substringBeforeLast('/') && candidate.post -> 5
                candidate.post -> 4
                candidate.fields.any { it.type == "select" || it.type == "radio" } -> 2
                else -> 1
            }
        }
        val choices = if (target.startsWith("/classifieds")) main.select("a[href]")
            .asSequence().filter { it.closest(USER_CONTENT) == null }
            .mapNotNull { link ->
                val url = resolve(baseUrl, link.attr("href")) ?: return@mapNotNull null
                val path = XenForoUrls.pathOf(url)
                if (!path.startsWith("/classifieds/") || !categoryAction.containsMatchIn(path) ||
                    url == baseUrl || !SiteSubmission.isSupportedAction(url)
                ) return@mapNotNull null
                val label = link.labelText() ?: return@mapNotNull null
                SiteOption(url, label)
            }.distinctBy { it.value }.toList() else emptyList()
        val form = best?.takeUnless { choices.isNotEmpty() && !it.post && it.fields.none { f ->
            f.name.contains("category") || f.name.contains("node")
        } }
        val notice = main.select(".blockMessage--error, .blockMessage--warning, .blockMessage--important, .blockMessage")
            .firstNotNullOfOrNull { node ->
                if (node.closest(".overlay, .overlay-content") == null) node.pageText() else null
            }
        return SiteFormPage(
            pageTitle ?: form?.title ?: if (choices.isNotEmpty()) "Choose a category" else "Head-Fi",
            form, if (form == null) choices else emptyList(), notice
        )
    }

    private enum class Editor { GENERAL, REPLY, WRITE }

    fun from(form: Element): SiteForm? = extract(form, Editor.GENERAL)

    internal fun fromForumReply(form: Element): SiteForm? = extract(form, Editor.REPLY)

    internal fun fromForumWrite(form: Element): SiteForm? = extract(form, Editor.WRITE)

    private fun extract(form: Element, editor: Editor): SiteForm? {
        if (form.normalName() != "form") return null
        // Some skins wrap the quick editor itself in .message-body. Relax only
        // that wrapper, and never within an actual post, signature or quote.
        val excluded = when {
            editor == Editor.GENERAL -> USER_CONTENT
            editor == Editor.WRITE -> "$USER_CONTENT, $REPLY_EXCLUSIONS"
            form.hasClass("js-quickReply") || form.attr("data-xf-init").split(' ').contains("quick-reply") ||
                form.closest(".message--quickReply") != null ||
                form.selectFirst(".message--quickReply") != null -> "$USER_MARKUP, $REPLY_EXCLUSIONS"
            else -> "$USER_CONTENT, $REPLY_EXCLUSIONS"
        }
        if (form.closest(excluded) != null) return null
        val document = form.ownerDocument()
        val source = document?.location()?.ifBlank { null } ?: form.baseUri()
        if (!SiteLinks.isSite(source)) return null
        val sourcePath = XenForoUrls.pathOf(source).trimEnd('/')
        val signature = sourcePath == SIGNATURE_PATH
        if ((signature || editor == Editor.WRITE) && form.closest(CHROME) != null) return null
        val action = resolve(source, form.attr("action")) ?: return null
        val post = form.attr("method").equals("post", true)
        if (!permitted(source, action, post, editor)) return null
        val fields = mutableListOf<SiteField>()
        val submitters = mutableListOf<SiteSubmit>()
        var warning: String? = null
        val labels = form.select("label[for]").associateBy { it.attr("for") }
        val candidates = form.select("input, button, select, textarea").filter { input ->
            input.closest("form") === form && input.closest(excluded) == null &&
                !input.hasAttr("disabled") && input.closest("fieldset[disabled]") == null &&
                (!input.hasAttr("form") || input.attr("form") == form.id())
        }
        // XenForo renders two versions of one editor. The explicit noscript
        // version carries the original BBCode (including the quoted post ID).
        // Don't mix that payload with the HTML or accept other fallback controls.
        val primaryControls = candidates.filter { it.closest("noscript") == null }
        val htmlBody = primaryControls.singleOrNull { it.normalName() == "textarea" && it.attr("name") == "message_html" }
        val bbBody = if (editor != Editor.GENERAL && htmlBody != null && !htmlBody.hasAttr("readonly") &&
            htmlBody.conditions(form, primaryControls).isEmpty()) {
            candidates.singleOrNull {
                it.normalName() == "textarea" && it.attr("name") == "message" && it.closest("noscript") != null &&
                    (it.wholeText().isNotBlank() || htmlBody.wholeText().isBlank())
            }
        } else null
        val controls = if (bbBody == null) primaryControls else primaryControls.map { if (it === htmlBody) bbBody else it }
        val uploader = form.select("[data-upload-url], [data-upload-target], [data-action], a[href*='/attachments/upload']")
            .asSequence().filter { it.closest(excluded) == null && it.closest("noscript") == null }
            .mapNotNull { node ->
                listOf("data-upload-url", "data-upload-target", "data-action", "href").firstNotNullOfOrNull { key ->
                    val value = node.attr(key).takeIf { it.isNotBlank() } ?: return@firstNotNullOfOrNull null
                    resolve(source, value)?.takeIf {
                        val path = XenForoUrls.pathOf(it).trimEnd('/')
                        path == "/attachments/upload" || path == "/attachments/do-upload"
                    }
                }
            }.firstOrNull()
        for (input in controls) {
            val name = input.attr("name")
            val type = if (name == "_xfToken") "hidden" else input.kind()
            if (type == "submit" || type == "image") {
                val label = input.labelText() ?: input.attr("value").ifBlank { input.attr("title") }
                if (label.equals("preview", true) || input.hasClass("js-previewButton")) continue
                val override = input.attr("formaction").takeIf { it.isNotBlank() }
                val destination = if (override == null) null else resolve(source, override) ?: continue
                val method = input.attr("formmethod").ifBlank { null }?.equals("post", true)
                if (!permitted(source, destination ?: action, method ?: post, editor)) continue
                submitters += SiteSubmit(label.ifBlank { if (post) "Submit" else "Continue" },
                    name, input.attr("value"), destination, method)
                continue
            }
            if (type == "file" && uploader != null) continue
            if (type == "button" || type == "reset" || name.isBlank()) continue
            if (type == "password" || unsafeValue.containsMatchIn(name)) return null
            if (name == "_xfToken" && (!post || fields.any { it.name == name })) continue
            if (type == "radio" && fields.any { it.name == name && it.type == type }) continue
            val condition = input.conditions(form, controls)
            val label = input.label(labels, type, name)
            val required = input.hasAttr("required") || input.attr("aria-required") == "true"
            val options = when (type) {
                "select" -> input.select("option").filter {
                    !it.hasAttr("disabled") && it.closest("optgroup[disabled]") == null
                }
                "radio" -> controls.filter { it.kind() == "radio" && it.attr("name") == name }
                "checkbox" -> listOf(input)
                else -> emptyList()
            }
            val choices = options.map { option ->
                SiteOption(option.optionValue(), if (type == "select") option.text()
                    else option.label(labels, "checkbox", option.optionValue()))
            }
            val multiple = input.hasAttr("multiple")
            val values = when (type) {
                "select" -> options.filter { it.hasAttr("selected") }.map { it.optionValue() }
                    .ifEmpty { if (multiple) emptyList() else choices.take(1).map { it.value } }
                "radio", "checkbox" -> options.filter { it.hasAttr("checked") }.map { it.optionValue() }
                "file" -> emptyList()
                "textarea" -> listOf(input.wholeText())
                else -> listOf(input.attr("value"))
            }
            if (type == "select" && choices.isEmpty() && required) {
                warning = "Head-Fi needs to load more choices for this form."
            }
            if (type == "textarea" && name.endsWith("_html") && input.wholeText().contains('<')) {
                if (warning == null) warning = EXISTING_HTML
            }
            val hint = input.attr("placeholder").ifBlank { input.closest(".formRow")?.selectFirst(".formRow-explain")
                ?.labelText().orEmpty() }.takeIf { it.isNotBlank() && it != label }
            fields += SiteField(
                name, label, type, values, choices, required || options.any { it.hasAttr("required") },
                multiple, hint, condition, input.hasAttr("readonly"),
                input.attr("maxlength").toIntOrNull()?.takeIf { it > 0 },
                input.attr("accept").split(',').map(String::trim).filter { it.contains('/') },
                input.attr("minlength").toIntOrNull()?.takeIf { it > 0 },
                input.attr("min").takeIf { it.isNotEmpty() },
                input.attr("max").takeIf { it.isNotEmpty() }
            )
        }

        if (post && fields.none { it.name == "_xfToken" && it.value.isNotBlank() }) {
            val token = document?.selectFirst("html[data-csrf]")?.attr("data-csrf")?.takeIf(String::isNotBlank)
            if (token != null) {
                fields.removeAll { it.name == "_xfToken" }
                fields.add(SiteField("_xfToken", "", "hidden", listOf(token)))
            } else if (!SiteSubmission.isPublicQuery(action)) {
                warning = "This form has no session token. Refresh it or continue on Head-Fi."
            }
        }
        if (uploader != null) {
            val input = controls.firstOrNull { it.kind() == "file" }
            val name = input?.attr("name")?.takeIf(String::isNotBlank) ?: "upload"
            fields += SiteField(name, "Attachments", "file", multiple = true, required = input?.hasAttr("required") == true,
                accept = input?.attr("accept").orEmpty().split(',').map(String::trim).filter { it.contains('/') })
        }
        if (fields.none { !it.hidden } && submitters.isEmpty()) return null
        if (submitters.isEmpty()) {
            if (signature || editor != Editor.GENERAL || controls.any { it.kind() == "submit" }) return null
            submitters += SiteSubmit(if (post) "Submit" else "Continue")
        }
        if (form.selectFirst(".g-recaptcha, .cf-turnstile, [data-xf-init*=captcha]") != null) {
            warning = "Complete the verification for this form on Head-Fi."
        }
        if (signature) {
            // A matching path alone is insufficient. Preview forms, disabled
            // editors and adjacent account settings must never be submitted.
            val body = fields.singleOrNull { !it.hidden } ?: return null
            if (!body.editor || body.name !in signatureNames || body.readOnly || body.conditions.isNotEmpty()) return null
            val save = submitters.firstOrNull {
                it.label.lowercase() in saveLabels && it.name !in signatureNames &&
                    !it.name.contains("preview", true) && !it.value.contains("preview", true)
            } ?: return null
            fields.removeAll { it.hidden && it.name in signatureNames }
            submitters.clear()
            submitters += save
        }
        val title = fixedTitle(sourcePath)
            ?: form.select(".block-header, .overlay-title, legend").firstNotNullOfOrNull { it.pageText() }
            ?: document?.pageHeading()
            ?: (form.closest(".overlay") ?: form.closest(".overlay-content"))?.selectFirst(".overlay-title")?.pageText()
            ?: submitters.first().label
        val help = form.select(".blockMessage, .block-row--explain, .block-row--minor, .formRow-explain")
            .firstNotNullOfOrNull { it.pageText() }
            ?.takeIf { text -> fields.none { it.hint == text } }
            ?: if (fields.all { it.hidden }) {
                form.selectFirst(".block-row, p")?.labelText()
            } else null
        return SiteForm(action, title, fields, submitters.distinct(), post, source, help, uploader, warning)
    }

    private fun permitted(source: String, url: String, post: Boolean, editor: Editor): Boolean {
        if (!SiteLinks.isSite(url)) return false
        val path = XenForoUrls.pathOf(url)
        val toSignature = path.trimEnd('/') == SIGNATURE_PATH
        val fromSignature = XenForoUrls.pathOf(source).trimEnd('/') == SIGNATURE_PATH
        if (fromSignature || toSignature) {
            return editor == Editor.GENERAL && post && fromSignature && toSignature && SiteSubmission.isSupportedAction(url)
        }
        if (editor != Editor.GENERAL) {
            if (!post) return false
            val target = SiteSubmission.actionUrl(source, url) ?: return false
            return if (editor == Editor.REPLY) SiteSubmission.isThreadReply(target)
            else SiteSubmission.isCreateThread(target) || SiteSubmission.isEditPost(target)
        }
        // Forum posts and votes require their own signed-in page and matching resource.
        if (path.substringAfter('/').substringBefore('/') in setOf("threads", "forums", "posts", "polls")) return false
        return SiteSubmission.isSupportedAction(url) || (!post && path.startsWith("/search/"))
    }

    private fun resolve(source: String, raw: String): String? {
        val url = source.toHttpUrlOrNull()?.resolve(raw.trim()) ?: return null
        return url.toString().takeIf(SiteLinks::isSite)
    }

    private fun Element.kind() = when (normalName()) {
        "input" -> attr("type").lowercase().ifBlank { "text" }
        "button" -> attr("type").lowercase().ifBlank { "submit" }
        else -> normalName()
    }

    private fun Element.optionValue() = when {
        hasAttr("value") -> attr("value")
        normalName() == "option" -> text()
        else -> "on"
    }

    private fun Element.labelText() = text().trim().replace(multiSpace, " ").take(480).ifBlank { null }

    private fun fixedTitle(path: String) = when (path) {
        SIGNATURE_PATH -> "Signature"
        "/classifieds/filters" -> "Filter listings"
        else -> null
    }

    private fun Element.pageText(): String? {
        if (closest(CHROME) != null) return null
        return labelText()?.takeUnless {
            it.startsWith("How to install the app", true) || it.equals("Install the app", true) ||
                it.equals("Head-Fi", true) || it.equals("Headphone Reviews and Discussion - Head-Fi.org", true)
        }
    }

    private fun Document.pageHeading(): String? {
        val headers = select("h1").filter {
            it.closest(".overlay, .overlay-content, .overlay-title, .blockMessage, .blockStatus, " +
                ".blockMessage--warning, .blockMessage--error, .blockMessage--important") == null
        }
        return headers.filter { it.hasClass("p-title-value") }.firstNotNullOfOrNull { it.pageText() }
            ?: headers.filter { it.closest(".p-body-pageContent, main") != null }.firstNotNullOfOrNull { it.pageText() }
            ?: headers.firstNotNullOfOrNull { it.pageText() }
    }

    private fun Element.label(labels: Map<String, Element>, type: String, fallback: String): String {
        val text = labels[id()]?.labelText() ?: closest("label")?.labelText()
            ?: nextElementSibling()?.takeIf { it.hasClass("iconic-label") }?.labelText()
        val row = closest(".formRow")?.selectFirst(".formRow-label")?.labelText()
            ?: if (fallback == "direction") "Direction" else closest(".menu-row")
                ?.ownText()?.trim()?.trimEnd(':')?.ifBlank { null }
        return (if (type == "radio") row else text ?: row)
            ?: attr("aria-label").ifBlank { attr("title") }.ifBlank { attr("placeholder") }.ifBlank {
                fallback.removeSuffix("[]").replace('_', ' ').replace('[', ' ').replace("]", "")
                    .replaceFirstChar { it.uppercase() }
            }
    }

    private fun Element.conditions(form: Element, controls: List<Element>): List<SiteCondition> {
        val parents = parents().takeWhile { it !== form }
        return parents.filter { it.hasClass("inputChoices-dependencies") || it.hasClass("formRow-dependent") }
            .mapNotNull { group ->
                val owner = group.parent()?.selectFirst("input[type=checkbox], input[type=radio]") ?: return@mapNotNull null
                val name = owner.attr("name")
                if (owner !in controls || name.isBlank() || name == attr("name")) null
                else SiteCondition(name, owner.optionValue())
            }
    }
}
