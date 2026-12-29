package org.headfi.app.net.xenforo

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.headfi.app.net.SiteSubmission
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Only a fresh signed-in page can supply an editor and its submission controls. */
internal object ForumWriteParser {
    private val create = Regex("""/forums/(?:[^/]+\.)?([1-9]\d*)/post-thread/?""")
    private val edit = Regex("""/posts/([1-9]\d*)/edit/?""")
    private val bodies = setOf("message", "message_html")
    private val createButtons = setOf("post", "post thread", "post a thread", "post new thread", "post a new thread",
        "create thread", "create new thread", "publish", "submit")
    private val editButtons = setOf("save", "save changes", "save post", "edit post", "update post", "submit")

    fun isCreate(url: String): Boolean = destination(url, create) != null
    fun isEdit(url: String): Boolean = destination(url, edit) != null

    private fun destination(url: String, route: Regex): Int? {
        if (!XenForoUrls.isSiteUrl(url)) return null
        val target = url.toHttpUrlOrNull() ?: return null
        if (target.fragment != null || target.pathSegments.any { '/' in it || '\\' in it || it.any(Char::isISOControl) }) return null
        if (target.query != null && (route == edit || !target.validCreateQuery())) return null
        return route.matchEntire(target.encodedPath)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun HttpUrl.validCreateQuery() = queryParameterNames.all { key ->
        val value = queryParameterValues(key).singleOrNull() ?: return@all false
        when (key) {
            "prefix_id" -> value.toIntOrNull()?.let { it >= 0 } == true
            "type", "discussion_type", "thread_type" -> value in setOf("discussion", "poll")
            else -> false
        }
    }

    fun parse(html: String, finalUrl: String, requestedUrl: String = finalUrl): SiteForm {
        val creating = isCreate(requestedUrl)
        val route = if (creating) create else edit
        val id = destination(requestedUrl, route) ?: invalid()
        if (destination(finalUrl, route) != id || XenForoMarkup.isChallengePage(html, finalUrl)) invalid()
        val doc = Jsoup.parse(html, finalUrl)
        if (doc.selectFirst("html")?.attr("data-logged-in") != "true") invalid()
        return doc.select("form[method=post]").firstNotNullOfOrNull { node ->
            val form = SiteFormParser.fromForumWrite(node) ?: return@firstNotNullOfOrNull null
            normalize(node, form, creating, id)
        } ?: invalid()
    }

    private fun normalize(node: Element, form: SiteForm, creating: Boolean, id: Int): SiteForm? {
        if (!form.post || form.csrf.isNullOrBlank()) return null
        val labels = if (creating) createButtons else editButtons
        val button = form.submitters.firstOrNull {
            it.label.lowercase() in labels && it.name !in bodies && it.name !in setOf("_xfToken", "title") &&
                !it.name.contains("preview", true) && !it.value.contains("preview", true)
        } ?: return null
        val target = SiteSubmission.actionUrl(form.sourceUrl, button.action ?: form.action) ?: return null
        if (creating && !SiteSubmission.isCreateThread(target) || !creating && !SiteSubmission.isEditPost(target)) return null
        val context = if (creating) "node_id" else "post_id"
        if (form.fields.any { it.name == context && it.value.toIntOrNull() != id }) return null
        val upload = form.uploadUrl?.toHttpUrlOrNull()
        if (upload != null && upload.queryParameterValues("context[$context]").any { it?.toIntOrNull() != id }) return null
        val fields = form.fields.filterNot { it.hidden && it.name in bodies }.toMutableList()
        val index = fields.indices.singleOrNull { fields[it].name in bodies } ?: return null
        val body = fields[index]
        if (!body.editor || body.readOnly || body.conditions.isNotEmpty() || !creating && body.value.isBlank()) return null
        var warning = form.unsupported
        if (body.name == "message_html" && body.value.isNotBlank()) {
            // Retain the original field name so the editor sends HTML. Only
            // import markup that survives its native formatting round trip.
            val parsed = parseSignatureHtml(body.value)
            val source = parsed.body.toForumBbCode()
            if (parsed.canEdit && parseForumBody(source) == parsed.body && (creating || source.isNotBlank())) {
                fields[index] = body.copy(defaults = listOf(source))
                if (warning == SiteFormParser.EXISTING_HTML &&
                    fields.none { it.name != body.name && it.name.endsWith("_html") && '<' in it.value }) {
                    warning = null
                }
            } else if (warning == null) warning = SiteFormParser.EXISTING_HTML
        }
        if (creating) {
            val title = fields.indices.singleOrNull { fields[it].name == "title" } ?: return null
            val field = fields[title]
            if (field.type !in setOf("text", "textarea") || field.readOnly || field.conditions.isNotEmpty()) return null
            fields[title] = field.copy(type = "text", required = true, label = "Thread title")
            fields.indices.forEach { i ->
                val option = fields[i]
                when (option.name) {
                    "prefix_id" -> fields[i] = option.copy(label = "Prefix")
                    "tags" -> {
                        // XenForo turns a hidden token input into a tag field
                        // client-side. Do not expose unrelated hidden values.
                        val token = node.select("input[name=tags]").singleOrNull {
                            it.closest(SiteFormParser.USER_CONTENT + ", noscript, [disabled]") == null
                        }
                        val label = token?.closest(".formRow")?.selectFirst(".formRow-label")?.text()?.trim()?.trimEnd(':')
                        val interactive = token != null && !option.readOnly &&
                            (token.attr("data-xf-init").contains("token-input") || label.equals("Tags", true))
                        fields[i] = if (option.hidden && interactive) {
                            option.copy(label = "Tags", type = "text", hint = "Separate tags with commas")
                        } else option.copy(label = "Tags")
                    }
                }
            }
        }
        val editor = form.copy(fields = fields, submitters = listOf(button), unsupported = warning)
        return if (creating) ForumPollFields.prepare(node, editor) else editor
    }

    fun poll(form: SiteForm): ForumPollFields? = ForumPollFields.find(form)

    fun validatePoll(form: SiteForm, values: List<List<String>>): Map<Int, String> =
        poll(form)?.validate(form, values).orEmpty()

    private fun invalid(): Nothing = throw XenForoParseException("No matching signed-in forum editor")
}
