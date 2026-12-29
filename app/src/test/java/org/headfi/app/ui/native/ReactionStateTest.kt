package org.headfi.app.ui.native

import org.headfi.app.net.xenforo.ThreadPostsParser
import org.headfi.app.net.xenforo.XenForoUrls
import org.junit.Assert.*
import org.junit.Test

class ReactionStateTest {
    private val direct = """<a href="/posts/8/react?reaction_id=1" data-reaction-id="1">Like</a>"""
    private val picker = """
        <div class="reactionChooser">
          <a href="#" data-reaction-id="1" title="Like"></a>
          <a href="#" data-reaction-id="17" title="Useful"></a>
          <a href="#" data-reaction-id="52" title="Unavailable" aria-disabled="true"></a>
        </div>
    """
    private fun read(
        actions: String = direct, globals: String = picker, loggedIn: Boolean = true,
        body: String = "Hello"
    ) = ThreadPostsParser.parse("""
        <html data-logged-in="$loggedIn"><body>
        <article data-content="post-8" data-author="Test" class="message message--post">
          <div class="bbWrapper">$body</div><div class="actionBar">$actions</div>
        </article>$globals</body></html>
    """, XenForoUrls.BASE + "/threads/amp.72/").posts.single()

    @Test fun chooserRequiresSignedInPostSpecificAction() {
        val post = read()
        assertEquals(listOf(1, 17), post.reactionChoices.map { it.id })
        assertEquals("Useful", post.reactionChoices.last().label)
        assertTrue(read(loggedIn = false).reactionChoices.isEmpty())
        assertTrue(read(actions = "").reactionChoices.isEmpty())
        assertTrue(read(actions = direct.replace("/8/", "/9/")).reactionChoices.isEmpty())
        assertTrue(read(actions = direct.replace("/posts", "https://example.org/posts")).reactionChoices.isEmpty())
    }

    @Test fun ignoreUntrustedMarkupAndReactionSummaries() {
        val fake = """$picker<div class="reactionsBar"><a class="reactionsBar-link">You</a></div>"""
        val post = read(globals = "", body = fake)
        assertEquals(listOf(1), post.reactionChoices.map { it.id })
        assertFalse(post.hasReacted)
        assertNull(post.reactionRequest(0, 17, false))
    }

    @Test fun respectsPostSpecificOptionsAndSelectedAction() {
        val local = """<a href="/posts/8/react?reaction_id=4" class="has-reaction">Wow</a>"""
        val post = read(actions = direct + local)
        assertEquals(listOf(1, 4), post.reactionChoices.map { it.id })
        assertEquals(4, post.initialReaction)
        assertNull(post.reactionRequest(4, 17, false))
        assertEquals(0, post.reactionRequest(4, 4, false)?.next)
    }

    @Test fun readsOnlyActiveConfigurationChoices() {
        val post = read(globals = """<script>XF.extendObject(true, XF.config, {
            reactions: {"1":{"title":"Like"},"9":{"title":"Thanks"},"19":{"title":"Not enabled","active":false}}
        });</script>""")
        assertEquals(listOf(1, 9), post.reactionChoices.map { it.id })
    }

    @Test fun changesExistingReactionWithoutIncreasingCount() {
        val post = read().copy(reactionCount = 4, hasReacted = true, viewerReactionId = 1)
        val request = requireNotNull(post.reactionRequest(post.initialReaction, 17, false))
        assertEquals(17, request.submitted)
        assertEquals(XenForoUrls.BASE + "/posts/8/react?reaction_id=17", request.url)
        assertEquals(4, post.countWithReaction(request.next))
        val remove = requireNotNull(post.reactionRequest(request.next, 0, false))
        assertEquals(17, remove.submitted)
        assertEquals(3, post.countWithReaction(remove.next))
    }

    @Test fun doubleTapOnlyAddsAndNeverTargetsAnotherReaction() {
        val post = read()
        assertEquals(1, post.reactionRequest(0, null, true)?.next)
        assertNull(post.reactionRequest(17, null, true))
        assertNull(post.reactionRequest(1, null, true))
        assertNull(post.reactionRequest(0, 17, true))
        assertNull(read(actions = "").reactionRequest(0, null, true))
        assertEquals(1, post.countWithReaction(17))
        assertEquals(0, post.countWithReaction(0))
    }
}
