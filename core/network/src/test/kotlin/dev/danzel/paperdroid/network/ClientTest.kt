package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.Document
import dev.danzel.paperdroid.model.Version
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class ClientTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.close() }

    private fun base() = server.url("/paperless")
    private fun client(token: String? = "abc", api: Int? = 9) = PaperlessClient(
        ConnectionConfig(base(), token, listOf("X-Custom" to "1", "bad key" to "x")),
        HttpClients.base(), KnownVersions(api, Version(2, 14, 0)),
    )

    private fun json(body: String, code: Int = 200, vararg headers: Pair<String, String>) =
        MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").apply {
            headers.forEach { (k, v) -> addHeader(k, v) }
        }.build()

    @Test fun headersAndPath() = runTest {
        server.enqueue(json("""{"user":{"id":1,"username":"a"},"settings":{},"permissions":[]}""", 200, "X-Api-Version" to "9", "X-Version" to "2.14.3"))
        val c = client()
        PaperlessApi(c).uiSettings()
        val r = server.takeRequest()
        assertEquals("/paperless/api/ui_settings/", r.url.encodedPath)
        assertEquals("Token abc", r.headers["Authorization"])
        assertEquals("application/json; version=9", r.headers["Accept"])
        assertEquals("1", r.headers["X-Custom"])
        assertNull(r.headers["bad key"])
        assertEquals(Version(2, 14, 3), c.backendVersion)
    }

    @Test fun reprobeOn406() = runTest {
        server.enqueue(json("", 406))
        // probe: ui_settings with headers
        server.enqueue(json("{}", 200, "X-Api-Version" to "7", "X-Version" to "2.0.0"))
        server.enqueue(json("""{"count":0,"results":[]}"""))
        val c = client(api = 9)
        val api = PaperlessApi(c)
        api.documents(api.documentsUrl(emptyList()))
        assertEquals(7, c.apiVersion)
        server.takeRequest(); server.takeRequest()
        assertEquals("application/json; version=7", server.takeRequest().headers["Accept"])
    }

    @Test fun versionFallbackWithoutHeaders() = runTest {
        server.enqueue(json("{}", 200)) // no headers
        server.enqueue(json("", 406)) // v10
        server.enqueue(json("", 406)) // v9
        server.enqueue(json("{}", 200)) // v8
        val c = client(api = null)
        assertEquals(8, c.detectVersion().api)
    }

    @Test fun pagingFollowsNextWithFixedScheme() = runTest {
        val next = base().newBuilder().scheme("http").addPathSegments("api/tags/").addQueryParameter("page", "2").build()
        server.enqueue(json("""{"count":2,"next":"$next","results":[{"id":1,"name":"a"}]}"""))
        server.enqueue(json("""{"count":2,"next":null,"results":[{"id":2,"name":"b"}]}"""))
        val tags = PaperlessApi(client()).tags()
        assertEquals(listOf(1, 2), tags.map { it.id })
        assertEquals("100000", server.takeRequest().url.queryParameter("page_size"))
    }

    @Test fun csrfWithoutToken() = runTest {
        server.enqueue(MockResponse.Builder().code(200).addHeader("Set-Cookie", "csrftoken=xyz; Path=/").body("{}").build())
        server.enqueue(json("{}"))
        val c = client(token = null)
        c.text(c.api("ui_settings").build())
        c.text(c.api("ui_settings").build(), "POST", "{}".toRequestBody(PaperlessClient.JSON))
        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("xyz", post.headers["X-CSRFToken"])
        assertEquals("http://${server.hostName}:${server.port}/", post.headers["Referer"])
        assertNull(post.headers["Authorization"])
    }

    @Test fun errorClassification() = runTest {
        server.enqueue(json("""{"detail":"nope"}""", 403))
        server.enqueue(json("", 401))
        server.enqueue(json("", 404))
        val api = PaperlessApi(client())
        val e = runCatching { api.uiSettings() }.exceptionOrNull()
        assertTrue(e is RequestError.Forbidden)
        assertTrue(runCatching { api.uiSettings() }.exceptionOrNull() is RequestError.Unauthorized)
        assertNull(api.document(1))
    }

    @Test fun patchSendsExplicitNulls() = runTest {
        server.enqueue(json("""{"id":1,"title":"t"}"""))
        PaperlessApi(client()).updateDocument(Document(id = 1, title = "t", created = LocalDate.of(2024, 3, 1)), null)
        val r = server.takeRequest()
        assertEquals("PATCH", r.method)
        assertEquals("true", r.url.queryParameter("full_perms"))
        val body = r.body!!.utf8()
        assertTrue(body.contains("\"correspondent\":null"))
        assertTrue(body.contains("\"created\":\"2024-03-01\""))
        assertTrue(!body.contains("set_permissions"))
    }

    @Test fun uploadMultipartRepeatsTags() = runTest {
        server.enqueue(json("\"uuid-1\""))
        val id = PaperlessApi(client()).upload(
            UploadRequest("a.pdf", "application/pdf", "PDF".toRequestBody(), title = "", tags = listOf(1, 5)),
        )
        assertEquals("uuid-1", id)
        val body = server.takeRequest().body!!.utf8()
        assertEquals(2, Regex("name=\"tags\"").findAll(body).count())
        assertTrue(!body.contains("name=\"title\""))
        assertTrue(body.contains("filename=\"a.pdf\""))
    }

    @Test fun loginProbeAndMfa() = runTest {
        server.enqueue(json("", 406))
        server.enqueue(json("", 405))
        val login = LoginService(HttpClients.base())
        assertEquals(LoginService.ProbeResult.Ok(9), login.probe(base(), emptyList()))
        server.enqueue(json("""{"non_field_errors":["MFA code is required"]}""", 400))
        assertEquals(LoginService.TokenResult.MfaRequired, login.passwordLogin(base(), emptyList(), 9, "a", "b", null))
        server.enqueue(json("""{"token":"tok"}"""))
        assertEquals(LoginService.TokenResult.Ok("tok"), login.passwordLogin(base(), emptyList(), 9, "a", "b", "123456"))
        server.takeRequest(); server.takeRequest(); server.takeRequest()
        assertTrue(server.takeRequest().body!!.utf8().contains("\"code\":\"123456\""))
    }

    @Test fun serverUrlDerivation() {
        val ok = ServerUrl.derive("example.com/paperless/") as ServerUrl.Result.Ok
        assertEquals("https://example.com/paperless", ok.url.toString().trimEnd('/'))
        assertEquals(ServerUrl.Result.InvalidScheme, ServerUrl.derive("ftp://x"))
        assertEquals(ServerUrl.Result.Empty, ServerUrl.derive(" "))
        assertEquals("https://example.com/paperless/api/documents/1/notes/", ServerUrl.api(ok.url, "documents", "1", "notes").build().toString())
        assertTrue(ServerUrl.isLocal("192.168.1.10"))
        assertTrue(!ServerUrl.isLocal("172.32.0.1"))
    }
}
