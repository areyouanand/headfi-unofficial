package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A site-provided destination. Only forms opened explicitly by the user can mutate data. */
internal data class MemberLink(
    val title: String,
    val url: String,
    val form: Boolean = false,
    val selected: Boolean = false
)

internal data class MemberCard(
    val name: String,
    val url: String,
    val avatar: String? = null,
    val tagline: String? = null,
    val score: String? = null
)

internal data class MemberGroup(val title: String?, val cards: List<MemberCard>, val more: MemberLink?)

internal data class MemberFact(
    val label: String, val value: String, val url: String? = null, val rich: List<PostBlock> = emptyList()
)

internal data class MemberIdentity(
    val card: MemberCard,
    val banner: String?,
    val badges: List<String>,
    val summary: String?,
    val stats: List<MemberFact>,
    val details: List<MemberFact>,
    val actions: List<MemberLink>
)

/** A profile post, comment, activity item, feedback entry or contribution. */
internal data class MemberUpdate(
    val title: String?,
    val url: String?,
    val by: MemberCard?,
    val whenText: String?,
    val blocks: List<PostBlock>,
    val actions: List<MemberLink> = emptyList(),
    val comments: List<MemberUpdate> = emptyList(),
    val reply: SiteForm? = null
)

internal data class MemberLookup(val action: String, val key: String) {
    val authorSearch get() = key == "c[users]"

    fun urlFor(search: String): String? {
        val query = search.trim().removePrefix("@").trim()
        if (query.isEmpty()) return null
        if (query.startsWith("https://") || query.startsWith("/members/")) {
            return ThreadMedia.profile(query)
        }
        return action.toHttpUrlOrNull()?.newBuilder()
            ?.setQueryParameter(key, query)?.build()?.toString()
    }
}

internal data class MemberPage(
    val url: String,
    val title: String,
    val identity: MemberIdentity?,
    val tabs: List<MemberLink>,
    val lookup: MemberLookup?,
    val groups: List<MemberGroup>,
    val facts: List<MemberFact>,
    val updates: List<MemberUpdate>,
    val actions: List<MemberLink>,
    val notice: String?,
    val nav: PageNav,
    val composer: SiteForm? = null,
    val listings: List<MarketCard> = emptyList(),
    val activeDirectory: Boolean = false
)
