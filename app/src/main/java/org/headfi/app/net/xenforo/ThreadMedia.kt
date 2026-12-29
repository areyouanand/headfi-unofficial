package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

/** Extract only material already present in the list or feed. No per-thread requests. */
internal object ThreadMedia {
    data class Poster(val name: String?, val profile: String?, val avatar: String?)

    private val memberPath = Regex("""/members/(?:[^/]+\.)?\d+/?""")
    private val hosts = setOf("head-fi.org", "www.head-fi.org", "cdn.head-fi.org")
    private val ignoredPath = Regex(
        """(?:^|[/_.-])(?:smilies|smil[ie]ys?|emoji|emoticons?|reactions?|sprites?|icons?|blank|transparent|spacer|pixel|beacon|track(?:ing|er)?|analytics|1x1|placeholder)(?:[/_.-]|$)""",
        RegexOption.IGNORE_CASE
    )
    private val avatarPath = Regex("""(?:^|[/_.-])avatars?(?:[/_.-]|$)""", RegexOption.IGNORE_CASE)
    private val imagePath = Regex("""\.(?:jpg|jpeg|png|webp|avif|gif|bmp|heic)$""", RegexOption.IGNORE_CASE)
    private val hiddenStyle = Regex(
        """(?:display\s*:\s*none|visibility\s*:\s*hidden|(?:width|height)\s*:\s*[01](?:px)?\s*(?:;|$))""",
        RegexOption.IGNORE_CASE
    )
    private const val EXCLUDED = "blockquote, .bbCodeBlock--quote, .bbCodeQuote, .quote, .bbCodeBlock--spoiler, " +
        ".bbCodeSpoiler, .bbCodeInlineSpoiler, [hidden], .smilie, .emoji, .reaction, .structItem-secondaryIcon"
    private const val PORTRAIT = ".avatar, .message-avatar, .message-user, a[href*='/members/']"

    fun profile(raw: String?): String? {
        val url = raw?.trim()?.takeIf(String::isNotEmpty)?.let(XenForoUrls::absolute) ?: return null
        return url.takeIf { XenForoUrls.isSiteUrl(it) && memberPath.matches(XenForoUrls.pathOf(it)) }
    }

    fun image(raw: String?, avatar: Boolean = false): String? {
        val source = raw?.trim() ?: return null
        if (!source.startsWith("/") && !source.startsWith("https://", ignoreCase = true)) return null
        val url = (if (source.startsWith("/")) XenForoUrls.absolute(source) else source).toHttpUrlOrNull() ?: return null
        if (!url.isHttps || url.port != 443 || url.host !in hosts || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        val path = url.pathSegments.joinToString("/")
        if (path.isBlank() || ignoredPath.containsMatchIn(path)) return null
        if (!imagePath.containsMatchIn(path) && !path.startsWith("attachments/") &&
            !path.startsWith("data/attachments/") && !(avatar && avatarPath.containsMatchIn(path))) return null
        if (!avatar && avatarPath.containsMatchIn(path)) return null
        if (url.queryParameterNames.any { it in setOf("url", "redirect", "image", "tracking") }) return null
        return url.toString()
    }

    fun visible(element: Element, avatar: Boolean = false): Boolean {
        if (element.closest(EXCLUDED) != null || (!avatar && element.closest(PORTRAIT) != null)) return false
        if (hiddenStyle.containsMatchIn(element.attr("style"))) return false
        val minSize = if (avatar) 8 else 33
        for (dim in listOf("width", "height")) {
            val size = element.attr(dim).trim().removeSuffix("px").toIntOrNull()
            if (size != null && size < minSize) return false
        }
        return true
    }

    private fun source(img: Element, avatar: Boolean = false): String? {
        if (!visible(img, avatar)) return null
        return listOf("data-src", "data-original", "data-url", "src").firstNotNullOfOrNull {
            image(img.absUrl(it), avatar)
        }
    }

    fun preview(root: Element): String? =
        root.select("img").firstNotNullOfOrNull { source(it) }

    /** Name and picture often live in different cells. Never pair different member links. */
    fun poster(text: Element?, picture: Element?, fallbackName: String? = null): Poster {
        val links = text?.select(".username, a[href*='/members/']").orEmpty()
        val named = links.firstOrNull { it.text().isNotBlank() && !it.hasClass("avatar") }
        val member = named?.closest("a[href]")?.let { profile(it.absUrl("href")) }
        val memberId = member?.let(::id)
        val avatarLink = picture?.select("a[href*='/members/']")?.firstOrNull {
            it.closest(EXCLUDED) == null && (it.hasClass("avatar") || it.selectFirst("img") != null) &&
                profile(it.absUrl("href"))?.let { url -> memberId == null || id(url) == memberId } == true
        }
        val avatar = picture?.select("img")?.firstOrNull {
            val owner = it.closest("a[href*='/members/']")
            val matches = owner == null || owner == avatarLink
            matches && visible(it, avatar = true) && (it.closest(PORTRAIT) != null ||
                avatarPath.containsMatchIn(it.attr("src")) || avatarPath.containsMatchIn(it.attr("data-src")))
        }
        val name = named?.text()?.trim() ?: fallbackName?.trim()?.ifEmpty { null }
            ?: avatar?.attr("alt")?.trim()?.takeIf { it.isNotEmpty() }
            ?: avatarLink?.attr("title")?.trim()?.takeIf { it.isNotEmpty() }
        return Poster(
            name,
            member ?: avatarLink?.let { profile(it.absUrl("href")) },
            avatar?.let { source(it, avatar = true) }
        )
    }

    private fun id(url: String) = XenForoUrls.pathOf(url).trimEnd('/').substringAfterLast('/').substringAfterLast('.')
}
