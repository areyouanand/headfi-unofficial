package org.headfi.app.net.xenforo

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class ThreadPollTest {
    private val page = XenForoUrls.BASE + "/threads/best-headphones.824/page-2"
    private val html = """
        <html data-logged-in="true" data-csrf="old"><body>
        <div class="block block--poll" data-poll-id="321">
            <h2 class="block-header">Your favourite headphones?</h2>
            <form action="/threads/best-headphones.824/poll-vote" method="post">
                <label class="iconic"><input type="radio" name="responses[]" value="12"><span class="iconic-label">Open</span></label>
                <label class="iconic"><input type="radio" name="responses[]" value="13">Closed</label>
                <label class="iconic"><input type="radio" name="responses[]" value="14">In-ear</label>
                <button type="submit">Cast vote</button>
            </form>
        </div></body></html>
    """.trimIndent()
    private fun parse(body: String = html) = parseThreadPoll(Jsoup.parse(body, page), page)

    private val liveBallot = """
        <html data-logged-in="true"><body>
        <form class="block" method="post" action="/threads/best-headphones.824/poll/vote">
            <h2 class="block-header">Your favourite headphones?</h2>
            <input type="hidden" name="_xfToken" value="fresh">
            <label><input type="radio" name="responses[]" value="12">Open</label>
            <label><input type="radio" name="responses[]" value="13">Closed</label>
            <button type="submit">Cast vote</button>
            <a href="/threads/best-headphones.824/poll/results">View results</a>
        </form></body></html>
    """

    @Test fun nativeBallotSupportsThreadPollSubpathsWithoutLooseningThreadIdentity() {
        val poll = requireNotNull(parse(liveBallot))
        assertTrue(poll.canVote)
        val vote = requireNotNull(freshThreadVote(poll, setOf("12"), Jsoup.parse(liveBallot, page), page))
        assertEquals(XenForoUrls.BASE + "/threads/best-headphones.824/poll/vote", vote.action)
        assertEquals(listOf("_xfToken" to "fresh", "responses[]" to "12"), vote.fields)
        assertNull(parse(liveBallot.replace(".824/poll/vote", ".825/poll/vote")))
        assertNull(parse(liveBallot.replace("<form ", "<div class=message><form ")))
        assertNull(parse(liveBallot.replace("/poll/vote", "/poll/delete")))
        assertNull(parse(liveBallot.replace(".824/poll/results", ".825/poll/results"))?.resultsUrl)
        assertNull(parse(liveBallot.replace("/poll/results", "/poll/results?_xfToken=bad"))?.resultsUrl)
    }

    @Test fun separateResultsMustMatchOriginalForumAndOptions() {
        val poll = requireNotNull(parse(liveBallot))
        val url = requireNotNull(poll.resultsUrl)
        val result = """<div class="block"><div class="block-body">
           <div class="pollResult"><span class="pollResult-response">Closed</span>
              <span class="pollResult-votes">Votes: 1</span><span class="pollResult-percentage">12.5%</span></div>
           <div class="pollResult"><span class="pollResult-response">Open</span>
              <span class="pollResult-votes">Votes: 7</span><span class="pollResult-percentage">87.5%</span></div>
           <div class="block-row">Total voters 8</div></div></div>"""
        val data = pollResults(poll, Jsoup.parse(result, url), url)
        assertEquals("Total voters 8", data.total)
        assertEquals(87.5f, data.options.last().percent)
        assertFalse(data.canVote)
        assertTrue(runCatching { pollResults(poll, Jsoup.parse(result), url.replace("824", "825")) }.isFailure)
        assertTrue(runCatching { pollResults(poll, Jsoup.parse(result.replace("Open", "Wireless")), url) }.isFailure)
    }

    @Test fun usesCurrentTokenWithDisplayedChoicesOnly() {
        val poll = requireNotNull(parse())
        assertEquals("Your favourite headphones?", poll.question)
        assertTrue(poll.canVote)
        assertEquals(1, poll.maxChoices)
        assertEquals(listOf("Open", "Closed", "In-ear"), poll.options.map { it.text })
        assertFalse(poll.toString().contains("old"))
        val fresh = Jsoup.parse(html.replace("old", "fresh"), page)
        val vote = requireNotNull(freshThreadVote(poll, setOf("13"), fresh, page))
        assertEquals(listOf("_xfToken" to "fresh", "responses[]" to "13"), vote.fields)
        assertEquals(XenForoUrls.BASE + "/threads/best-headphones.824/poll-vote", vote.action)
        assertNull(freshThreadVote(poll, emptySet(), fresh, page))
        assertNull(freshThreadVote(poll, setOf("12", "13"), fresh, page))
        assertNull(freshThreadVote(poll, setOf("999"), fresh, page))
    }

    @Test fun multipleChoiceHonorsLimitAndUsesTheDeclaredPollId() {
        val multi = html.replace("radio", "checkbox").replace("/threads/best-headphones.824/poll-vote", "/polls/321/vote")
            .replace("<form ", """<form data-max-choices="2" """)
        val poll = requireNotNull(parse(multi))
        assertEquals(2, poll.maxChoices)
        val fresh = Jsoup.parse(multi, page)
        val vote = requireNotNull(freshThreadVote(poll, setOf("14", "12"), fresh, page))
        assertEquals(listOf("_xfToken" to "old", "poll_id" to "321", "responses[]" to "12", "responses[]" to "14"), vote.fields)
        assertNull(freshThreadVote(poll, setOf("12", "13", "14"), fresh, page))
        assertFalse(requireNotNull(parse(multi.replace("/polls/321/", "/polls/800/"))).canVote)
    }

    @Test fun rejectsChangedControlsAndUnsafeActions() {
        val poll = requireNotNull(parse())
        listOf(
            html.replace("Open", "Different"),
            html.replace("321", "322"),
            html.replace("true", "false"),
            html.replace(".824/", ".999/"),
            html.replace("/threads/", "https://example.org/threads/"),
            html.replace("poll-vote", "delete"),
            html.replace("old", ""),
            html.replace("<button ", "<button disabled "),
            html.replace("<input ", "<input disabled "),
            html.replace("responses[]", "unrelated")
        ).forEach { revised ->
            assertNull(freshThreadVote(poll, setOf("12"), Jsoup.parse(revised, page), page))
        }
        assertNull(freshThreadVote(poll, setOf("12"), Jsoup.parse(html, page), page.replace("824", "111")))
    }

    @Test fun ignoresMemberMarkupAndNonThreadPolls() {
        listOf("message", "message-body", "bbWrapper", "p-body-sidebar", "is-hidden").forEach { name ->
            assertNull(parse(html.replace("<body>", "<body><div class=\"$name\">").replace("</body>", "</div></body>")))
        }
        assertNull(parse("<h1>A normal thread</h1>"))
    }

    @Test fun readOnlyResultsRetainSiteCountsPercentagesAndSelectedOption() {
        val poll = requireNotNull(parse("""
            <div class="block--poll">
                <h2 class="block-header">Which design?</h2>
                <div class="pollResult pollResult--voted">
                    <div class="pollResult-response">Open</div>
                    <span class="pollResult-votes">8 votes</span><span class="pollResult-percentage">66.7%</span>
                </div>
                <div class="pollResult">
                    <div class="pollResult-response">Closed</div>
                    <div class="pollResult-bar"><i style="width: 33.3%"></i></div>
                </div>
                <div class="block-footer">Total voters 12</div>
            </div>
        """))
        assertFalse(poll.canVote)
        assertEquals("Total voters 12", poll.total)
        assertTrue(poll.options.first().selected)
        assertEquals("8 votes", poll.options.first().count)
        assertEquals(66.7f, requireNotNull(poll.options.first().percent), .001f)
        assertEquals(33.3f, requireNotNull(poll.options.last().percent), .001f)
    }
}
