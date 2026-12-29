package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * Head-Fi Classifieds uses its own layouts. Tile fields are inside a single
 * anchor. A detail page instead puts the gallery and contact link next to the
 * listing, followed by a separate XenForo message stream.
 */
internal object MarketParser {
    private const val USER_CONTENT = ".bbWrapper, .message-signature, .message-userContent, blockquote, .fr-element"
    private val listing = Regex("""^/classifieds/(?:[^/]+\.)?\d+/?$""")
    private val memberScore = Regex("""\s+\([+\-\d,]+\)$""")
    private val empty = Regex("""\b(no (?:classifieds |new |matching )?(?:listings|comments|results)|not posted any listings|nothing (?:was )?found)\b""", RegexOption.IGNORE_CASE)
    private val formActions = setOf(
        "add", "add-listing", "post-listing", "post", "create", "edit", "delete", "undelete",
        "close", "open", "reopen", "mark-sold", "sold", "bump", "renew", "relist", "report", "move",
        "bookmark", "watch", "unwatch", "add-feedback", "give-feedback", "reply", "add-comment", "react",
        "edit-listing", "mark-closed", "mark-available", "comment", "post-comment", "post-reply"
    )

    fun parse(html: String, baseUrl: String): MarketPage {
        if (!XenForoUrls.isSiteUrl(baseUrl)) throw XenForoParseException("Unknown listing origin")
        val doc = Jsoup.parse(html, baseUrl)
        val main = doc.selectFirst(".p-body-pageContent") ?: doc
        // The discussion column sits beside .p-body-pageContent on Head-Fi's detail page.
        val discussion = doc.selectFirst(".columnContainer-comments") ?: main
        val title = doc.selectFirst(".p-title-value, h1")?.text()?.trim()?.takeIf(String::isNotBlank)
            ?: doc.title().substringBefore(" | ").trim().ifBlank { "Classifieds" }
        val nav = PageNavParser.parse(doc).localOnly()
        val notices = doc.select(".p-description a[href*='/articles/']").mapNotNull(::link).distinctBy { it.url }
        val controls = doc.select(
            ".p-title-pageAction a[href], .p-title a.button[href], .block-outer a[href], " +
                ".p-sectionLinks a[href], .hfcListing--actions a[href], .hfcListingData--actions a[href], " +
                ".actionBar a[href], .block-footer a[href], .buttonGroup a[href], a.button[href*='/classifieds/']"
        ).filter { it.closest(".message, $USER_CONTENT") == null }
            .mapNotNull(::link)
            .filter { path(it).startsWith("/classifieds/") || path(it).startsWith("/whats-new/") && path(it).contains("listing") }
            .distinctBy { it.url }
        val (actions, links) = controls.partition { path(it).trimEnd('/').substringAfterLast('/') in formActions }
        val detail = main.selectFirst(".hfcListing--container.hfcLayout--detail, .hfcListing--layout.hfcLayout--detail")
        val comments = discussion.select(".message--comment, article.js-comment").mapNotNull(::comment)
        if (detail != null) {
            val item = card(detail, title, baseUrl)
            val gallery = main.select(".attachmentList a.file-preview, .attachmentList a.js-lbImage")
                .filter { it.closest(".message, $USER_CONTENT") == null }
                .mapNotNull { photo ->
                    ThreadMedia.image(photo.absUrl("href")) ?: ThreadMedia.preview(photo)
                }
            val body = PostBodyParser.parse(detail.selectFirst(".hfcMessage .bbWrapper, .bbWrapper"))
            val inline = body.filterIsInstance<PostBlock.Image>().mapNotNull { ThreadMedia.image(it.url) }
            val photos = (gallery + inline).distinct().ifEmpty { listOfNotNull(item.image) }
            val contact = main.select("a.hfcListing--contact-outer[href], a.hfcUser--contact[href]")
                .firstOrNull { it.closest(USER_CONTENT) == null }
                ?.let(::link)?.takeIf { path(it).trimEnd('/') == "/conversations/add" }
            val crumbs = doc.select(".p-breadcrumbs a[href*='/classifieds/categories/']").mapNotNull(::link)
            val reply = discussion.select("form[action]").firstOrNull { form ->
                val url = form.absUrl("action")
                val target = XenForoUrls.pathOf(url)
                target.startsWith("/classifieds/") && target.contains("comment") &&
                    form.selectFirst("textarea") != null && form.closest(USER_CONTENT) == null
            }?.let(SiteFormParser::from)
            return MarketPage.Detail(
                title, baseUrl, nav, item, photos, body.filterNot { it is PostBlock.Image && it.url in photos },
                comments, contact, actions, (crumbs + links.filter { path(it).startsWith("/classifieds/member-feedback/") })
                    .distinctBy { it.url }, notices, reply
            )
        }

        val items = cards(main)
        val isEmpty = main.select(".blockMessage, .block-row, .block-body, .block-container, .block--messages, .head-fi_members_tabbed_content")
            .any { empty.containsMatchIn(it.text()) }
        if (items.isEmpty() && comments.isEmpty() && !isEmpty) {
            throw XenForoParseException("Could not read this Classifieds view")
        }
        val categories = doc.select("a.categoryList-link[href]").mapNotNull(::link)
            .filter { path(it).startsWith("/classifieds/categories/") }.distinctBy { it.url }
        val filters = main.selectFirst(".block-filterBar form, form.js-filterMenuBody")?.let(SiteFormParser::from)
        val filtersUrl = main.selectFirst(".block-filterBar [data-href]")?.absUrl("data-href")?.takeIf {
            XenForoUrls.isSiteUrl(it) && XenForoUrls.pathOf(it).let { route ->
                route.startsWith("/classifieds/") && route.trimEnd('/').endsWith("/filters")
            }
        }
        return MarketPage.Browse(
            title, baseUrl, nav, items, categories, search(main), links, actions, notices, filters, filtersUrl, comments
        )
    }

