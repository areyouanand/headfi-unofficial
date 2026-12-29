package org.headfi.app.net.xenforo

import org.headfi.app.net.xenforo.TextSpan.Kind
import org.junit.Assert.*
import org.junit.Test

class SignatureHtmlTest {
    @Test fun simpleFroalaFormattingPreservesTextAndStylesAcrossEditing() {
        val input = """
            <p>DAC &amp; <b>Amp <em>two</em></b></p>
            <p><br></p>
            <div><a href="https://example.org/setup?a=1&amp;b=2"><u>Chain</u></a><br>🎧</div>
        """.trimIndent()
        val parsed = parseSignatureHtml(input)
        assertTrue(parsed.canEdit)
        assertFalse(parsed.hasImages)
        assertEquals("DAC & Amp two\n\nChain\n🎧", parsed.body.text)
        assertEquals(setOf(Kind.BOLD, Kind.ITALIC), parsed.body.activeStyles(10, 13))
        assertEquals("https://example.org/setup?a=1&b=2", parsed.body.spans.single { it.kind == Kind.LINK }.url)
        assertEquals(parsed.body, parseSignatureHtml(parsed.body.toForumHtml()).body)
        assertEquals("SignatureHtml(redacted)", parsed.toString())
    }

    @Test fun supportedInlineCssMapsToToolbarFormatting() {
        val parsed = parseSignatureHtml(
            """<span style="font-weight: 700; font-style: italic; text-decoration: underline line-through">Amp</span>!"""
        )
        assertTrue(parsed.canEdit)
        assertEquals("<b><i><u><s>Amp</s></u></i></b>!", parsed.body.toForumHtml())
    }

    @Test fun emptyEditorAndLiteralMarkupRemainText() {
        for (input in listOf("", "<br>", "<p><br></p>")) {
            val parsed = parseSignatureHtml(input)
            assertTrue(parsed.canEdit)
            assertEquals("", parsed.body.text)
        }
        val escaped = parseSignatureHtml("&lt;b&gt;A &amp; B&lt;/b&gt;")
        assertEquals("<b>A & B</b>", escaped.body.text)
        assertTrue(escaped.body.spans.isEmpty())
        assertEquals("&lt;b&gt;A &amp; B&lt;/b&gt;", escaped.body.toForumHtml())
    }

    @Test fun imagesAndComplexFormatsArePreviewOnly() {
        val images = parseSignatureHtml("""<p>Audio<img src="https://example.org/image.png"></p>""")
        assertTrue(images.hasImages)
        assertFalse(images.canEdit)
        assertEquals("Audio", images.body.text)
        for (html in listOf(
            "<p align='center'>Audio</p>",
            "<span style='text-align:right'>Audio</span>",
            "<span style='color:#ff0000;font-weight:bold'>Audio</span>",
            "<font size='4'>Audio</font>",
            "<a href='https://example.org/' data-user-id='3'>Audio</a>",
            "<span class='fr-text-gray'>Audio</span>",
            "<ul><li>Audio</li></ul>"
        )) {
            val preview = parseSignatureHtml(html)
            assertFalse(preview.canEdit)
            assertEquals("Audio", preview.body.text)
        }
    }

    @Test fun excludesExecutableElementsAndUnsafeLinkTargets() {
        val parsed = parseSignatureHtml(
            """<script>secret</script><form><textarea>secret</textarea></form><span hidden>secret</span>""" +
                """<span style="display: none">secret</span><a href="javascript:alert(1)">Visible</a>"""
        )
        assertFalse(parsed.canEdit)
        assertEquals("Visible", parsed.body.text)
        assertTrue(parsed.body.spans.isEmpty())
        assertFalse(parsed.toString().contains("Visible"))
        assertFalse(parseSignatureHtml("<a href='mailto:test@example.org'>Email</a>").canEdit)
    }
}
