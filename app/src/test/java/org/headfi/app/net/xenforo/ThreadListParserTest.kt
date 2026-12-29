package org.headfi.app.net.xenforo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadListParserTest {

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "Missing test fixture: $name"
        }.use { it.readBytes().decodeToString() }

    @Test
    fun `parses a forum view`() {
        val page = ThreadListParser.parse(fixture("thread_list.html"))

        assertEquals("Portable Headphones", page.title)
        assertEquals(2, page.threads.size)

        val pinned = page.threads[0]
        assertEquals(100, pinned.threadId)
        assertEquals("Pinned guide to IEMs", pinned.title)
        assertEquals("https://www.head-fi.org/threads/pinned-guide.100/", pinned.url)
        assertEquals("Alice", pinned.author)
        assertEquals("Review", pinned.prefix)
        assertEquals(1_234, pinned.replyCount)
        assertEquals(98_765, pinned.viewCount)
        assertEquals("Bob", pinned.lastPoster)
        assertEquals("Nov 1, 2026", pinned.lastPostTime)
        assertEquals("Portable Headphones", pinned.forumName)
        assertTrue(pinned.isSticky)
        assertFalse(pinned.isUnread)
        assertNull(pinned.unreadUrl)
    }

    @Test
    fun `marks unread threads and drops abbreviated counts`() {
        val unread = ThreadListParser.parse(fixture("thread_list.html")).threads[1]

        assertTrue(unread.isUnread)
        assertFalse(unread.isSticky)
        assertEquals(8, unread.replyCount)
        // "1.2K" cannot be read exactly, so it is omitted rather than guessed.
        assertNull(unread.viewCount)
        assertNull(unread.prefix)
        assertEquals(
            "https://www.head-fi.org/threads/closed-back.101/unread",
            unread.unreadUrl
        )
    }

    @Test
    fun `synthesizes a first-unread route when the row has no link`() {
        val html = """
            <html data-xf="2.3" data-template="forum_view"><body>
            <div class="structItem structItem--thread structItem--unread"
                 data-content="thread-42">
                <div class="structItem-title">
                    <a href="/threads/slug.42/page-3">A thread</a>
                </div>
            </div>
            </body></html>
        """.trimIndent()

        val thread = ThreadListParser.parse(html).threads.single()
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/page-3",
            thread.url
        )
        assertEquals(
            "https://www.head-fi.org/threads/slug.42/unread",
            thread.unreadUrl
        )
    }

    @Test
    fun `reads the pager`() {
        val nav = ThreadListParser.parse(fixture("thread_list.html")).pageNav

        assertEquals(1, nav.currentPage)
        assertEquals(3, nav.pageCount)
        assertTrue(nav.hasNext)
        assertFalse(nav.hasPrevious)
        assertEquals(
            "https://www.head-fi.org/forums/portable-headphones.4/page-2",
            nav.nextUrl
        )
        // First/last shortcuts come from the rendered page numbers.
        assertEquals(
            "https://www.head-fi.org/forums/portable-headphones.4/",
            nav.firstUrl
        )
        assertFalse(nav.hasFirst)
        assertEquals(
            "https://www.head-fi.org/forums/portable-headphones.4/page-3",
            nav.lastUrl
        )
        assertTrue(nav.hasLast)
    }

    @Test
    fun `parses search results from content rows`() {
        val page = ThreadListParser.parse(fixture("search_results.html"))

        assertEquals(2, page.threads.size)

        val thread = page.threads[0]
        assertEquals("MOONDROP EDGE Gets an Upgrade", thread.title)
        assertEquals(
            "https://www.head-fi.org/threads/moondrop-edge.981849/",
            thread.url
        )
        assertEquals("...the EDGE 2 brings a refreshed experience...", thread.snippet)
        assertEquals("Portable Headphones", thread.forumName)
        assertEquals("Today at 9:00 AM", thread.lastPostTime)

        val post = page.threads[1]
        assertEquals("https://www.head-fi.org/posts/19302448/", post.url)
        assertNull(post.forumName)

        assertEquals(2, page.pageNav.pageCount)
    }

    @Test
    fun starterAndLastReplyHaveSeparatePortraitsAndLinks() {
        val html = """
            <div class="structItem--thread">
                <div class="structItem-cell--icon">
                    <a class="avatar structItem-secondaryIcon" href="/members/me.3/"><img src="/avatars/me.jpg"></a>
                    <a class="avatar" href="/members/alice.1/"><img src="/blank.gif" data-src="//cdn.head-fi.org/avatars/alice.jpg"></a>
                </div>
                <div class="structItem-title"><a href="/threads/t.15/">Test</a><img src="/attachments/cover-jpg.2/"></div>
                <div class="structItem-parts"><a class="username" href="/members/alice.1/">Alice</a></div>
                <div class="structItem-cell--latest"><a class="username" href="/members/bob.2/">Bob</a></div>
                <div class="structItem-cell--iconEnd"><a class="avatar" href="/members/bob.2/"><img src="/data/avatars/b.jpg"></a></div>
            </div>
        """.trimIndent()
        val row = ThreadListParser.parse(html).threads.single()
        assertEquals("Alice", row.author)
        assertEquals("https://www.head-fi.org/members/alice.1/", row.authorProfileUrl)
        assertEquals("https://cdn.head-fi.org/avatars/alice.jpg", row.authorAvatarUrl)
        assertEquals("Bob", row.lastPoster)
        assertEquals("https://www.head-fi.org/members/bob.2/", row.lastPosterProfileUrl)
        assertEquals("https://www.head-fi.org/data/avatars/b.jpg", row.lastPosterAvatarUrl)
        assertEquals("https://www.head-fi.org/attachments/cover-jpg.2/", row.previewImageUrl)
        val otherPicture = html.replace("class=\"avatar\" href=\"/members/bob.2/", "class=\"avatar\" href=\"/members/carol.5/")
        assertNull(ThreadListParser.parse(otherPicture).threads.single().lastPosterAvatarUrl)
    }

    @Test
    fun searchUsesMemberFigureAndOnlyUnquotedPhotos() {
        val html = fixture("search_results.html")
            .replace("class=\"avatar\"", "class=\"avatar\" alt=\"Alice\"")
            .replace("...the EDGE", """
                <blockquote><img src="/quoted.jpg"></blockquote>
                <img class="smilie" src="/smile.jpg">
                <img src="https://cdn.head-fi.org.example.com/fake.jpg">
                <img width="1" src="/small.jpg">
                <img src="/gear.jpg">
                ...the EDGE
            """.trimIndent())
        val rows = ThreadListParser.parse(html).threads
        assertEquals("Alice", rows.first().author)
        assertEquals("https://www.head-fi.org/members/alice.1/", rows.first().authorProfileUrl)
        assertEquals("https://cdn.head-fi.org/avatars/a.jpg", rows.first().authorAvatarUrl)
        assertEquals("https://www.head-fi.org/gear.jpg", rows.first().previewImageUrl)
        assertNull(rows.last().authorProfileUrl)
        assertNull(rows.last().previewImageUrl)
    }

    @Test
    fun noInventedProfilesOrUntrustedMedia() {
        val html = """
            <div class="structItem--thread" data-author="Guest">
                <div class="structItem-cell--iconEnd"><a class="avatar" href="/members/latest.3/"><img alt="Latest" src="https://cdn.head-fi.org/avatars/end.jpg"></a></div>
                <div class="structItem-title"><a href="/threads/t.2/">Topic</a></div>
                <div class="structItem-parts"><a href="https://other.org/members/guest.7/" class="username">Guest</a></div>
                <img src="http://cdn.head-fi.org/gear.jpg">
                <img src="https://www.head-fi.org@external.example/album.jpg">
                <img src="/pixel.gif">
            </div>
        """.trimIndent()
        val row = ThreadListParser.parse(html).threads.single()
        assertEquals("Guest", row.author)
        assertNull(row.authorProfileUrl)
        assertNull(row.authorAvatarUrl)
        assertNull(row.previewImageUrl)
        assertEquals("Latest", row.lastPoster)
    }

    @Test
    fun latestReplySkipsProfileAndUnrelatedThreads() {
        val html = fixture("thread_list.html").replace(
            ">Bob</a>",
            """>Bob</a>
                <a href="/threads/other.77/post-8">Other</a>
                <a href="/threads/pinned-guide.100/post-123">Today</a>"""
        )
        val rows = ThreadListParser.parse(html).threads
        assertEquals("https://www.head-fi.org/threads/pinned-guide.100/post-123", rows.first().lastPostUrl)
        assertNull(rows.last().lastPostUrl)
    }

    @Test
    fun forumComposerIsOfferedOnlyForTheRequestedForum() {
        val page = fixture("thread_list.html")
        val base = "https://www.head-fi.org/forums/portable.4/page-2"
        val other = """<a href="/forums/other.1/post-thread">New thread</a>"""
        val spoof = """<a href="https://example.org/forums/portable.4/post-thread">New thread</a>"""
        val create = """<a href="/forums/portable.4/post-thread?prefix_id=4">Post thread</a>"""
        assertNull(ThreadListParser.parse(page + other + spoof, base).postThreadUrl)
        assertEquals(
            "https://www.head-fi.org/forums/portable.4/post-thread?prefix_id=4",
            ThreadListParser.parse(page + other + spoof + create, base).postThreadUrl
        )
    }

    @Test
    fun searchUsesTheMainResultsInSiteOrderAndSkipsPrefixLinks() {
        val html = """
            <html data-template="search_results"><body>
            <aside class="contentRow"><div class="contentRow-title"><a href="/threads/ad.9/">Ad</a></div></aside>
            <div class="p-body-pageContent">
                <div class="contentRow"><h3 class="contentRow-title">
                   <a href="/search/"><span class="label">Review</span></a>
                   <a href="/posts/2/">Reply</a>
                </h3></div>
                <div class="structItem--thread"><div class="structItem-title"><a href="/threads/q.3/">Q</a></div></div>
                <div class="contentRow"><h3 class="contentRow-title"><a href="/showcase/a.4/">Device</a></h3></div>
            </div></body></html>
        """.trimIndent()
        val results = ThreadListParser.parse(html).threads
        assertEquals(listOf("Reply", "Q", "Device"), results.map { it.title })
        assertEquals("https://www.head-fi.org/posts/2/", results.first().url)
    }

    @Test
    fun recognizesExplicitEmptyPages() {
        listOf(
            "search_results" to "No results found.",
            "watched_threads" to "You are not watching any threads.",
            "forum_view" to "There are no threads to display.",
            "whats_new_posts" to "No new posts."
        ).forEach { (template, message) ->
            val html = """<html data-template="$template"><body><div class="blockMessage">$message</div></body></html>"""
            assertTrue(ThreadListParser.parse(html).threads.isEmpty())
        }
    }

    @Test(expected = XenForoParseException::class)
    fun markupDriftIsNotAnEmptySearch() {
        ThreadListParser.parse("""<html data-template="search_results"><body>Unknown listing</body></html>""")
    }

    @Test(expected = XenForoParseException::class)
    fun aLoginPageIsNotAnEmptySearch() {
        ThreadListParser.parse("""<html data-template="login"><body><div class="blockMessage">No results</div></body></html>""")
    }
}
