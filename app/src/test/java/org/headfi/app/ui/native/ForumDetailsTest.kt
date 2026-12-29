package org.headfi.app.ui.native

import org.headfi.app.net.xenforo.SiteField
import org.headfi.app.net.xenforo.SiteForm
import org.headfi.app.net.xenforo.SiteSubmit
import org.junit.Assert.assertEquals
import org.junit.Test

class ForumDetailsTest {
    private val url = "https://www.head-fi.org/forums/music.4/post-thread"
    private fun choice(value: String) = SiteField("poll[responses][]", "Choice", "text", listOf(value))
    private val form = SiteForm(url, "New thread", listOf(
        SiteField("message", "Message", "textarea", listOf("Which one?")),
        choice("Jazz"),
        SiteField("_xfToken", "", "hidden", listOf("test")),
        choice("Folk"),
        SiteField("title", "Title", "text", listOf("Favourite genre")),
        choice("Classical"), choice("Rock")
    ), listOf(SiteSubmit("Post thread")), true, url)

    @Test fun removingMiddleChoicePreservesOtherFieldsAndTheirOrder() {
        val draft = ForumDraft(form)
        draft.removePollChoice(listOf(1, 3, 5, 6), 1)
        assertEquals(listOf(
            "message" to "Which one?",
            "poll[responses][]" to "Jazz",
            "_xfToken" to "test",
            "poll[responses][]" to "Classical",
            "title" to "Favourite genre",
            "poll[responses][]" to "Rock"
        ), draft.entries())
    }

    @Test fun cannotRemoveAnAnswerFromTwoChoicesOrDisplaceAFixedChoice() {
        val draft = ForumDraft(form)
        draft.removePollChoice(listOf(1, 3), 0)
        assertEquals(form.initial(emptyMap()), draft.fields)
        val fixed = form.copy(fields = form.fields.mapIndexed { index, field ->
            if (index == 5) field.copy(readOnly = true) else field
        })
        val guarded = ForumDraft(fixed)
        guarded.removePollChoice(listOf(1, 3, 5, 6), 0)
        assertEquals(fixed.initial(emptyMap()), guarded.fields)
    }
}
