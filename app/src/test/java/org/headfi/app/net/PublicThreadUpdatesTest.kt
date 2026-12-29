package org.headfi.app.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.headfi.app.data.ContentRepository
import org.headfi.app.net.xenforo.ForumPost
import org.headfi.app.net.xenforo.PageNav
import org.headfi.app.net.xenforo.ThreadPostsPage
import org.headfi.app.net.xenforo.XenForoMarkup
import org.headfi.app.net.xenforo.XenForoUrls
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class PublicThreadUpdatesTest {
    private val site = XenForoUrls.BASE
    private val page = ThreadPostsPage(
        title = "Private title",
        posts = listOf(ForumPost(52, "Pat", null, null, null, null, null, false, emptyList())),
        pageNav = PageNav(3, 3),
        pageUrl = "$site/threads/private-title.19/page-3?token=secret#post-52",
        csrfToken = "session-only", loggedIn = true
    )
    private val requests = mutableListOf<Request>()
    private val responses = ArrayDeque<Reply>()
    private data class Reply(
        val code: Int = 302, val location: String? = null, val body: String = "", val retry: String? = null
    )
    private var onRequest: (Call) -> Unit = {}
    // The interceptor is terminal. No request reaches DNS, a socket or the site.
    private val base = OkHttpClient.Builder().addInterceptor { chain ->
        requests += chain.request()
        onRequest(chain.call())
        val reply = responses.removeFirstOrNull() ?: Reply(code = 404)
        Response.Builder().request(chain.request()).code(reply.code).protocol(Protocol.HTTP_1_1)
            .message("Synthetic").body(reply.body.toResponseBody()).apply {
                reply.location?.let { header("Location", it) }
                reply.retry?.let { header("Retry-After", it) }
            }.build()
    }.build()
    private var time = 5_000L
    private val updates = PublicThreadUpdates(base, now = { time })
    private val signedIn = object : ContentFetcher {
        override suspend fun get(url: String, headers: Map<String, String>): PagePayload =
            error("Polling must not use the account client")
        override suspend fun postForm(url: String, fields: Map<String, String>): Boolean = error("No POST")
        override suspend fun probe(): String = error("No session probe")
    }
    private val repository = ContentRepository(signedIn, null, updates)

    @After fun cleanup() {
        base.dispatcher.executorService.shutdown()
    }

    @Test fun requestsOnlyNumericLatestAndLeavesTheMatchingPostUnopened() = runBlocking {
        responses += Reply(location = "/threads/public-slug.19/page-4#post-53")
        assertEquals("$site/threads/19/post-53", repository.newPostsUrl(page))
        val request = requests.single()
        assertEquals("$site/threads/19/latest", request.url.toString())
        assertEquals("GET", request.method)
        assertNull(request.body)
        assertNull(request.header("Cookie"))
        assertNull(request.header("Referer"))
        assertNull(request.header("Authorization"))
        assertTrue(request.cacheControl.noStore)
    }

    @Test fun verificationFallsBackToActivityWithoutFetchingThreadOrFollowingChallenge() = runBlocking {
        val listingRequests = mutableListOf<String>()
        var stamp = 1_700_000_025L
        var linkedThread = 19
        val client = object : ContentFetcher by signedIn {
            override suspend fun get(url: String, headers: Map<String, String>): PagePayload {
                listingRequests += url
                assertEquals("no-store", headers["Cache-Control"])
                val html = """
                    <div class="structItem--thread">
                        <div class="structItem-title"><a href="/threads/topic.19/">Topic</a></div>
                        <div class="structItem-cell--latest">
                            <a href="/threads/topic.$linkedThread/latest"><time data-timestamp="$stamp" data-time="11:49 AM">Now</time></a>
                        </div>
                    </div>
                """
                return PagePayload.Html(url, html, XenForoMarkup.meta(html))
            }
        }
        val repo = ContentRepository(client, null, updates)
        val current = page.copy(posts = listOf(page.posts.last().copy(postedAtEpoch = 1_700_000_000L)))
        responses += Reply(303, "/bot/challenge")
        assertEquals("$site/threads/private-title.19/latest", repo.newPostsUrl(current))
        linkedThread = 77
        assertNull(repo.newPostsUrl(current))
        linkedThread = 19
        stamp = 1_700_000_000L
        assertNull(repo.newPostsUrl(current))
        assertNull(repo.newPostsUrl(page))
        assertEquals(listOf("$site/threads/19/latest"), requests.map { it.url.toString() })
        assertEquals(List(4) { "$site/whats-new/posts/" }, listingRequests)
    }

    @Test fun followsOnlyOneCanonicalRedirectForTheSameThread() = runBlocking {
        responses += Reply(301, "/threads/public.19/latest")
        responses += Reply(location = "/threads/public.19/post-54")
        assertEquals("$site/threads/19/post-54", repository.newPostsUrl(page))
        assertEquals(listOf("/threads/19/latest", "/threads/public.19/latest"), requests.map { it.url.encodedPath })
        responses += Reply(301, "/threads/public.19/latest")
        responses += Reply(301, "/threads/renamed.19/latest")
        assertNull(repository.newPostsUrl(page))
        assertEquals(4, requests.size)
    }

    @Test fun skipsNonTailAndUntrustedInputsBeforeNetworking() = runBlocking {
        for (input in listOf(
            page.copy(pageNav = PageNav(3, 4)),
            page.copy(pageNav = PageNav(3, 3, nextUrl = "$site/threads/19/page-4")),
            page.copy(posts = emptyList()),
            page.copy(posts = listOf(page.posts.last().copy(postId = null))),
            page.copy(pageUrl = "https://example.org/threads/19/page-3"),
            page.copy(pageUrl = "$site/conversations/19/page-3"),
            page.copy(pageUrl = "$site/threads/19/add-reply"),
            page.copy(pageUrl = "$site/threads/19/page-4")
        )) assertNull(repository.newPostsUrl(input))
        assertTrue(requests.isEmpty())
    }

    @Test fun ignoresOlderMismatchedOrAmbiguousResults() = runBlocking {
        val redirects = listOf(
            "/threads/19/post-52", "/threads/19/page-2#post-46", "/threads/19/post-53#post-54",
            "/threads/17/latest", "/threads/20/post-53", "/threads/19/page-4", "/threads/19/reply#post-53",
            "/posts/53/", "/login/", "/threads/19/post-53?token=secret", "/threads/spoof%2Fx.19/latest",
            "https://elsewhere.test/threads/19/latest", "//elsewhere.test/threads/19/post-53"
        )
        for (location in redirects) {
            responses += Reply(location = location)
            assertNull(location, repository.newPostsUrl(page))
        }
        assertEquals(redirects.size, requests.size)
    }

    @Test fun directHtmlChecksTheLastPublicPostAndIgnoresUserLinks() = runBlocking {
        val html = """
            <html data-template="thread_view" data-logged-in="false">
            <head><link rel="canonical" href="/threads/title.19/page-4"></head>
            <body><article class="message--post" data-content="post-55">
              <div class="message-header"><a href="/threads/title.19/post-55">#60</a></div>
              <div class="bbWrapper"><div class="message-header"><a href="/threads/19/post-999">#99</a></div></div>
            </article></body></html>
        """.trimIndent()
        responses += Reply(code = 200, body = html)
        assertEquals("$site/threads/19/post-55", repository.newPostsUrl(page))
        for (other in listOf(html.replace("false", "true"), html.replace("title.19/page", "other.90/page"),
            html.replace("thread_view", "login"), html.replace("/post-55", "/post-88"))) {
            responses += Reply(code = 200, body = other)
            assertNull(repository.newPostsUrl(page))
        }
    }

    @Test fun honorsRateLimitsAndDropsRepliesFromAnOldSession() = runBlocking {
        responses += Reply(code = 429, retry = "600")
        assertNull(repository.newPostsUrl(page))
        time += 599_000L
        assertNull(repository.newPostsUrl(page))
        assertEquals(1, requests.size)
        time += 1_000L
        onRequest = { repository.invalidateAll() }
        responses += Reply(location = "/threads/19/post-53")
        assertNull(repository.newPostsUrl(page))
        assertEquals(2, requests.size)
    }

    @Test fun leavingTheThreadCancelsTheUnderlyingCall() = runBlocking {
        val started = CompletableDeferred<Call>()
        val release = CountDownLatch(1)
        onRequest = { started.complete(it); release.await(5, TimeUnit.SECONDS) }
        responses += Reply(location = "/threads/19/post-53")
        val task = launch { repository.newPostsUrl(page) }
        try {
            val call = withTimeout(5_000) { started.await() }
            task.cancelAndJoin()
            assertTrue(call.isCanceled())
        } finally {
            release.countDown()
        }
    }
}
