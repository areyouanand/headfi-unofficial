package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class MarketParserTest {
    private val home = "https://www.head-fi.org/classifieds/"
    private val detail = home + "studio-headphones.42/"
    private val facts = """
        <div class="hfcListingData--container hfcPrice">
            <span class="hfcListingData--content hfcPrice">
                <span class="label">For Sale</span><span class="label-append">&nbsp;</span>1,250.00 USD
            </span>
        </div>
        <div class="hfcCustomFields">
            <dl class="pairs pairs--customField"><dt>Condition</dt><dd>Excellent</dd></dl>
            <dl class="pairs pairs--customField"><dt>Ships to</dt><dd><ol><li>Europe</li><li>Canada</li></ol></dd></dl>
        </div>
    """

    private val card = """
        <a class="hfcUserListing hfcListing--container hfcLayout--tile" href="/classifieds/studio-headphones.42/">
            <img src="https://cdn.head-fi.org/a/99_thumb.jpg" class="hfcCoverImage--clear">
            <span class="hfcListingData--content hfcListingTitle">Studio headphones</span>
            $facts
            <div class="hfcListingData--container hfcCreatorInfo"><span class="hfcListingData--content hfcCreatorInfo"><strong>Listed by:</strong> Alice (42)</span></div>
        </a>
    """

    private val listing = """
        <div class="p-title-pageAction">
            <a href="/classifieds/studio-headphones.42/edit">Edit</a>
            <a href="/classifieds/studio-headphones.42/watch">Watch</a>
        </div>
        <h1 class="p-title-value">Studio headphones</h1>
        <div class="p-body-pageContent">
            <a class="hfcListing--contact-outer top" href="/conversations/add?to=Alice&amp;title=Studio+headphones">Contact Alice</a>
            <article>
                <div class="hfcListing--layout hfcLayout--detail">
                    $facts
                    <span class="hfcListingData--content hfcCreatorInfo">
                        <strong>Listed by:</strong> <a class="username" href="/members/alice.1/">Alice</a> (42)
                    </span>
                    <span class="hfcListingData--content hfcListingDate"><strong>Listed:</strong> 2026-07-01</span>
                    <span class="hfcListingData--content hfcMessage">
                        <div class="bbWrapper">Original <b>packaging</b> included.</div>
                    </span>
                </div>
                <ul class="attachmentList">
                    <li><a class="file-preview js-lbImage" href="https://cdn.head-fi.org/a/99.jpg"><img src="/a/99_thumb.jpg"></a></li>
                    <li><a class="file-preview js-lbImage" href="/attachments/back.9/"></a></li>
                </ul>
            </article>
        </div>
        <div class="columnContainer-comments">
            <article class="message message--comment js-comment" data-author="Sam">
                <header class="message-user"><a href="/members/sam.2/" class="username">Sam</a></header>
                <div class="message-attribution"><time>Today</time></div>
                <div class="message-body"><div class="bbWrapper">Still available?</div></div>
                <div class="message-signature"><div class="bbWrapper">Not part of the comment</div></div>
                <footer class="message-footer"><a href="/classifieds/comments/2/reply">Reply</a></footer>
            </article>
        </div>
    """

    @Test fun gridDeduplicatesDesktopAndMobileRowsAndExtractsServerOptions() {
        val category = """<a class="categoryList-link" href="/classifieds/categories/full-size.2">Full-Size</a>"""
        val html = """
            <h1 class="p-title-value">Classifieds</h1>
            $category$category
            <div class="p-description"><a href="/articles/classifieds.1/">Trading rules</a></div>
            <div class="p-title-pageAction"><a href="/classifieds/add">Add listing</a></div>
            <div class="p-body-pageContent">
                <form method="post" action="/search/search">
                    <input type="search" name="keywords">
                    <input type="hidden" name="search_type" value="hfc_listing">
                    <input type="hidden" name="_xfToken" value="ignored">
                </form>
                <div class="block-filterBar"><div data-href="/classifieds/filters"></div></div>
                <li class="pageNav-page pageNav-page--current"><a href="/classifieds/">1</a></li>
                <li class="pageNav-page"><a href="/classifieds/page-42">42</a></li>
                <a class="pageNav-jump--next" href="/classifieds/page-2">Next</a>
                $card$card
            </div>
        """
        val page = MarketParser.parse(html, home) as MarketPage.Browse
        assertEquals("Classifieds", page.title)
        assertEquals(home + "categories/full-size.2", page.categories.single().url)
        assertEquals("Trading rules", page.notices.single().label)
        assertEquals(home + "add", page.actions.single().url)
        assertEquals(home + "filters", page.filtersUrl)
        assertEquals(42, page.nav.pageCount)
        assertEquals(home + "page-2", page.nav.nextUrl)
        val item = page.items.single()
        assertEquals(detail, item.url)
        assertEquals("https://cdn.head-fi.org/a/99_thumb.jpg", item.image)
        assertEquals("For Sale", item.kind)
        assertEquals("1,250.00 USD", item.price)
        assertEquals("Alice", item.seller?.name)
        assertEquals("Europe, Canada", item.shipping)
        assertEquals("Excellent", item.condition)
        val search = requireNotNull(page.search?.url("A&B + amp")).toHttpUrl()
        assertEquals("hfc_listing", search.queryParameter("search_type"))
        assertEquals("A&B + amp", search.queryParameter("keywords"))
        assertNull(search.queryParameter("_xfToken"))
    }

    @Test fun separatesTheSellerAndGalleryFromComments() {
        val page = MarketParser.parse(listing, detail) as MarketPage.Detail
        assertEquals("Studio headphones", page.title)
        assertEquals("1,250.00 USD", page.listing.price)
        assertEquals("Alice", page.listing.seller?.name)
        assertEquals("https://www.head-fi.org/members/alice.1/", page.listing.seller?.url)
        assertEquals("2026-07-01", page.listing.time)
        assertEquals(listOf("https://cdn.head-fi.org/a/99.jpg", "https://www.head-fi.org/attachments/back.9/"), page.photos)
        assertEquals("Original packaging included.", (page.description.single() as PostBlock.Paragraph).content.text)
        assertEquals("https://www.head-fi.org/conversations/add?to=Alice&title=Studio+headphones", page.conversation?.url)
        assertEquals(listOf("Edit", "Watch"), page.actions.map { it.label })
        val comment = page.comments.single()
        assertEquals("Sam", comment.author?.name)
        assertEquals("Still available?", (comment.body.single() as PostBlock.Paragraph).content.text)
        assertEquals("Reply", comment.actions.single().label)
    }

    @Test fun malformedOrUntrustedLinksCannotProvideActions() {
        val markup = listing.replace("/conversations/add", "https://outside.invalid/conversations/add")
            .replace("Original", """<a class="button" href="/classifieds/item.55/delete">Delete</a>""")
            .replace("/classifieds/studio-headphones.42/watch", "https://outside.invalid/classifieds/item.55/watch")
        val page = MarketParser.parse(markup, detail) as MarketPage.Detail
        assertNull(page.conversation)
        assertEquals("Edit", page.actions.single().label)
        assertTrue(runCatching { MarketParser.parse(card, "https://outside.invalid/classifieds/") }.isFailure)
        assertTrue(runCatching { MarketParser.parse(card.replace("/classifieds/", "https://not.head-fi.org/classifieds/"), home) }.isFailure)
    }

    @Test fun readsXenForoClassifiedsSearchResults() {
        val html = """
            <div class="contentRow">
                <span class="contentRow-figure"><img src="https://cdn.head-fi.org/a/99_thumb.jpg"></span>
                <h3 class="contentRow-title"><span class="label">For Sale</span>
                    <a href="/classifieds/studio-headphones.42/">Sold: Studio <em>headphones</em></a>
                </h3>
                <div class="contentRow-extra">
                    <dl class="pairs pairs--customField"><dt>Price</dt><dd>80.00 EUR</dd></dl>
                </div>
                <div class="contentRow-minor"><a class="username" href="/members/sam.2/">Sam</a></div>
            </div>
        """
        val entry = (MarketParser.parse(html, "https://www.head-fi.org/search/22/?t=hfc_listing") as MarketPage.Browse).items.single()
        assertEquals("Sold", entry.status)
        assertEquals("For Sale", entry.kind)
        assertEquals("80.00 EUR", entry.price)
        assertEquals("Sam", entry.seller?.name)
        assertEquals("https://cdn.head-fi.org/a/99_thumb.jpg", entry.image)
    }

    @Test fun filtersTitlesSellerShippingAndCurrencyWithNumbers() {
        val expensive = (MarketParser.parse(card, home) as MarketPage.Browse).items.single()
        val cheap = expensive.copy(price = "99.00 USD")
        val elsewhere = cheap.copy(price = "90.00 EUR")
        val found = listOf(expensive, elsewhere, cheap).filterMarket(
            "alice cAnAdA studio", "For Sale", "Excellent", "USD", MarketOrder.CHEAP
        )
        assertEquals(listOf(cheap, expensive), found)
    }

    @Test fun emptyResultsDifferFromAChangedLayout() {
        val noListings = """<div class="block head-fi_members_tabbed_content">Sam has not posted any listings yet.</div>"""
        assertTrue((MarketParser.parse(noListings, home) as MarketPage.Browse).items.isEmpty())
        assertTrue(runCatching { MarketParser.parse("<div>Unrecognised page</div>", home) }.isFailure)
    }
}
