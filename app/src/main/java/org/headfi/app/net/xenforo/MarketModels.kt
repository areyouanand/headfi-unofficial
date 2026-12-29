package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** A link offered on the listings page. Only show controls supplied by Head-Fi. */
internal data class MarketLink(val label: String, val url: String)
internal data class MarketMember(val name: String, val url: String?, val avatar: String?)
internal data class MarketCard(
    val title: String,
    val url: String,
    val image: String?,
    val price: String?,
    val kind: String?,
    val seller: MarketMember?,
    val facts: Map<String, String>,
    val status: String? = null,
    val time: String? = null
) {
    val condition get() = facts["Condition"]
    val shipping get() = facts["Ships to"]
    val priceAmount: Double? get() = price?.replace(",", "")?.let { MONEY.find(it)?.value?.toDoubleOrNull() }
    val currency: String? get() = price?.let { CURRENCY.find(it)?.value }

    private companion object {
        val MONEY = Regex("""\d+(?:\.\d+)?""")
        val CURRENCY = Regex("""\b[A-Z]{3}\b|[€£$¥]""")
    }
}

internal data class MarketComment(
    val author: MarketMember?,
    val time: String?,
    val body: List<PostBlock>,
    val listing: MarketLink?,
    val actions: List<MarketLink>
)

/** Preserve the search type and scope from the listing search form. */
internal data class MarketSearch(
    val endpoint: String,
    val queryKey: String,
    val fields: List<Pair<String, String>>
) {
    fun url(keywords: String): String? {
        val term = keywords.trim().takeIf(String::isNotEmpty) ?: return null
        val builder = endpoint.toHttpUrlOrNull()?.newBuilder() ?: return null
        for ((key, value) in fields) builder.addQueryParameter(key, value)
        return builder.setQueryParameter(queryKey, term).build().toString()
    }
}

internal sealed interface MarketPage {
    val title: String
    val url: String
    val nav: PageNav
    data class Browse(
        override val title: String,
        override val url: String,
        override val nav: PageNav,
        val items: List<MarketCard>,
        val categories: List<MarketLink>,
        val search: MarketSearch?,
        val links: List<MarketLink>,
        val actions: List<MarketLink>,
        val notices: List<MarketLink>,
        val filters: SiteForm? = null,
        val filtersUrl: String? = null,
        val comments: List<MarketComment> = emptyList()
    ) : MarketPage

    data class Detail(
        override val title: String,
        override val url: String,
        override val nav: PageNav,
        val listing: MarketCard,
        val photos: List<String>,
        val description: List<PostBlock>,
        val comments: List<MarketComment>,
        val conversation: MarketLink?,
        val actions: List<MarketLink>,
        val links: List<MarketLink>,
        val notices: List<MarketLink>,
        val commentForm: SiteForm? = null
    ) : MarketPage
}

internal enum class MarketOrder(val label: String) {
    SITE("Site order"), CHEAP("Lowest price"), EXPENSIVE("Highest price"), NAME("Title")
}

internal fun List<MarketCard>.filterMarket(
    query: String,
    kind: String?,
    condition: String?,
    currency: String?,
    order: MarketOrder
): List<MarketCard> {
    val terms = query.trim().split(Regex("""\s+""")).filter(String::isNotBlank)
    val matches = filter { card ->
        (kind == null || card.kind == kind) &&
            (condition == null || card.condition == condition) &&
            (currency == null || card.currency == currency) &&
            terms.all { term ->
                listOfNotNull(card.title, card.seller?.name, card.shipping, card.price, card.status)
                    .any { it.contains(term, ignoreCase = true) }
            }
    }
    return when (order) {
        MarketOrder.SITE -> matches
        MarketOrder.NAME -> matches.sortedBy { it.title.lowercase() }
        MarketOrder.CHEAP -> matches.sortedBy { it.priceAmount ?: Double.POSITIVE_INFINITY }
        MarketOrder.EXPENSIVE -> matches.sortedByDescending { it.priceAmount ?: Double.NEGATIVE_INFINITY }
    }
}
