package org.headfi.app.net.xenforo

import org.junit.Assert.*
import org.junit.Test

class ForumWriteParserTest {
    private val site = XenForoUrls.BASE
    private val create = "$site/forums/portable.4/post-thread"
    private val edit = "$site/posts/9001/edit"
    private val thread = fixture("forum_new_thread.html")
    private val post = fixture("forum_post_edit.html")

    @Test fun routesOnlySiteReadLinksForTheTwoEditors() {
        assertTrue(ForumWriteParser.isCreate("$create?prefix_id=6"))
        assertTrue(ForumWriteParser.isCreate("$site/forums/4/post-thread/"))
        assertTrue(ForumWriteParser.isEdit("$edit/"))
        for (path in listOf(
            "$create?_xfToken=secret", "$create?prefix_id=6&prefix_id=4", "$create?prefix_id=-1",
            "$site/forums/4/create-thread", "$site/forums/x%2Fy.4/post-thread", "$site/forums/0/post-thread",
            "$site/posts/9001/save", "$edit?delete=1", "$edit#other", "https://invalid.test/posts/9001/edit"
        )) {
            assertFalse(path, ForumWriteParser.isCreate(path) || ForumWriteParser.isEdit(path))
        }
    }

    @Test fun creationPreservesServerPrefixTagsAttachmentContextAndRequiredTitle() {
        val form = ForumWriteParser.parse(thread, create, "$site/forums/4/post-thread")
        assertNull(form.unsupported)
        assertEquals("Post thread", form.primary.label)
        assertEquals("demo-token", form.csrf)
        assertEquals("message", form.fields.single { it.editor }.name)
        val title = form.fields.indexOfFirst { it.name == "title" }
        assertEquals("text", form.fields[title].type)
        assertEquals(150, form.fields[title].limit)
        assertTrue(title in form.validate(form.initial(emptyMap())))
        assertEquals(listOf("0", "4", "6"), form.fields.single { it.name == "prefix_id" }.choices.map { it.value })
        assertTrue(form.fields.single { it.file }.multiple)
        assertTrue(form.uploadUrl!!.contains("node_id"))
        val values = form.initial(mapOf("title" to "New thread", "message" to "[B]Hello[/B]", "tags" to "portable, travel"))
        assertTrue(form.validate(values).isEmpty())
        val entries = form.entries(values, form.primary)
        assertTrue("tags" to "portable, travel" in entries)
        assertTrue("message" to "[B]Hello[/B]" in entries)
        assertTrue("attachment_hash" to "demo-upload" in entries)
        assertFalse(entries.any { it.first.startsWith("poll[") })
    }

    @Test fun creatingAPollRequiresAQuestionAndTwoDistinctResponses() {
        val form = ForumWriteParser.parse(thread, create)
        val poll = checkNotNull(ForumWriteParser.poll(form))
        assertEquals(6, poll.answers.size)
        val values = form.initial(mapOf("discussion_type" to "poll")).toMutableList()
        assertTrue(poll.indices.all { form.active(it, values) })
        assertTrue(poll.question in ForumWriteParser.validatePoll(form, values))
        values[poll.question] = listOf("What matters most on a flight?")
        values[poll.answers.first()] = listOf("Comfort")
        assertTrue(ForumWriteParser.validatePoll(form, values).isNotEmpty())
        values[poll.answers[1]] = listOf("comfort  ")
        assertTrue(poll.answers[1] in ForumWriteParser.validatePoll(form, values))
        values[poll.answers[1]] = listOf("Isolation")
        assertTrue(ForumWriteParser.validatePoll(form, values).isEmpty())
        val entries = form.entries(values, form.primary)
        assertEquals(listOf("Comfort", "Isolation"), entries.filter { it.first == "poll[responses][]" }.map { it.second })
        assertTrue("poll[change_vote]" to "1" in entries)
        values[checkNotNull(poll.type)] = listOf("discussion")
        assertTrue(ForumWriteParser.validatePoll(form, values).isEmpty())
        assertFalse(form.entries(values, form.primary).any { it.first.startsWith("poll[") })
    }

