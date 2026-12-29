package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import org.json.JSONTokener
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

data class ReactionChoice(val id: Int, val label: String)

internal data class ReactionControl(
    val url: String, val primary: ReactionChoice?, val choices: List<ReactionChoice>,
    val active: Boolean, val selectedId: Int?
)

/** A page-wide picker is usable only alongside this post's own reaction endpoint. */
internal class ReactionCatalog private constructor(private val global: List<ReactionChoice>?) {
    companion object {
        private const val PICKERS = ".reactionChooser, .reactionPicker, .js-reactionChooser, " +
            ".js-reactionPicker, .js-reactionTemplate, .js-reactionTemplates"
        private const val EXCLUDE = SiteFormParser.USER_CONTENT +
            ", .reactionsBar, .reactionSummary, .is-disabled, [disabled], [aria-disabled=true]"
        private val configKey = Regex("""["']?reactions["']?\s*:\s*(?=\{)""")

        fun read(doc: Document, signedIn: Boolean): ReactionCatalog {
            if (!signedIn) return ReactionCatalog(null)
            val choices = doc.select(PICKERS).filter { it.closest("$EXCLUDE, .message, .message--post") == null }
                .flatMap { it.options() }
            if (choices.isNotEmpty()) return ReactionCatalog(choices.distinctBy { it.id })

            // Some themes put their enabled reactions in XenForo's configuration.
            // Read the JSON object only. Never evaluate JavaScript or use its URLs.
            for (script in doc.select("script:not([src])")) {
                if (script.closest("$EXCLUDE, .message, .message--post") != null) continue
                val source = script.data()
                if (!source.contains("XF.config")) continue
                val match = configKey.find(source) ?: continue
                val map = runCatching {
                    JSONTokener(source.substring(match.range.last + 1)).nextValue() as? JSONObject
                }.getOrNull() ?: continue
                val rows = map.keys().asSequence().mapNotNull { key ->
                    val entry = map.optJSONObject(key) ?: return@mapNotNull null
                    if (!entry.optBoolean("active", true)) return@mapNotNull null
                    choice(key.toIntOrNull(), entry.optString("title"))
                }.sortedBy { it.id }.toList()
                if (rows.isNotEmpty()) return ReactionCatalog(rows)
            }
            return ReactionCatalog(emptyList())
        }

        private fun choice(id: Int?, name: String): ReactionChoice? {
            if (id == null || id <= 0) return null
            val label = name.trim().takeIf { it.length in 1..36 && it.none(Char::isISOControl) }
                ?: if (id == 1) "Like" else return null
            return ReactionChoice(id, label)
        }

        private fun Element.reactionId() = attr("data-reaction-id").toIntOrNull()
            ?: selectFirst("[data-reaction-id]")?.attr("data-reaction-id")?.toIntOrNull()

        private fun Element.label() = selectFirst(".reaction-text")?.text().orEmpty()
            .ifBlank { attr("data-reaction-title") }.ifBlank { attr("aria-label") }
            .ifBlank { attr("title") }.ifBlank { selectFirst("img[alt]")?.attr("alt").orEmpty() }
            .ifBlank { text() }

        private fun Element.options() = select("[data-reaction-id], [name=reaction_id][value]").mapNotNull { item ->
            if (item.closest(EXCLUDE) != null) return@mapNotNull null
            val href = item.closest("a[href]")?.attr("href").orEmpty()
            if (href.isNotEmpty() && !href.startsWith('#')) return@mapNotNull null
            choice(item.reactionId() ?: item.attr("value").toIntOrNull(), item.label())
        }
    }

    fun forPost(post: Element, id: Int?, actions: List<Pair<Element, String>>): ReactionControl? {
        if (global == null || id == null || id <= 0) return null
        val controls = actions + post.select("[data-href*=/react], form[action*=/react], a[data-xf-click=react][href]")
            .map { node ->
                val attribute = when {
                    node.hasAttr("data-href") -> "data-href"
                    node.tagName() == "form" -> "action"
                    else -> "href"
                }
                node to node.absUrl(attribute)
            }
        val valid = controls.mapNotNull { (node, url) ->
            if (node.closest(EXCLUDE) != null || !XenForoUrls.isSiteUrl(url)) return@mapNotNull null
            val link = url.toHttpUrlOrNull() ?: return@mapNotNull null
            if (link.encodedPath.trimEnd('/') != "/posts/$id/react" ||
                link.queryParameterNames.any { it != "reaction_id" } ||
                link.queryParameterValues("reaction_id").size > 1) return@mapNotNull null
            val query = link.queryParameter("reaction_id")
            val target = query?.toIntOrNull()
            if (query != null && (target == null || target < 0)) return@mapNotNull null
            val value = if (node.tagName() == "form") target else node.reactionId()?.takeIf { it > 0 } ?: target
            if (target != null && target > 0 && value != target) return@mapNotNull null
            val active = target == 0 || node.hasClass("is-reacted") || node.hasClass("has-reaction") ||
                node.attr("data-reacted") == "true" || node.attr("aria-pressed") == "true"
            val option = global.find { it.id == value } ?: choice(value, node.label())
            ReactionControl(url, option, emptyList(), active, value?.takeIf { active && it > 0 })
        }
        val primary = valid.firstOrNull { it.active } ?: valid.firstOrNull() ?: return null
        val local = post.select(PICKERS).flatMap { it.options() } +
            post.select("form[action]").filter { form -> valid.any { it.url == form.absUrl("action") } }
                .flatMap { it.options() }
        val direct = valid.mapNotNull { it.primary }.distinctBy { it.id }
        val choices = (local.ifEmpty { if (direct.size > 1) direct else global } + direct).distinctBy { it.id }
        return primary.copy(choices = choices)
    }
}
