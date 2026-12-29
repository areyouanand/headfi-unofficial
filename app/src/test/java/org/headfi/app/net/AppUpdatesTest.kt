package org.headfi.app.net

import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AppUpdatesTest {
    private val repository = "areyouanand/headfi-unofficial"
    private val releases = "https://github.com/$repository/releases/tag/"

    private fun release(tag: String = "v2.3.0") = JSONObject()
        .put("tag_name", tag).put("draft", false).put("prerelease", false).put("html_url", releases + tag)

    private fun inspect(
        json: String = release().toString(), current: String = "2.2.3", code: Int = 200,
        request: Request = AppUpdates.request(),
        body: ResponseBody = json.toResponseBody("application/json; charset=utf-8".toMediaType())
    ) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        .code(code).message("test").body(body).build().use { AppUpdates.inspect(it, current) }

    @Test fun requestHasNoSessionOrDeviceInformationAndCannotFollowRedirects() {
        val request = AppUpdates.request()
        assertEquals("https://api.github.com/repos/$repository/releases/latest", request.url.toString())
        assertEquals("GET", request.method)
        assertEquals(setOf("Accept", "User-Agent", "Cache-Control"), request.headers.names())
        assertEquals("no-store", request.header("Cache-Control"))
        val client = AppUpdates.client
        assertSame(CookieJar.NO_COOKIES, client.cookieJar)
        assertTrue(client.interceptors.isEmpty())
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertFalse(client.retryOnConnectionFailure)
        assertTrue(client.callTimeoutMillis in 1..15_000)
    }

    @Test fun stableUpdateWinsOverPreviewAndNeverUsesAnAssetURL() {
        val payload = release().put("browser_download_url", "https://elsewhere.test/app.apk").toString()
        val available = UpdateResult.Available("2.3.0", releases + "v2.3.0")
        for (version in listOf("2.3.0-preview", "v2.3.0-rc.10+12", "2.2.99", "1.12.3")) {
            assertEquals(version, available, inspect(payload, version))
        }
        for (version in listOf("2.3.0", "2.3.0+build.34", "2.10.0", "3.0.0-preview")) {
            assertEquals(version, UpdateResult.UpToDate, inspect(payload, version))
        }
        assertEquals(UpdateResult.Error, inspect(current = "unknown"))
    }

    @Test fun numericComponentsAndPrereleaseIdentifiersFollowSemVer() {
        val list = listOf("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
            "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.10", "1.0.9999999999999")
        list.map { requireNotNull(ReleaseVersion.parse(it)) }.zipWithNext().forEach { (a, b) ->
            assertTrue(a < b)
            assertTrue(b > a)
        }
        assertEquals(0, ReleaseVersion.parse("v1.0.0+00")!!.compareTo(ReleaseVersion.parse("1.0.0+different")!!))
    }

    @Test fun missingDraftAndPreviewReleasesAreNotOffered() {
        assertEquals(UpdateResult.NoRelease, inspect(code = 404))
        for (flag in listOf("draft", "prerelease")) {
            assertEquals(UpdateResult.NoRelease, inspect(release().put(flag, true).toString()))
            assertEquals(UpdateResult.Error, inspect(release().put(flag, "false").toString()))
            assertEquals(UpdateResult.Error, inspect(release().apply { remove(flag) }.toString()))
        }
        assertEquals(UpdateResult.NoRelease, inspect(release("v2.3.0-beta.1").toString()))
    }

    @Test fun rejectInvalidTagsAndAnyNonmatchingReleasePage() {
        for (tag in listOf("2.3.0", "vv2.3.0", "v2.03.0", "v2.3", "v2.3.0.1", "v2.3.0-01", "v2.3.0-",
            "v2.3.0+", "v2.3.0+abc+test", "v2.3.0-a..b", "v2.3.0/../latest", "v2.3.0%2fother", "v2.3.0 ")) {
            assertEquals(tag, UpdateResult.Error, inspect(release(tag).toString()))
        }
        val page = releases + "v2.3.0"
        for (url in listOf(releases + "v2.3.1", "$page?redirect=other", "$page#file", "$page/../other",
            page.replace("github.com", "github.com.example.test"), page.replace("https:", "http:"),
            page.replace("areyouanand", "someone"), page.replace("github.com", "user@github.com"))) {
            assertEquals(url, UpdateResult.Error, inspect(release().put("html_url", url).toString()))
        }
        val changed = AppUpdates.request().newBuilder().url("https://api.github.com/repos/other/project/releases/latest").build()
        assertEquals(UpdateResult.Error, inspect(request = changed))
    }

    @Test fun apiFailuresInvalidDocumentsAndOversizedResponsesReturnErrors() {
        for (status in listOf(204, 301, 302, 403, 429, 500)) assertEquals(UpdateResult.Error, inspect(code = status))
        for (text in listOf("", "{", "[]", "{}", "null", "<html>error</html>", release().toString() + "junk")) {
            assertEquals(UpdateResult.Error, inspect(text))
        }
        assertEquals(UpdateResult.Error, inspect(body = release().toString().toResponseBody("text/html".toMediaType())))
        val large = release().put("body", "x".repeat(300_000)).toString()
        assertEquals(UpdateResult.Error, inspect(large))
        val chunked = object : ResponseBody() {
            val buffer = Buffer().writeUtf8(large)
            override fun contentType() = "application/json".toMediaType()
            override fun contentLength() = -1L
            override fun source() = buffer
        }
        assertEquals(UpdateResult.Error, inspect(body = chunked))
    }
}
