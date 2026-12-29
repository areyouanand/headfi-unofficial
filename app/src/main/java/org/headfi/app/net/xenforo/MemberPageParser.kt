package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/** Native representation of the member directory and the visible parts of a member's profile. */
internal object MemberPageParser {
    private val memberRoot = Regex("""^/members/(?:[^/]+\.)?\d+(?=/|$)""")
    private val imageStyle = Regex("""url\(\s*['"]?([^'")]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
    private val actionNames = mapOf(
        "follow" to "Follow", "unfollow" to "Unfollow", "ignore" to "Ignore",
        "unignore" to "Unignore", "report" to "Report", "edit" to "Edit",
        "delete" to "Delete", "react" to "React", "reactions" to "Reactions",
        "bookmark" to "Bookmark", "like" to "Like", "warn" to "Warn"
    )

    /** Guests cannot view the full directory. Offer the real participants in recent threads. */
    fun active(page: ThreadListPage): MemberPage {
        val people = page.threads.flatMap { thread ->
            listOfNotNull(
                card(thread.lastPoster, thread.lastPosterProfileUrl, thread.lastPosterAvatarUrl, thread.title),
                card(thread.author, thread.authorProfileUrl, thread.authorAvatarUrl, thread.title)
            )
        }.distinctBy { it.url }
        return MemberPage(
            XenForoUrls.BASE + "/members/", "Members", null, emptyList(),
            MemberLookup(XenForoUrls.BASE + "/search/search", "c[users]"),
            listOf(MemberGroup("Active in discussions", people, null)), emptyList(), emptyList(),
            emptyList(), null, PageNav(), activeDirectory = true
        )
    }

    private fun card(name: String?, profile: String?, avatar: String?, topic: String): MemberCard? {
        val url = ThreadMedia.profile(profile) ?: return null
        return if (name.isNullOrBlank()) null else MemberCard(name, url, avatar, topic)
    }

    fun parse(html: String, finalUrl: String): MemberPage {
        if (!XenForoUrls.isSiteUrl(finalUrl)) throw XenForoParseException("Unknown member page origin")
        val doc = Jsoup.parse(html, finalUrl)
        val main = doc.selectFirst(".p-body-pageContent") ?: doc.body()
        val path = XenForoUrls.pathOf(finalUrl)
        val head = doc.selectFirst(".memberHeader")
        val identity = head?.let { identity(it, finalUrl) }
        val root = memberRoot.find(path)?.value
        val isDirectory = identity == null && root == null && path.startsWith("/members")
        val template = XenForoMarkup.meta(html).template.orEmpty()
        val lookupForm = if (isDirectory) doc.select("form").firstOrNull { form ->
            form.selectFirst("input[name=username], input[name=user], input[name=member]") != null &&
                form.absUrl("action").let { XenForoUrls.isSiteUrl(it) && XenForoUrls.pathOf(it).startsWith("/members") }
        } else null
        val lookup = lookupForm?.takeUnless { it.attr("method").equals("post", true) }?.let { form ->
            val input = form.selectFirst("input[name=username], input[name=user], input[name=member]")
            input?.let { MemberLookup(form.absUrl("action"), it.attr("name")) }
        }
        val groups = if (isDirectory || path.trimEnd('/').substringAfterLast('/') in setOf("following", "followers")) {
            groups(main)
        } else main.select(".block-row:has(.listHeap)").flatMap { groups(it) }
        val tabs = tabs(main, doc.body(), isDirectory)
        val notice = main.select(
            ".blockMessage:not(.js-browserWarning), .block-row--muted, .message--notice, .block-row.u-muted, " +
                ".block-row--alt .u-muted, .js-newsFeedTarget > .block-row, [data-type=hfc_feedback] > .block-container > .block-body > li.block-row"
        ).asSequence().filter {
            it.closest("[data-href][role=tabpanel]:not(.is-active), .bbWrapper") == null &&
                it.selectFirst(".contentRow, .newsFeed-item, .structItem, article") == null
        }.mapNotNull { it.plain() }.firstOrNull { !it.startsWith("Loading") }?.take(500)
        val actions = main.select(".block-footer a[href], .block-outer-opposite a[href], .block-outer-main a[href]")
            .mapNotNull { anchor ->
                val href = anchor.link() ?: return@mapNotNull null
                val route = XenForoUrls.pathOf(href)
                if (!route.startsWith("/search/") && !route.startsWith("/members/") &&
                    !route.startsWith("/profile-posts/")) return@mapNotNull null
                MemberLink(anchor.plain() ?: return@mapNotNull null, href)
            }.distinctBy { it.url }
        val listings = if (path.contains("/classifieds-listings")) MarketParser.cards(main) else emptyList()
        val updates = if ((isDirectory && groups.isNotEmpty()) || listings.isNotEmpty()) emptyList() else MemberUpdates.parse(main)
        val details = if (isDirectory) emptyList() else facts(main, skipHeader = true)
        val composer = if (lookupForm != null && lookup == null) SiteFormParser.from(lookupForm)
            else main.select("form[action]").firstOrNull {
                val route = XenForoUrls.pathOf(it.absUrl("action"))
                it.closest(".message, .comment, .bbWrapper") == null &&
                    route.startsWith("/members/") && route.endsWith("/post")
            }?.let(SiteFormParser::from)
        if (identity == null && groups.isEmpty() && details.isEmpty() && updates.isEmpty() &&
            notice == null && composer == null && lookup == null && listings.isEmpty()
        ) throw XenForoParseException("No member content (template=$template)")

        val title = when {
            identity != null -> "Member profile"
            isDirectory -> "Members"
            path.endsWith("/about") -> "About " + doc.selectFirst("h1.p-title-value")?.plain().orEmpty()
            path.endsWith("/recent-content") -> doc.selectFirst("h1.p-title-value")?.plain() ?: "Postings"
            else -> doc.selectFirst("h1.p-title-value")?.plain() ?: "Member activity"
        }
        val nav = PageNavParser.parse(doc)
        return MemberPage(
            finalUrl, title, identity, tabs, lookup, groups, details, updates, actions, notice,
            nav.copy(
                firstUrl = nav.firstUrl?.takeIf(XenForoUrls::isSiteUrl),
                previousUrl = nav.previousUrl?.takeIf(XenForoUrls::isSiteUrl),
                nextUrl = nav.nextUrl?.takeIf(XenForoUrls::isSiteUrl),
                lastUrl = nav.lastUrl?.takeIf(XenForoUrls::isSiteUrl)
            ), composer, listings
        )
    }

    private fun identity(head: Element, url: String): MemberIdentity? {
        val username = head.selectFirst(".memberHeader-name .username, .memberHeader-name, h1 .username, .username")
            ?.plain() ?: return null
        val profile = memberRoot.find(XenForoUrls.pathOf(url))?.value?.let { XenForoUrls.BASE + it + "/" }
            ?: head.select("a.username[href]").firstNotNullOfOrNull { ThreadMedia.profile(it.link()) } ?: return null
        val avatar = portrait(head)
        val card = MemberCard(username, profile, avatar, head.selectFirst(".userTitle, .memberHeader-userTitle")?.plain())
        val banner = head.select(".memberProfileBanner[style], .memberHeader-main[style], [data-banner-url], .memberHeader-banner img")
            .firstNotNullOfOrNull { element ->
                val image = element.absUrl("data-banner-url").ifEmpty {
                    element.absUrl("src").ifEmpty { imageStyle.find(element.attr("style"))?.groupValues?.get(1).orEmpty() }
                }
                ThreadMedia.image(image)
            }
        val details = facts(head)
        val statKeys = head.select(".memberHeader-stats dt, .memberHeader-stats .pairs > dt")
            .mapNotNull { it.plain()?.trimEnd(':') }.toSet()
        val (stats, bio) = details.partition { it.label in statKeys }
        val summary = head.select(".memberHeader-blurb").filter {
            it.selectFirst(".pairs, .userTitle, .memberHeader-stats, .memberHeader-buttons") == null
        }.mapNotNull { it.plain() }.distinct().joinToString("  ·  ").ifBlank { null }
        val badges = head.select(".userBanner, .userBadge").mapNotNull { it.plain() }.distinct()
        val actions = head.select("a[href]").mapNotNull { link ->
            if (link.closest(".bbWrapper, .memberHeader-name, dl") != null) return@mapNotNull null
            action(link, profile)
        }.distinctBy { it.url }
        return MemberIdentity(card, banner, badges, summary, stats, bio, actions)
    }

    private fun tabs(main: Element, body: Element, directory: Boolean): List<MemberLink> {
        val candidates = if (directory) body.select(
            ".p-body-sideNav a.blockLink[href], .p-body-sidebar a.blockLink[href], .tabs a[href], a.tabs-tab[href]"
        ) else main.select(".tabs a[href], a.tabs-tab[href], .memberHeader a[href*='/feedback']")
        return candidates.mapNotNull { a ->
            if (a.closest(".bbWrapper, .message-body") != null) return@mapNotNull null
            val url = a.link() ?: return@mapNotNull null
            val path = XenForoUrls.pathOf(url)
            if (!path.startsWith("/members/") && !path.startsWith("/search/") &&
                !path.startsWith("/classifieds/") && !path.startsWith("/feedback/")) return@mapNotNull null
            val label = a.plain() ?: return@mapNotNull null
            MemberLink(label, url, selected = a.hasClass("is-active") || a.hasClass("is-selected"))
        }.distinctBy { it.url }
    }

    private fun groups(main: Element): List<MemberGroup> {
        val containers = main.select(".memberOverviewBlock, .block-container").filter { block ->
            block.selectFirst("a[href*='/members/']") != null && block.children().none { it.hasClass("memberOverviewBlock") } &&
                (!block.hasClass("block-container") || block.selectFirst(".memberOverviewBlock") == null)
        }.ifEmpty { listOf(main) }
        return containers.mapNotNull { block ->
            val heading = block.selectFirst(".memberOverviewBlock-title, .block-header, .block-minorHeader, .block-textHeader, h2, h3")
            val people = block.select("a.username[href], a.avatar[href], a[href*='/members/'][data-user-id]")
                .asSequence().filter { it.closest(".bbWrapper, .message, .p-nav") == null }
                .mapNotNull person@{ a ->
                    val url = ThreadMedia.profile(a.link()) ?: return@person null
                    val row = a.closest(".memberOverviewBlock-user, .contentRow, .block-row, .memberListItem, li") ?: a
                    val name = row.select("a.username[href]").firstOrNull { it.link() == url }?.plain()
                        ?: a.plain() ?: a.attr("title").trim().ifEmpty { null }
                        ?: a.selectFirst("img[alt]")?.attr("alt")?.trim()?.ifEmpty { null }
                        ?: return@person null
                    val tagline = row.selectFirst(".userTitle, .userBanner, .memberOverviewBlock-userTitle, .contentRow-lesser")?.plain()
                    val count = row.selectFirst(".memberOverviewBlock-extra, .contentRow-extra, .memberOverviewBlock-userExtra")?.plain()
                    MemberCard(name, url, portrait(row), tagline, count)
                }.distinctBy { it.url }.toList()
            if (people.isEmpty()) return@mapNotNull null
            val more = block.select("a[href*='?key='], .block-footer a[href], .memberOverviewBlock-seeMore a[href]")
                .firstNotNullOfOrNull { a -> a.link()?.takeIf { XenForoUrls.pathOf(it).startsWith("/members/") } }
            MemberGroup(heading?.plain(), people, more?.let { MemberLink("View all", it) })
        }.distinctBy { it.title to it.cards.map(MemberCard::url) }
    }

    internal fun facts(root: Element, skipHeader: Boolean = false): List<MemberFact> =
        root.select("dl").mapNotNull { pair ->
            if (skipHeader && pair.closest(".memberHeader, .message, .contentRow, .bbWrapper, .comment") != null) return@mapNotNull null
            val key = pair.selectFirst("dt")?.plain()?.trimEnd(':') ?: return@mapNotNull null
            val value = pair.selectFirst("dd") ?: return@mapNotNull null
            // Preserve links, formatting and hard breaks in equipment lists and other biography fields.
            val blocks = if (pair.hasClass("pairs--customField") || pair.hasAttr("data-field")) {
                PostBodyParser.parse(value)
            } else emptyList()
            val text = value.plain() ?: if (blocks.isNotEmpty()) "" else return@mapNotNull null
            MemberFact(key, text, value.selectFirst("a[href]")?.link(), blocks)
        }.distinct()

    internal fun action(anchor: Element, owner: String?): MemberLink? {
        val url = anchor.link() ?: return null
        val path = XenForoUrls.pathOf(url).trimEnd('/')
        val suffix = path.substringAfterLast('/')
        val key = anchor.plain() ?: anchor.attr("title").trim().takeIf(String::isNotEmpty)
        return when {
            path in setOf("/conversations/add", "/direct-messages/add") -> MemberLink("Message", url)
            path in setOf("/account", "/account/avatar", "/account/account-details", "/account/banner", "/account/personal-details", "/account/signature") ->
                MemberLink(key ?: "Edit profile", url, form = true)
            path.startsWith("/members/") && suffix in setOf("following", "followers", "feedback", "classifieds") ->
                MemberLink(key ?: suffix, url)
            path.startsWith("/classifieds/member-feedback/") -> MemberLink("Feedback", url)
            path.startsWith("/search/member") -> MemberLink(if (url.contains("type=thread")) "Threads" else "Find posts", url)
            owner != null && path.substringBeforeLast('/') == XenForoUrls.pathOf(owner).trimEnd('/') &&
                suffix in actionNames -> MemberLink(key ?: actionNames.getValue(suffix), url, form = suffix != "reactions")
            else -> null
        }
    }

    internal fun Element.plain(): String? = text().trim().ifBlank { null }

    internal fun Element.link(): String? = absUrl("href").takeIf(XenForoUrls::isSiteUrl)
        ?.takeIf { it.toHttpUrlOrNull()?.queryParameterNames?.none { name -> name.startsWith("_xf") || name == "token" } == true }

    internal fun portrait(root: Element): String? = root.select(".avatar img, img.avatar, .memberHeader-avatar img")
        .firstNotNullOfOrNull { image ->
            listOf("data-src", "src").firstNotNullOfOrNull { ThreadMedia.image(image.absUrl(it), avatar = true) }
        }
}
