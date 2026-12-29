package org.headfi.app.net.xenforo

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.*
import org.junit.Test

class MemberPageParserTest {
    private val base = XenForoUrls.BASE
    private val profile = "$base/members/jay.41/"

    @Test fun profilePreservesMetadataAndOnlyOffersSiteActions() {
        val page = MemberPageParser.parse("""
            <div class="p-body-pageContent">
              <div class="memberHeader">
                <div class="memberProfileBanner" style="background-image:url('/banners/header.jpg')"></div>
                <a class="avatar"><img src="https://cdn.head-fi.org/avatars/l/0/41.jpg"></a>
                <h1 class="memberHeader-name"><span class="username">Jay</span></h1>
                <span class="userTitle">100+ Head-Fier</span>
                <dl class="pairs"><dt>Joined</dt><dd>Jan 3, 2020</dd></dl>
                <div class="memberHeader-stats">
                  <dl><dt>Messages</dt><dd><a href="/search/member?user_id=41">402</a></dd></dl>
                  <dl><dt>Reaction score</dt><dd>2,002</dd></dl>
                </div>
                <a href="/conversations/add?to=Jay">Start conversation</a>
                <a href="/members/jay.41/follow">Follow</a>
                <a href="/members/jay.41/unfollow?_xfToken=abc">Hidden token</a>
                <a href="/members/other.43/ignore">Wrong member</a>
                <a href="https://example.org/account/">Not on this site</a>
                <div class="bbWrapper"><a href="/members/jay.41/report">User link</a></div>
              </div>
              <h2 class="tabs"><a class="tabs-tab is-active" href="/members/jay.41/">Latest activity</a>
                <a class="tabs-tab" href="/members/jay.41/about">About</a>
              </h2>
              <div class="js-newsFeedTarget"><div class="block-row">The news feed is currently empty.</div></div>
              <li role="tabpanel" data-href="/members/jay.41/about"><div class="blockMessage">Loading…</div></li>
            </div>
        """, profile)
        val person = requireNotNull(page.identity)
        assertEquals("Jay", person.card.name)
        assertEquals("100+ Head-Fier", person.card.tagline)
        assertEquals("https://cdn.head-fi.org/avatars/l/0/41.jpg", person.card.avatar)
        assertEquals("$base/banners/header.jpg", person.banner)
        assertEquals(listOf("402", "2,002"), person.stats.map { it.value })
        assertEquals("Jan 3, 2020", person.details.single().value)
        assertEquals(listOf("Message", "Follow"), person.actions.map { it.title })
        assertTrue(person.actions.last().form)
        assertEquals("$base/conversations/add?to=Jay", person.actions.first().url)
        assertEquals(listOf(true, false), page.tabs.map { it.selected })
        assertEquals("The news feed is currently empty.", page.notice)
    }

    @Test fun directorySearchIsEncodedAndDuplicateCardsAreRemoved() {
        val page = MemberPageParser.parse("""
            <form method="get" action="/members/"><input name="username"/></form>
            <div class="memberOverviewBlock">
              <h3 class="memberOverviewBlock-title">Most messages</h3>
              <div class="contentRow">
                <a href="/members/jay.41/" class="avatar"><img src="/avatars/jay.jpg" alt="Jay"></a>
                <a href="/members/jay.41/" class="username">Jay</a>
                <span class="userTitle">Head-Fier</span>
              </div>
              <a class="username" href="https://elsewhere.test/members/jay.41/">Jay</a>
              <a href="/members/?key=most_messages">View all</a>
            </div>
        """, "$base/members/")
        val group = page.groups.single()
        assertEquals("Most messages", group.title)
        assertEquals("$base/avatars/jay.jpg", group.cards.single().avatar)
        assertEquals("$base/members/?key=most_messages", group.more?.url)
        val lookup = requireNotNull(page.lookup)
        assertEquals("Émile & Ada", lookup.urlFor("@Émile & Ada")?.toHttpUrl()?.queryParameter("username"))
        assertEquals(profile, lookup.urlFor(profile))
        assertNull(lookup.urlFor(" "))
        assertNull(lookup.urlFor("https://elsewhere.test/members/jay.41/"))
    }

    @Test fun biographySignatureSocialGroupsAndCustomFields() {
        val page = MemberPageParser.parse("""
            <h1 class="p-title-value">Jay</h1>
            <div class="block-container">
                <div class="block-row"><div class="bbWrapper">Listening notes.</div></div>
                <div class="block-row"><dl class="pairs--customField"><dt>Headphone inventory</dt><dd>Reference headphones</dd></dl></div>
                <div class="block-row"><h4 class="block-textHeader">Signature</h4>
                  <div class="bbWrapper"><a href="/threads/dac.21/">DAC</a></div></div>
                <div class="block-row"><h4 class="block-textHeader">Following</h4>
                  <ul class="listHeap"><li><a href="/members/mia.8/" class="avatar"><img src="/avatars/mia.png" alt="Mia"></a></li></ul>
                </div>
            </div>
        """, profile + "about")
        assertEquals("About Jay", page.title)
        assertEquals("Reference headphones", page.facts.single().value)
        assertEquals("Reference headphones", (page.facts.single().rich.single() as PostBlock.Paragraph).content.text)
        assertEquals(listOf("About", "Signature"), page.updates.map { it.title })
        assertEquals("Following", page.groups.single().title)
        assertEquals("Mia", page.groups.single().cards.single().name)
        val text = page.updates.last().blocks.single() as PostBlock.Paragraph
        assertEquals("$base/threads/dac.21/", text.content.spans.single().url)
    }

