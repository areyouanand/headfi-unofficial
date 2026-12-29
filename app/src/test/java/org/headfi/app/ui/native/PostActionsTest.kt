package org.headfi.app.ui.native

import org.headfi.app.net.xenforo.PostBlock
import org.headfi.app.net.xenforo.RichText
import org.headfi.app.net.xenforo.TextSpan
import org.junit.Assert.assertEquals
import org.junit.Test

class PostActionsTest {
    @Test fun copyPreservesParagraphsQuoteAttributionAndDisplayedLinkText() {
        val text = listOf(
            PostBlock.Paragraph(RichText("My setup", listOf(TextSpan(3, 8, TextSpan.Kind.LINK, "https://example.org")))),
            PostBlock.Quote("An amp\nand a DAC", author = "Sam"),
            PostBlock.Image("https://example.org/amp.jpg", "Photo"),
            PostBlock.Paragraph(RichText("Also a cable."))
        ).copyablePostText()
        assertEquals("My setup\n\n> Sam\n> An amp\n> and a DAC\n\nAlso a cable.", text)
    }

    @Test fun noTextActionForMediaOrSiteButtonsAlone() {
        val content = listOf(
            PostBlock.Image("https://example.org/amp.jpg"),
            PostBlock.SiteContent("Reveal spoiler on Head-Fi")
        )
        assertEquals("", content.copyablePostText())
    }
}