    /** Also used for a member's listings tab. Ignore links embedded in other posts. */
    fun cards(container: Element): List<MarketCard> {
        val tiles = container.select("a.hfcListing--container[href], a.hfcUserListing[href]").mapNotNull { tile ->
            if (tile.closest(USER_CONTENT) != null) return@mapNotNull null
            val url = listingLink(tile) ?: return@mapNotNull null
            val title = tile.selectFirst(".hfcListingData--content.hfcListingTitle, .hfcListingTitle")
                ?.text()?.trim()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            card(tile, title, url)
        }
        if (tiles.isNotEmpty()) return tiles.distinctBy { it.url }
        // Search results use ordinary XenForo rows rather than listing tiles.
        return container.select(".contentRow, .structItem").mapNotNull { row ->
            if (row.closest(USER_CONTENT) != null) return@mapNotNull null
            val anchor = row.select(".contentRow-title a[href], .structItem-title a[href]")
                .firstOrNull { listingLink(it) != null } ?: return@mapNotNull null
            val title = anchor.text().trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            card(row, title, anchor.absUrl("href"))
        }.distinctBy { it.url }
    }

    private fun listingLink(e: Element): String? = e.absUrl("href").takeIf {
        XenForoUrls.isSiteUrl(it) && listing.matches(XenForoUrls.pathOf(it))
    }