    @Test fun recentActivityTargetsTheMatchingPost() {
        val page = MemberPageParser.parse("""
            <div class="contentRow">
                <a class="avatar" href="/members/jay.41/"><img src="/avatars/jay.jpg"></a>
                <div class="contentRow-main">
                    <h3 class="contentRow-title"><a href="/threads/dac.4/post-99">Listening impressions</a></h3>
                    <div class="contentRow-snippet">A short excerpt</div>
                    <div class="contentRow-minor"><a class="username" href="/members/jay.41/">Jay</a><time>Today</time></div>
                </div>
            </div>
            <div class="block-footer"><a href="/search/member?user_id=41">See more</a></div>
        """, profile + "recent-content")
        val item = page.updates.single()
        assertEquals("Listening impressions", item.title)
        assertEquals("$base/threads/dac.4/post-99", item.url)
        assertEquals("Jay", item.by?.name)
        assertEquals("Today", item.whenText)
        assertEquals("See more", page.actions.single().title)
    }

    @Test fun feedbackRetainsRatingSellerRoleAndListing() {
        val page = MemberPageParser.parse("""
            <div data-type="hfc_feedback"><div class="block-container"><ol class="block-body">
                <li class="block-row">Overall score is 3.</li>
                <article class="message message--simple message--feedback">
                    <div class="message-name"><a href="/members/mia.8/" class="username">Mia</a></div>
                    <header class="message-attribution"><ul>
                        <li><a href="/classifieds/dac.99/feedback/101"><time>Today</time></a></li>
                        <li><a href="/classifieds/dac.99/">Reference DAC</a></li>
                        <li>Positive</li><li>Jay was the seller.</li>
                    </ul></header>
                    <div class="message-body"><div class="bbWrapper">A smooth exchange.</div></div>
                </article>
            </ol></div></div>
        """, "$base/classifieds/member-feedback/jay.41")
        assertEquals("Overall score is 3.", page.notice)
        val feedback = page.updates.single()
        assertEquals("Mia", feedback.by?.name)
        assertEquals("Positive · Jay was the seller.", feedback.title)
        assertEquals("$base/classifieds/dac.99/", feedback.actions.single().url)
    }

    @Test fun threadedProfilePostsRetainCommentsAndActionOwnership() {
        val page = MemberPageParser.parse("""
            <article class="message message--simple" data-content="profile-post-15">
              <div class="message-name"><a class="username" href="/members/mia.8/">Mia</a></div>
              <div class="message-attribution"><a href="/profile-posts/15/"><time>Yesterday</time></a></div>
              <div class="message-body"><div class="bbWrapper">Your latest review?</div></div>
              <div class="actionBar"><a href="/profile-posts/15/edit">Edit</a></div>
              <div class="comment">
                <a class="username" href="/members/jay.41/">Jay</a>
                <div class="bbWrapper">Coming soon.</div>
              </div>
            </article>
        """, profile)
        val post = page.updates.single()
        assertEquals("Mia", post.by?.name)
        assertEquals("Jay", post.comments.single().by?.name)
        assertEquals("Edit", post.actions.single().title)
        assertTrue(post.actions.single().form)
    }

    @Test fun guestsSeeRealParticipantsRatherThanFabricatedProfiles() {
        val row = ThreadSummary(
            9, "Topic", "$base/threads/test.9/", "Jay", null, null, "Mia", "Today",
            null, null, false, false, authorProfileUrl = profile, lastPosterProfileUrl = "$base/members/mia.8/"
        )
        val page = MemberPageParser.active(ThreadListPage(null, listOf(row, row, row.copy(authorProfileUrl = null)), PageNav()))
        assertEquals(listOf("Mia", "Jay"), page.groups.single().cards.map { it.name })
        assertTrue(page.activeDirectory)
        val search = requireNotNull(page.lookup)
        assertTrue(search.authorSearch)
        assertEquals("Jay & Kim", search.urlFor("@Jay & Kim")?.toHttpUrl()?.queryParameter("c[users]"))
        assertEquals(profile, search.urlFor(profile))
        assertNull(search.urlFor("@"))
    }

    @Test fun unexpectedMarkupAndHiddenTemplatingDoNotBecomeEmptyProfiles() {
        val html = """<li role="tabpanel" data-href="/about"><div class="blockMessage">Loading…</div></li>"""
        val failure = runCatching { MemberPageParser.parse(html, profile) }.exceptionOrNull()
        assertTrue(failure is XenForoParseException)
    }
}
