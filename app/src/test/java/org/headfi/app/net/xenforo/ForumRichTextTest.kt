package org.headfi.app.net.xenforo

import org.headfi.app.net.xenforo.TextSpan.Kind.*
import org.junit.Assert.*
import org.junit.Test

class ForumRichTextTest {
    @Test fun selectionWorksBackwardsAndOnlyRemovesTheSelectedRange() {
        val draft = RichText("abcdef").toggleStyle(6, 0, BOLD).toggleStyle(5, 1, ITALIC)
        assertEquals(setOf(BOLD, ITALIC), draft.activeStyles(4, 2))
        assertEquals(setOf(BOLD), draft.activeStyles(0, 5))
        val cleared = draft.clearStyles(4, 2)
        assertEquals("[B]a[I]b[/I][/B]cd[B][I]e[/I]f[/B]", cleared.toForumBbCode())
        assertEquals("[B]a[I]bcde[/I]f[/B]", draft.toForumBbCode())
        assertEquals(draft, draft.clearStyles(2, 2))
    }

    @Test fun togglingPartiallyFormattedTextFillsTheSelectionThenRemovesIt() {
        val word = RichText("headphones").toggleStyle(0, 4, BOLD)
        val uniform = word.toggleStyle(2, 10, BOLD)
        assertEquals(listOf(TextSpan(0, 10, BOLD)), uniform.spans)
        assertEquals("[B]head[/B]phones", uniform.toggleStyle(4, 10, BOLD).toForumBbCode())
    }

    @Test fun insertionUsesTypingStyleAndMergesAdjacentRanges() {
        val start = RichText("").editBody("A", 0, 0, setOf(UNDERLINE))
            .editBody("AB", 1, 1).editBody("ABC", 2, 2)
        assertEquals(listOf(TextSpan(0, 3, UNDERLINE)), start.spans)
        val end = start.editBody("A-BC", 1, 1, emptySet())
        assertEquals("[U]A[/U]-[U]BC[/U]", end.toForumBbCode())
        assertEquals(start, end.editBody("ABC", 2, 2))
    }

    @Test fun repeatedCharactersUsePreviousSelectionRatherThanLastOccurrence() {
        val text = RichText("aaaa").toggleStyle(1, 3, BOLD)
        assertEquals("a[B]aaa[/B]a", text.editBody("aaaaa", 2, 2).toForumBbCode())
        assertEquals("a[B]a[/B]a", text.editBody("aaa", 2, 2).toForumBbCode())
        assertEquals("aa", text.editBody("aa", 3, 1).toForumBbCode())
    }

    @Test fun autocorrectReplacesTextBeforeCaretAndRetainsFollowingStyles() {
        val start = RichText("I liek bass").toggleStyle(2, 6, ITALIC).toggleStyle(7, 11, STRIKETHROUGH)
        assertEquals("I [I]like[/I] [S]bass[/S]", start.editBody("I like bass", 6, 6).toForumBbCode())
        assertEquals("I [I]love[/I] [S]bass[/S]", start.editBody("I love bass", 2, 6).toForumBbCode())
        assertEquals("I enjoy [S]bass[/S]", start.editBody("I enjoy bass", 2, 6, emptySet()).toForumBbCode())
    }

    @Test fun changesNeverPlaceTagsBetweenAnEmojiSurrogatePair() {
        val start = RichText("a😀b").toggleStyle(1, 3, BOLD)
        assertEquals("a[B]😁[/B]b", start.editBody("a😁b", 3, 3).toForumBbCode())
        assertEquals("a[B]😀🎧[/B]b", start.editBody("a😀🎧b", 3, 3).toForumBbCode())
        assertEquals("ab", start.editBody("ab", 3, 3).toForumBbCode())
    }

    @Test fun crossingSpansBecomeBalancedInBothFormats() {
        val draft = RichText("abcd").toggleStyle(0, 3, BOLD).toggleStyle(2, 4, ITALIC)
        assertEquals("[B]ab[I]c[/I][/B][I]d[/I]", draft.toForumBbCode())
        assertEquals("<b>ab<i>c</i></b><i>d</i>", draft.toForumHtml())
        assertEquals(draft, parseForumBody(draft.toForumBbCode()))
    }

    @Test fun codeAndUnsupportedBlocksKeepTheirLiteralContent() {
        val raw = "[ICODE][B]literal[/B][/ICODE]\n[QUOTE=Alice][U]test[/U][/QUOTE]\n[ATTACH]42[/ATTACH]"
        val draft = parseForumBody(raw)
        assertEquals(CODE, draft.spans.single().kind)
        assertEquals(raw, draft.toForumBbCode())
        assertEquals("[B]open", parseForumBody("[B]open").text)
        assertEquals("[I]mismatch[/B]", parseForumBody("[I]mismatch[/B]").text)
    }

    @Test fun linkRemainsOneDestinationThroughFormattingChanges() {
        val site = "https://example.com/gear?a=1&b=2"
        val link = RichText("Hi Fi").toggleStyle(0, 5, LINK, site).toggleStyle(3, 5, BOLD)
        assertEquals("[URL=$site]Hi [B]Fi[/B][/URL]", link.toForumBbCode())
        assertEquals("""<a href="https://example.com/gear?a=1&amp;b=2">Hi <b>Fi</b></a>""", link.toForumHtml())
        assertEquals(link.toForumBbCode(), parseForumBody("[url='$site']Hi [b]Fi[/b][/url]").toForumBbCode())
        assertEquals("Hi [B]Fi[/B]", link.toggleStyle(0, 5, LINK).toForumBbCode())
        assertEquals(link, link.toggleStyle(0, 5, LINK, "javascript:alert(1)"))
    }

    @Test fun typingAfterALinkDoesNotExtendIt() {
        val draft = parseForumBody("[URL=https://example.com/page]AB[/URL]")
        assertEquals("[URL=https://example.com/page]AXB[/URL]", draft.editBody("AXB", 1, 1).toForumBbCode())
        assertEquals("[URL=https://example.com/page]AB[/URL]!", draft.editBody("AB!", 2, 2).toForumBbCode())
    }

    @Test fun unsafeLinksAndHtmlCannotCreateExecutableElements() {
        for (url in listOf("javascript:alert(1)", "file:///data", "https://example.com/]x",
            "https://user@example.com", "https://example.com/\"onclick", "https://example.com/\nfoo")) {
            assertNull(forumLink(url))
            val invalid = RichText("x", listOf(TextSpan(0, 1, LINK, url)))
            assertEquals("x", invalid.toForumHtml())
            assertEquals("x", invalid.toForumBbCode())
        }
        val raw = parseForumBody("[URL=javascript:alert(1)]bad[/URL]")
        assertFalse(raw.toForumHtml().contains("<a"))
        assertFalse(raw.toForumBbCode().contains("[URL="))
        assertEquals("&lt;script&gt;&amp;<br>hi", RichText("<script>&\nhi").toForumHtml())
    }
}
