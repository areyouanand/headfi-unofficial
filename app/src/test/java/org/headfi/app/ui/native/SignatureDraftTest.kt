package org.headfi.app.ui.native

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.headfi.app.net.xenforo.SiteFormParser
import org.headfi.app.net.xenforo.TextSpan.Kind
import org.junit.Assert.*
import org.junit.Test
import org.jsoup.nodes.Entities

class SignatureDraftTest {
    private val address = "https://www.head-fi.org/account/signature"
    private fun signature(content: String, token: String = "test", extra: String = "", attributes: String = ""): SignatureDraft {
        val html = """
            <html data-logged-in="true"><body>
            <h1 class="overlay-title">How to install the app on iOS</h1>
            <form action="/account/signature" method="post">
              <input type="hidden" name="_xfToken" value="$token">
              <textarea name="signature_html" class="js-editor" $attributes>${Entities.escape(content)}</textarea>
              <noscript>
                <textarea name="signature">[B]Fallback[/B]</textarea>
                <button name="wrong">Save</button>
              </noscript>
              <input type="hidden" name="context" value="original">
              $extra
              <button name="save" value="1">Save changes</button>
            </form></body></html>
        """
        return SignatureDraft(SiteFormParser.parse(html, address))
    }

    @Test fun signatureEditorRestoresMarksAndEscapesOnlyOnce() {
        val form = signature("<p><b>Music</b> &amp; gear</p>")
        assertEquals("Signature", form.form.title)
        assertTrue(form.editable)
        assertFalse(form.changed)
        assertTrue(runCatching { form.entries() }.isFailure)
        assertEquals("Music & gear", form.draft.input.text)
        assertEquals(Kind.BOLD, form.original.spans.single().kind)
        form.draft.insert(" <new>")
        assertEquals(listOf(
            "_xfToken" to "test", "signature_html" to "<b>Music</b> &amp; gear &lt;new&gt;",
            "context" to "original", "save" to "1"
        ), form.entries())
        form.draft.undo()
        assertFalse(form.changed)
    }

    @Test fun newSignatureAcceptsStylesAndLinksAndDetectsRemoval() {
        val sign = signature("<p><br></p>")
        assertTrue(sign.editable)
        assertFalse(sign.changed)
        sign.draft.insert("My gear", "https://example.com/list")
        sign.draft.update(sign.draft.input.copy(selection = TextRange(0, 7)))
        sign.draft.toggle(Kind.ITALIC)
        assertEquals("""<a href="https://example.com/list"><i>My gear</i></a>""", sign.entries().toMap()["signature_html"])
        val old = signature("<p>Music</p>")
        old.draft.update(TextFieldValue("  "))
        assertTrue(old.clearing)
        assertTrue(old.changed)
        assertEquals("", old.entries().toMap()["signature_html"])
    }

    @Test fun unsafeOrUnverifiedFormCannotReplaceSignature() {
        for (sign in listOf(
            signature("""<img src="https://example.com/avatar">"""),
            signature("""<span style="color:red">Music</span>"""),
            signature("<p>Music</p>", token = ""),
            signature("<p>Music</p>", extra = """<div class="g-recaptcha"></div>""")
        )) {
            assertFalse(sign.editable)
            sign.draft.insert("Changed")
            assertTrue(runCatching { sign.entries() }.isFailure)
        }
    }

    @Test fun respectsRequiredTextAndServerLengthLimit() {
        val sign = signature("Music", attributes = """required maxlength="7"""")
        sign.draft.insert(" and more")
        assertNotNull(sign.validation())
        assertTrue(runCatching { sign.entries() }.isFailure)
        sign.draft.update(TextFieldValue(""))
        assertEquals("Required", sign.validation())
    }

    @Test fun bbCodeSignatureUsesTheOriginalField() {
        val form = SiteFormParser.parse("""
          <html data-csrf="ok"><form method="post" action="/account/signature">
            <textarea name="signature">[U]Music[/U] </textarea><button>Save</button>
          </form></html>
        """, address)
        val sign = SignatureDraft(form)
        assertEquals("Music ", sign.original.text)
        sign.draft.insert("gear")
        assertEquals("[U]Music[/U] gear", sign.entries().toMap()["signature"])
    }
}