    private fun card(row: Element, title: String, url: String): MarketCard {
        // The tile and detail layouts repeat the same class on a wrapping div
        // and its content span. A single combined CSS query picks the empty div.
        val price = row.selectFirst(".hfcListingData--content.hfcPrice")
            ?: row.selectFirst(".hfcPrice, [itemprop=price]")
        val label = (price?.selectFirst(".label") ?: row.selectFirst(".contentRow-title .label"))?.text()?.trim()
        val value = price?.let { it.ownText().trim().ifBlank { it.attr("content") } }?.ifBlank { null }
        val seller = row.selectFirst(".hfcListingData--content.hfcCreatorInfo")
            ?: row.selectFirst(".hfcCreatorInfo, .contentRow-minor")
        val name = seller?.takeIf { it.hasClass("hfcCreatorInfo") }
            ?.ownText()?.trim()?.replace(memberScore, "")?.ifBlank { null }
        val photo = row.selectFirst("img.hfcCoverImage--clear")?.let { ThreadMedia.image(it.absUrl("src")) }
            ?: ThreadMedia.preview(row)
        val status = row.selectFirst(".hfcListingStatus, .hfcStatus, .hfcPrice .label--red")?.text()?.trim()
            ?: title.substringBefore(':', "").trim().takeIf { it.lowercase() in setOf("sold", "closed", "withdrawn", "traded", "pending") }
        val facts = buildMap {
            for (field in row.select("dl.pairs--customField, .hfcCustomFields dl.pairs")) {
                if (field.closest(USER_CONTENT) != null) continue
                val key = field.selectFirst("dt")?.text()?.trim()?.trimEnd(':') ?: continue
                val data = field.selectFirst("dd") ?: continue
                val text = data.select("li").joinToString(", ") { it.text() }.ifBlank { data.text() }
                if (key.isNotBlank() && text.isNotBlank()) put(key, text)
            }
            for (field in row.select(".hfcListingData--content.hfcListingId, .hfcListingData--content.hfcLastEditDate")) {
                val key = field.selectFirst("strong")?.text()?.trim()?.trimEnd(':') ?: continue
                val text = field.ownText().trim()
                if (text.isNotBlank()) put(key, text)
            }
        }
        return MarketCard(
            title, url, photo?.takeUnless { it.contains("no-image-available") }, value ?: facts["Price"], label,
            member(seller, name), facts, status,
            row.selectFirst(".hfcListingData--content.hfcListingDate")?.ownText()?.trim()
                ?: row.selectFirst(".contentRow-minor time")?.text()?.trim()
        )
    }

    private fun member(container: Element?, name: String?): MarketMember? {
        val user = ThreadMedia.poster(container, container, name)
        return user.name?.let { MarketMember(it, user.profile, user.avatar) }
    }

    private fun comment(node: Element): MarketComment? {
        val body = node.selectFirst(".message-body .bbWrapper, .message-userContent .bbWrapper, .message-content .bbWrapper")
            ?: return null
        val actions = node.select(".message-footer a[href], .message-attribution .actionBar a[href]").mapNotNull(::link)
            .filter { path(it).startsWith("/classifieds/") && path(it).trimEnd('/').substringAfterLast('/') in formActions }
            .distinctBy { it.url }
        val listing = node.select(".message-attribution a[href]").firstOrNull { listingLink(it) != null }?.let(::link)
        return MarketComment(
            member(node.selectFirst(".message-user, .message-attribution-user"), node.attr("data-author")),
            node.selectFirst(".message-attribution time")?.text()?.trim(), PostBodyParser.parse(body), listing, actions
        )
    }

    private fun search(main: Element): MarketSearch? {
        val form = main.select("form[action]").firstOrNull {
            it.selectFirst("input[name=keywords]") != null &&
                it.closest(USER_CONTENT) == null && it.selectFirst("input[type=search]") != null
        } ?: return null
        val url = form.absUrl("action")
        if (!XenForoUrls.isSiteUrl(url) || XenForoUrls.pathOf(url).trimEnd('/') != "/search/search") return null
        val params = form.select("input[type=hidden][name]").mapNotNull { field ->
            val key = field.attr("name")
            if (key == "search_type" || key.startsWith("c[") || key == "order") key to field.attr("value")
            else null
        }.toMutableList()
        if (params.none { it.first == "search_type" }) params += "search_type" to "hfc_listing"
        return MarketSearch(url, "keywords", params)
    }

    private fun link(anchor: Element): MarketLink? {
        if (anchor.closest(USER_CONTENT) != null) return null
        val url = anchor.absUrl("href").takeIf(XenForoUrls::isSiteUrl) ?: return null
        if (url.toHttpUrlOrNull()?.queryParameterNames?.any { it.startsWith("_xf") || it == "token" } == true) return null
        val name = anchor.text().trim().ifBlank { anchor.attr("title") }.ifBlank { anchor.attr("aria-label") }
        return if (name.isBlank()) null else MarketLink(name, url)
    }

    private fun path(link: MarketLink) = XenForoUrls.pathOf(link.url)

    private fun PageNav.localOnly() = copy(
        previousUrl = previousUrl?.takeIf(XenForoUrls::isSiteUrl),
        nextUrl = nextUrl?.takeIf(XenForoUrls::isSiteUrl),
        firstUrl = firstUrl?.takeIf(XenForoUrls::isSiteUrl),
        lastUrl = lastUrl?.takeIf(XenForoUrls::isSiteUrl)
    )
}