    @Test fun inlineOptionalPollDoesNotRequireFieldsUntilEdited() {
        val inline = thread.lines().filterNot { "discussion_type" in it }.joinToString("\n")
            .replace("data-max-responses=\"6\"", "")
        val form = ForumWriteParser.parse(inline, create)
        val poll = checkNotNull(ForumWriteParser.poll(form))
        assertNull(poll.type)
        assertEquals(2, poll.answers.size)
        val values = form.initial(emptyMap()).toMutableList()
        assertTrue(ForumWriteParser.validatePoll(form, values).isEmpty())
        values[poll.answers[0]] = listOf("Comfort")
        assertTrue(poll.question in ForumWriteParser.validatePoll(form, values))
    }

    private val repeatingForm get() = """
        <html data-logged-in="true" data-csrf="token"><body>
        <form method="post" action="/forums/portable.4/post-thread">
          <input name="title"><textarea name="message"></textarea>
          <label><input type="radio" name="discussion_type" value="discussion" checked>Discussion</label>
          <label><input type="radio" name="discussion_type" value="poll">Poll</label>
          <input name="poll[question]">
          <div data-xf-init="field-adder"><input name="poll[new_responses][]" placeholder="Poll choice…"></div>
          <label><input name="poll[max_votes_type]" type="radio" value="single" checked>Single choice</label>
          <label><input name="poll[max_votes_type]" type="radio" value="number">Number</label>
          <input name="poll[max_votes_value]" type="number" value="2">
          <label><input type="checkbox" name="poll[close]" value="1">Close this poll</label>
          <input name="poll[close_length]" type="number" value="7">
          <select name="poll[close_units]"><option value="days">Days</option></select>
          <input type="hidden" name="tags" data-xf-init="token-input" value="">
          <button>Post thread</button>
        </form></body></html>
    """

    @Test fun liveSingleResponseAdderCreatesAnEditablePollWithOnlyFilledChoices() {
        val form = ForumWriteParser.parse(repeatingForm, create)
        val poll = requireNotNull(ForumWriteParser.poll(form))
        assertTrue(poll.answers.size >= 3)
        val data = form.initial(mapOf("discussion_type" to "poll", "tags" to "dac, amp")).toMutableList()
        data[poll.question] = listOf("Headphones?")
        data[poll.answers[0]] = listOf("Open")
        assertTrue(ForumWriteParser.validatePoll(form, data).isNotEmpty())
        data[poll.answers[1]] = listOf("Closed")
        assertTrue(ForumWriteParser.validatePoll(form, data).isEmpty())
        val entries = form.entries(data, form.primary)
        assertEquals(listOf("Open", "Closed"), entries.filter { it.first == "poll[new_responses][]" }.map { it.second })
        assertTrue("tags" to "dac, amp" in entries)
        assertFalse(entries.any { it.first == "poll[max_votes_value]" || it.first.startsWith("poll[close") })
        data[requireNotNull(poll.type)] = listOf("discussion")
        assertFalse(form.entries(data, form.primary).any { it.first.startsWith("poll[") })
    }

    @Test fun maxVotesAndCloseTimeOnlySubmitWhenActivated() {
        val form = ForumWriteParser.parse(repeatingForm, create)
        val poll = requireNotNull(ForumWriteParser.poll(form))
        val data = form.initial(mapOf("discussion_type" to "poll", "poll[max_votes_type]" to "number",
            "poll[close]" to "1", "poll[max_votes_value]" to "3")).toMutableList()
        data[poll.question] = listOf("Headphones?")
        data[poll.answers[0]] = listOf("Open")
        data[poll.answers[1]] = listOf("Closed")
        val max = form.fields.indexOfFirst { it.name == "poll[max_votes_value]" }
        assertTrue(max in ForumWriteParser.validatePoll(form, data))
        data[max] = listOf("2")
        assertTrue(ForumWriteParser.validatePoll(form, data).isEmpty())
        val entries = form.entries(data, form.primary)
        assertTrue("poll[max_votes_value]" to "2" in entries)
        assertTrue("poll[close_length]" to "7" in entries)
        assertTrue("poll[close_units]" to "days" in entries)
    }

