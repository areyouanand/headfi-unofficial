package org.headfi.app.net.xenforo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RssThreadListParserTest {

    private fun parseItem(body: String): ThreadSummary = RssThreadListParser.parse(
        """<rss xmlns:media="http://search.yahoo.com/mrss/" xmlns:content="http://purl.org/rss/1.0/modules/content/">
            <channel><item><title>Demo</title><link>https://www.head-fi.org/threads/test.1/</link>$body</item></channel>
        </rss>""", XenForoUrls.LATEST_THREADS_FEED
    ).threads.single()

    @Test
    fun unquotedPhotosFromCdataAndDescription() {
        val post = parseItem("""
            <author>Kit</author>
            <content:encoded><![CDATA[
                <div class="bbCodeBlock--quote"><img src="/from-quote.jpg"></div>
                <a class="avatar"><img src="/me.jpg"></a>
                <img src="/data/avatars/1.jpg">
                <img class="smilie" src="/joy.png">
                <img data-src="https://cdn.head-fi.org/photos/kit.jpg" src="/placeholder.png">
            ]]></content:encoded>
        """.trimIndent())
        assertEquals("Kit", post.author)
        assertNull(post.authorProfileUrl)
        assertNull(post.authorAvatarUrl)
        assertEquals("https://cdn.head-fi.org/photos/kit.jpg", post.previewImageUrl)
        val summary = parseItem("""<description>&lt;img src="/gear.png"&gt;</description>""")
        assertEquals("https://www.head-fi.org/gear.png", summary.previewImageUrl)
    }

    @Test
    fun mediaImagesAndEnclosures() {
        val row = parseItem("""
            <media:content url="https://www.head-fi.org/movie.jpg" type="video/mp4"/>
            <media:thumbnail url="https://tracker.test/thing.jpg"/>
            <media:thumbnail url="//cdn.head-fi.org/gallery.png"/>
        """.trimIndent())
        assertEquals("https://cdn.head-fi.org/gallery.png", row.previewImageUrl)
        val image = parseItem("""<media:content medium="image" url="/images/cover.jpg"/>""")
        assertEquals("https://www.head-fi.org/images/cover.jpg", image.previewImageUrl)
        val photo = parseItem("""<enclosure type="image/webp" url="/attachments/gear.123/"/>""")
        assertEquals("https://www.head-fi.org/attachments/gear.123/", photo.previewImageUrl)
    }

    @Test
    fun invalidSourcesDoNotBecomePosters() {
        val row = parseItem("""
            <author>email@example.com</author>
            <media:thumbnail url="http://cdn.head-fi.org/public.jpg"/>
            <media:thumbnail url="https://cdn.head-fi.org.invalid/foo.jpg"/>
            <media:content url="https://cdn.head-fi.org/tracking.gif"/>
            <description><![CDATA[
                <img src="data:image/png;base64,test"><img width="1" height="1" src="/1.gif">
                <img style="height:1px;width:1px" src="/hidden.png"><img src="/account/alerts">
                <img src="https://www.head-fi.org/proxy.php?image=https://other.example/track.jpg">
                <img src="/styles/smilies/face.jpg">
            ]]></description>
        """.trimIndent())
        assertNull(row.author)
        assertNull(row.authorProfileUrl)
        assertNull(row.previewImageUrl)
    }

    @Test
    fun atomUsesExplicitProfileAndAvatar() {
        val row = RssThreadListParser.parse("""
            <feed><entry>
                <title>Review</title>
                <link rel="alternate" href="/threads/topic.4/"/>
                <author><name>Max</name><uri>https://www.head-fi.org/members/max.44/</uri>
                <avatar src="https://cdn.head-fi.org/avatars/max.jpg"/></author>
                <content type="html">&lt;img src="/cover.jpg"&gt;</content>
            </entry></feed>
        """.trimIndent(), XenForoUrls.LATEST_THREADS_FEED).threads.single()
        assertEquals("Max", row.author)
        assertEquals("https://www.head-fi.org/members/max.44/", row.authorProfileUrl)
        assertEquals("https://cdn.head-fi.org/avatars/max.jpg", row.authorAvatarUrl)
        assertEquals("https://www.head-fi.org/cover.jpg", row.previewImageUrl)
    }

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("fixtures/$name")) {
            "Missing test fixture: $name"
        }.use { it.readBytes().decodeToString() }

    @Test
    fun `parses the feed into thread summaries`() {
        val page = RssThreadListParser.parse(
            fixture("rss_threads.xml"),
            "https://www.head-fi.org/forums/-/index.rss"
        )

        assertTrue(page.isPartial)
        assertEquals("Headphones (full-size)", page.title)
        assertEquals(2, page.threads.size)
        assertFalse(page.pageNav.hasNext)

        val first = page.threads[0]
        assertEquals(981816, first.threadId)
        assertEquals("AUNE AR3000 Impressions and Discussion thread", first.title)
        assertEquals(
            "https://www.head-fi.org/threads/aune-ar3000-impressions-and-discussion-thread.981816/",
            first.url
        )
        // dc:creator wins over the RSS author email.
        assertEquals("Currawong", first.author)
        assertEquals("Headphones (full-size)", first.forumName)
        assertEquals("Wed, 04 Nov 2026 12:57:16 +0000", first.lastPostTime)
        assertNull(first.replyCount)
        assertNull(first.prefix)

        assertEquals("Alice", page.threads[1].author)
    }

    @Test
    fun `rejects a feed with no items`() {
        val result = runCatching {
            RssThreadListParser.parse("<rss><channel></channel></rss>", XenForoUrls.BASE)
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is XenForoParseException)
    }

    @Test
    fun `builds rss urls only for forum pages`() {
        assertEquals(
            "https://www.head-fi.org/forums/headphones-full-size.4/index.rss",
            XenForoUrls.rssFor("https://www.head-fi.org/forums/headphones-full-size.4/")
        )
        assertEquals(
            "https://www.head-fi.org/forums/headphones-full-size.4/index.rss",
            XenForoUrls.rssFor("https://www.head-fi.org/forums/headphones-full-size.4/page-3")
        )
        assertNull(XenForoUrls.rssFor("https://www.head-fi.org/whats-new/posts/"))
        assertNull(XenForoUrls.rssFor("https://www.head-fi.org/threads/foo.123/"))
    }
}
