package org.headfi.app.net.xenforo

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class SiteFormParserTest {
    private val url = "https://www.head-fi.org/conversations/add"
    private val signature = "https://www.head-fi.org/account/signature"
    private val installer = """
        <div class="overlay">
          <div class="overlay-content">
            <h1 class="overlay-title">How to install the app on iOS</h1>
            <div class="blockMessage">Add this site to your Home Screen</div>
            <form action="/account/preferences" method="post"><button>Save preferences</button></form>
          </div>
        </div>
    """.trimIndent()

    @Test fun signatureEditorUsesTheRealFormEvenWithAnEarlierInstallOverlay() {
        val html = """
            <html data-csrf="token"><body>
            $installer
            <h1 class="head-fi_generic_page_title">Head-Fi</h1>
            <main class="p-body-pageContent">
              <form action="/account/account-details" method="post"><input name="username"><button>Save</button></form>
              <form action="/account/signature/" method="post">
                <textarea name="signature">[B]My headphones[/B]</textarea>
                <button formaction="/account/preferences">Save</button>
                <button type="submit" formmethod="get">Save</button>
                <button type="submit" name="preview" value="1">Preview</button>
                <button type="submit" name="save" value="1">Save changes</button>
              </form>
            </main></body></html>
        """.trimIndent()
        val page = SiteFormParser.page(html, "$signature/?from=menu")
        assertEquals("Signature", page.title)
        assertNull(page.notice)
        val form = checkNotNull(page.form)
        assertEquals("Signature", form.title)
        assertEquals("$signature/", form.action)
        assertEquals("Save changes", form.submitters.single().label)
        assertEquals("token", form.csrf)
        assertEquals("[B]My headphones[/B]", form.fields.single { it.editor }.value)
        assertNull(form.unsupported)
        assertEquals(listOf("signature" to "New text", "_xfToken" to "token", "save" to "1"),
            form.entries(form.initial(mapOf("signature" to "New text")), form.primary))
    }

    @Test fun signatureRequiresTheMatchingPostAndAnEnabledEditorAndSaveControl() {
        val real = """<form action="/account/signature" method="post">
            <input name="_xfToken" value="token">
            <textarea name="signature"></textarea><button>Save</button></form>"""
        for (other in listOf(
            installer,
            real.replace("/account/signature", "/account/preferences"),
            real.replace("post", "get"),
            real.replace("name=\"signature\"", "name=\"about\""),
            real.replace("<textarea ", "<textarea readonly "),
            real.replace("<textarea ", "<textarea disabled "),
            real.replace("<textarea ", "<input name=\"email\"><textarea "),
            real.replace("<button>", "<button disabled>"),
            real.replace("Save", "Preview"),
            real.replace("<button>", """<button formaction="/account/banner">"""),
            """<div class="bbWrapper">$real</div>"""
        )) {
            val page = SiteFormParser.page(other, signature)
            assertEquals("Signature", page.title)
            assertNull(page.form)
        }
        val redirect = SiteFormParser.page(real.replace("signature", "about").replace("/account/about", "/account/account-details"),
            "https://www.head-fi.org/account/account-details", signature)
        assertEquals("Signature", redirect.title)
        assertNull(redirect.form)
    }

    @Test fun signatureSupportsXenForoBodyNamesAndHonorsHtmlAndSessionWarnings() {
        for (name in listOf("signature", "signature_html", "message", "message_html")) {
            val html = """
                <html data-csrf="token"><form method="post">
                  <input type="hidden" name="signature" value="">
                  <textarea name="$name">My setup</textarea>
                  <button type="submit">Save</button>
                </form></html>
            """.trimIndent()
            val form = SiteFormParser.parse(html, signature)
            assertEquals(name, form.fields.single { it.editor }.name)
            assertEquals(1, form.fields.count { it.name in SiteFormParser.signatureNames })
            assertNull(form.unsupported)
            if (name.endsWith("_html")) {
                val rich = html.replace("My setup", "&lt;p&gt;My setup&lt;/p&gt;")
                assertEquals(SiteFormParser.EXISTING_HTML, SiteFormParser.parse(rich, signature).unsupported)
                val noToken = SiteFormParser.parse(rich.replace("data-csrf=\"token\"", ""), signature)
                assertTrue(noToken.unsupported.orEmpty().contains("session token"))
                val challenge = rich.replace("<button", """<div class="cf-turnstile"></div><button""")
                assertTrue(SiteFormParser.parse(challenge, signature).unsupported.orEmpty().contains("verification"))
            }
        }
    }

    @Test fun meaningfulPageTitleWinsOverInstallationInstructionsAndNotices() {
        val html = """
            <html data-csrf="token"><body>
              $installer
              <div class="notice"><h1>Important announcement</h1></div>
              <h1 class="p-title-value head-fi_generic_page_title">Start a conversation</h1>
              <div class="p-body-pageContent">
                <div class="blockMessage blockMessage--warning">Choose at least one recipient</div>
                <form method="post" action="/conversations/add">
                  <textarea name="message"></textarea><button>Start</button>
                </form>
              </div>
            </body></html>
        """.trimIndent()
        val page = SiteFormParser.page(html, url)
        assertEquals("Start a conversation", page.title)
        assertEquals("Start a conversation", page.form?.title)
        assertEquals("Choose at least one recipient", page.notice)
        assertEquals(url, page.form?.action)
    }

    @Test fun anUnscopedInstallHeadingCannotReplaceTheFormsOwnLabel() {
        val html = """
            <h1>How to install the app on iOS</h1>
            <form method="post">
              <legend>Conversation details</legend>
              <textarea name="message"></textarea>
              <button>Start</button>
            </form>
        """.trimIndent()
        assertEquals("Conversation details", SiteFormParser.page(html, url).title)
        val dialog = """
            $installer
            <div class="overlay">
              <h1 class="overlay-title">New conversation</h1>
              <div class="overlay-content">
                <form method="post" action="/conversations/add">
                  <textarea name="message"></textarea><button>Start</button>
                </form>
              </div>
            </div>
        """.trimIndent()
        assertEquals("New conversation", SiteFormParser.page(dialog, url).title)
    }

    @Test fun carriesCsrfAndRepeatedHiddenFieldsWithoutAllowingPrefillToReplaceThem() {
        val form = SiteFormParser.parse("""
            <html data-csrf="token"><body>
            <div class="p-nav"><form action="/search/"><input name="query"></form></div>
            <h1>Start a conversation</h1>
            <form method="post" action="/conversations/add">
              <input type="hidden" name="ids[]" value="11">
              <input type="hidden" name="ids[]" value="12">
              <label for="recipients">Participants</label>
              <input name="recipients" id="recipients" required>
              <textarea name="message" required>Line 1
Line 2</textarea>
              <button type="submit" name="commit" value="1">Start</button>
            </form>
        """.trimIndent(), url)
        assertTrue(form.post)
        assertEquals("Start a conversation", form.title)
        assertEquals("Participants", form.fields.first { it.name == "recipients" }.label)
        assertEquals("token", form.csrf)
        val values = form.initial(mapOf("_xfToken" to "ignored", "ids[]" to "ignored", "recipients" to "Lee"))
        assertEquals(listOf(
            "ids[]" to "11", "ids[]" to "12", "recipients" to "Lee",
            "message" to "Line 1\nLine 2", "_xfToken" to "token", "commit" to "1"
        ), form.entries(values, form.primary))
        assertTrue(form.validate(values).isEmpty())
        assertEquals("Required", form.validate(form.initial(emptyMap()))[2])
    }

    @Test fun onlyOffersPermittedTargetsAndExcludesPostContent() {
        listOf("https://elsewhere.test/conversations/add", "/login/", "/account/security",
            "/logout", "javascript:alert(1)", "//cdn.head-fi.org/messages/").forEach { path ->
            val form = Jsoup.parse("""<form action="$path" method="post"><button>Send</button></form>""", url)
            assertNull(path, SiteFormParser.from(form.selectFirst("form")!!))
        }
        val doc = Jsoup.parse("""
            <div class="bbWrapper"><form action="/members/joe.1/follow" method="post"><button>Follow</button></form></div>
            <form action="/conversations/add" method="post"><input type="password" name="pass"></form>
            <form action="/conversations/add" method="post"><button formaction="https://evil.test/conversations/add">Send</button></form>
        """.trimIndent(), url)
        assertTrue(doc.select("form").all { SiteFormParser.from(it) == null })
    }

    @Test fun missingTokenAndCaptchaHaveAnExplicitUnsupportedState() {
        assertNotNull(SiteFormParser.parse("""<form method="post"><button>Send</button></form>""", url).unsupported)
        assertNotNull(SiteFormParser.parse("""
            <form method="post"><input type="hidden" name="_xfToken" value="ok">
                <div class="cf-turnstile"></div><button>Send</button></form>
        """.trimIndent(), url).unsupported)
    }

    @Test fun categoryAndFilterFormsRespectSelectedOptionsAndGetEncoding() {
        val form = SiteFormParser.parse("""
            <form method="get" action="/classifieds/?type=old&amp;keep=yes">
              <select name="type">
                <option value="ignored" disabled selected>Unavailable</option>
                <option value="wanted">Wanted</option>
                <option value="for sale" selected>For sale</option>
              </select>
              <select multiple name="cat[]"><option value="3" selected>Audio</option><option value="4" selected>Gear</option></select>
              <input type="hidden" name="_xfToken" value="not-for-get">
              <input name="skip" disabled>
              <button>Apply</button>
            </form>
        """.trimIndent(), "https://www.head-fi.org/classifieds/filters")
        val initial = form.initial(emptyMap())
        assertFalse(form.post)
        assertEquals(listOf("for sale"), initial[0])
        assertEquals(listOf("3", "4"), initial[1])
        val destination = form.query(initial, form.primary)
        assertTrue(destination.contains("keep=yes"))
        assertTrue(destination.contains("type=for%20sale"))
        assertFalse(destination.contains("old"))
        assertFalse(destination.contains("_xfToken"))
        assertFalse(destination.contains("skip"))
    }

    @Test fun disablerGroupsAndSubmitChoicesArePreserved() {
        val form = SiteFormParser.parse("""
            <html data-csrf="token"><form method="post" action="/classifieds/listing.9/edit">
                <ul><li>
                    <label><input type="checkbox" name="delivery" value="1">Delivery</label>
                    <ul class="inputChoices-dependencies"><li><input required name="country"></li></ul>
                </li></ul>
                <input type="radio" name="currency" value="USD" checked>
                <input type="radio" name="currency" value="EUR">
                <button type="button">Attach</button>
                <button type="submit" name="save" value="1">Save changes</button>
                <button type="submit" name="delete" value="1">Delete</button>
            </form></html>
        """.trimIndent(), "https://www.head-fi.org/classifieds/listing.9/edit")
        val initial = form.initial(emptyMap())
        assertTrue(form.validate(initial).isEmpty())
        assertEquals(listOf("currency" to "USD", "_xfToken" to "token", "save" to "1"),
            form.entries(initial, form.primary))
        val selected = form.initial(mapOf("delivery" to "1", "currency" to "EUR"))
        assertEquals("Required", form.validate(selected)[1])
        assertTrue(form.entries(selected, form.primary).contains("currency" to "EUR"))
        assertFalse(form.destructive(form.primary))
        assertTrue(form.destructive(form.submitters.last()))
    }

    @Test fun onlyUploadsToAnOfferedSiteEndpoint() {
        val form = SiteFormParser.parse("""
            <html data-csrf="ok"><form method="post" action="/conversations/demo.4/insert-reply">
                <textarea name="message"></textarea>
                <div data-upload-url="https://evil.example/attachments/upload"></div>
                <div data-upload-url="/attachments/upload?hash=one"></div>
                <input type="hidden" name="attachment_hash" value="one">
                <input type="file" accept="image/*" name="upload" multiple>
                <button>Send reply</button>
            </form></html>
        """.trimIndent(), url)
        assertEquals("https://www.head-fi.org/attachments/upload?hash=one", form.uploadUrl)
        val file = form.fields.single { it.file }
        assertEquals("upload", file.name)
        assertTrue(file.multiple)
        assertEquals(listOf("image/*"), file.accept)
        assertTrue(form.entries(form.initial(emptyMap()), form.primary).contains("attachment_hash" to "one"))
    }

    @Test fun listsOnlyCreateLinksWhenTheSiteOffersACategoryChooser() {
        val result = SiteFormParser.page("""
            <h1>Post listing</h1>
            <a href="/classifieds/categories/amps.2/add">Amplifiers</a>
            <a href="https://example.test/classifieds/add">Elsewhere</a>
            <a href="/classifieds/listing.4/">A listing</a>
        """.trimIndent(), "https://www.head-fi.org/classifieds/add")
        assertNull(result.form)
        assertEquals(listOf(SiteOption("https://www.head-fi.org/classifieds/categories/amps.2/add", "Amplifiers")), result.categories)
    }

    @Test fun signedOutListingFiltersUseTheirOwnMenuLabelsAndAllowMultipleShipsToValues() {
        val page = SiteFormParser.page("""
            <h1 class="head-fi_generic_page_title">Head-Fi</h1>
            <form method="post" action="/classifieds/filters">
                <div class="menu-row">Minimum price:
                    <div class="u-inputSpacer"><input name="min_price" type="number"></div>
                </div>
                <div class="menu-row">Ships to:
                    <select multiple name="listing_field[ships_to][]">
                      <option value="eee" selected>Europe</option>
                      <option value="abb" selected>Asia</option>
                    </select>
                </div>
                <button type="submit">Filter</button>
            </form>
        """.trimIndent(), "https://www.head-fi.org/classifieds/filters")
        assertEquals("Filter listings", page.title)
        val form = checkNotNull(page.form)
        assertNull(form.unsupported)
        assertTrue(form.post)
        assertEquals(listOf("Minimum price", "Ships to"), form.fields.map { it.label })
        assertEquals(listOf("eee", "abb"), form.fields[1].defaults)
    }

    @Test fun prefersSiteRecipientAndEscapesMessageHtml() {
        val form = SiteFormParser.parse("""
            <html data-csrf="token"><form method="post">
              <input name="recipients" value="Aki">
              <textarea name="message_html"></textarea>
              <button>Start conversation</button>
            </form></html>
        """.trimIndent(), url)
        val values = form.initial(mapOf("recipients" to "Lee", "message" to "[B]Hello[/B] <b>message</b>"))
        val entries = form.entries(values, form.primary).toMap()
        assertEquals("Aki", entries["recipients"])
        assertEquals("<b>Hello</b> &lt;b&gt;message&lt;/b&gt;", entries["message_html"])
    }

    @Test fun validatesTheActualFileAndListingLimitsAndNeverLogsPrivateFields() {
        val form = SiteFormParser.parse("""
            <form method="post" action="/classifieds/add">
              <input name="_xfToken" value="private-token">
              <input type="number" name="price" min="1" max="99">
              <input name="title" minlength="3" maxlength="30">
              <input type="file" name="photo" accept="image/*" required>
              <button>Post listing</button>
            </form>
        """.trimIndent(), "https://www.head-fi.org/classifieds/add")
        assertTrue(form.fields.first().hidden)
        assertFalse(form.fields.toString().contains("private-token"))
        val invalid = form.initial(mapOf("price" to "0", "title" to "AB"))
        assertEquals(setOf(1, 2, 3), form.validate(invalid).keys)
        val valid = form.initial(mapOf("price" to "24.50", "title" to "Headphones"))
        assertTrue(form.validate(valid, setOf(3)).isEmpty())
    }
}