    @Test fun plainHiddenTagsAndSingleNonRepeatableInputStayHidden() {
        val html = repeatingForm.replace("field-adder", "static").replace("token-input", "static")
        val form = ForumWriteParser.parse(html, create)
        assertNull(ForumWriteParser.poll(form))
        assertTrue(form.fields.single { it.name == "tags" }.hidden)
    }

    @Test fun editChoosesTheOriginalBbCodeAndPreservesHiddenEditVersion() {
        val form = ForumWriteParser.parse(post, edit)
        assertNull(form.unsupported)
        val editor = form.fields.single { it.editor }
        assertEquals("message", editor.name)
        assertTrue(editor.value.contains("[B]AKG K371[/B]"))
        assertFalse(form.fields.any { it.name == "message_html" })
        assertEquals("Save changes", form.submitters.single().label)
        val fields = form.entries(form.initial(mapOf("message" to "Revised", "reason" to "Typo")), form.primary)
        assertTrue("reason" to "Typo" in fields)
        assertTrue("last_edit_date" to "1700000000" in fields)
        assertEquals(listOf("Revised"), fields.filter { it.first == "message" }.map { it.second })
    }

    @Test fun htmlOnlyEditorsPreserveSimpleFormattingOrRequireSiteEditing() {
        val htmlOnly = post.lines().filterNot { "<noscript>" in it }.joinToString("\n")
        val form = ForumWriteParser.parse(htmlOnly, edit)
        assertNull(form.unsupported)
        assertEquals("message_html", form.fields.single { it.editor }.name)
        assertTrue(form.fields.single { it.editor }.value.contains("[B]AKG K371[/B]"))
        val image = htmlOnly.replace("AKG K371", "&lt;img src=&quot;/unknown&quot;&gt;")
        assertNotNull(ForumWriteParser.parse(image, edit).unsupported)
        val challenge = htmlOnly.replace("</form>", """<div class="cf-turnstile"></div></form>""")
        assertTrue(ForumWriteParser.parse(challenge, edit).unsupported.orEmpty().contains("verification"))
    }

    @Test fun rejectsMismatchesGuestsEmbeddedControlsAndPreviewOnlyForms() {
        assertNull(SiteFormParser.page(thread, create).form)
        assertNull(SiteFormParser.page(post, edit).form)
        invalid(thread, create, "$site/forums/5/post-thread")
        invalid(post, edit, "$site/posts/9002/edit")
        invalid(thread.replace("portable.4", "portable.7"), create)
        invalid(thread.replace("name=\"title\"", "name=\"other\""), create)
        invalid(thread.replace("data-logged-in=\"true\"", "data-logged-in=\"false\""), create)
        invalid(thread.replace("demo-token", ""), create)
        invalid(thread.replace("method=\"post\"", "method=\"get\""), create)
        invalid(thread.replace("context[node_id]=4", "context[node_id]=9"), create)
        invalid(post.replace("/posts/9001/edit", "/posts/9002/edit"), edit)
        invalid(post.replace("<form ", """<div class="bbWrapper"><form """).replace("</form>", "</form></div>"), edit)
        invalid(post.replace("Save changes", "Delete"), edit)
        invalid(post.replace("class=\"button--primary\"", """formaction="/posts/9002/save""""), edit)
    }

    private fun invalid(html: String, resolved: String, requested: String = resolved) {
        assertTrue(runCatching { ForumWriteParser.parse(html, resolved, requested) }.exceptionOrNull() is XenForoParseException)
    }

    private fun fixture(name: String): String = checkNotNull(
        javaClass.classLoader?.getResourceAsStream("fixtures/$name")
    ).bufferedReader().use { it.readText() }
}
