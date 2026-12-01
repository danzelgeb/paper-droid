package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.ApiVersions
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.model.ServerFeatures
import dev.danzel.paperdroid.model.Version
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ConnectionConfig(
    val baseUrl: HttpUrl,
    val token: String?,
    val extraHeaders: List<Pair<String, String>> = emptyList(),
) {
    /** Header keys that are empty or contain whitespace are ignored (spec 01 §1.2). */
    val validHeaders get() = extraHeaders.filter { (k, _) -> k.isNotBlank() && k.none(Char::isWhitespace) }
}

data class KnownVersions(val api: Int?, val backend: Version?)

/** Byte counters per category (spec 02 §3.9). */
enum class TransferCategory { API, THUMBNAILS, DOCUMENTS, BACKGROUND, OTHER }

fun interface TransferListener { fun onBytes(category: TransferCategory, bytes: Long) }

/**
 * Low-level HTTP core for one Paperless server: headers, auth, CSRF, version negotiation,
 * 406 re-probe, GET retry, error classification. Endpoints live in [PaperlessApi].
 */
class PaperlessClient(
    val config: ConnectionConfig,
    baseClient: OkHttpClient,
    known: KnownVersions? = null,
    private val cookieJar: MemoryCookieJar = MemoryCookieJar(),
    private val isOnline: () -> Boolean = { true },
    private val transfer: TransferListener? = null,
    private val onVersionsChanged: (KnownVersions) -> Unit = {},
    private val onUnauthorized: () -> Unit = {},
) {
    val http: OkHttpClient = baseClient.newBuilder().cookieJar(cookieJar).build()

    @Volatile var apiVersion: Int = ApiVersions.effective(known?.api); private set
    @Volatile var backendVersion: Version? = known?.backend; private set
    val features: ServerFeatures get() = ServerFeatures(backendVersion, apiVersion)
    val baseUrl: HttpUrl get() = config.baseUrl

    private val probeMutex = Mutex()

    fun api(vararg segments: String): HttpUrl.Builder = ServerUrl.api(config.baseUrl, *segments)

    /** Fix wrong scheme of `next` URLs behind reverse proxies (spec 03 §1.1). */
    fun fixNext(next: String?): HttpUrl? =
        next?.toHttpUrlOrNull()?.newBuilder()?.scheme(config.baseUrl.scheme)?.build()

    fun authorize(builder: Request.Builder, url: HttpUrl, method: String, version: Int = apiVersion, json: Boolean = true): Request.Builder {
        config.validHeaders.forEach { (k, v) -> builder.header(k, v) }
        if (json) builder.header("Accept", "application/json; version=$version")
        if (config.token != null) {
            builder.header("Authorization", "Token ${config.token}")
        } else if (method !in SAFE_METHODS) {
            cookieJar.get(url, "csrftoken")?.let { builder.header("X-CSRFToken", it) }
            builder.header("Referer", "${url.scheme}://${url.host}${portSuffix(url)}/")
        }
        return builder
    }

    /** Headers needed for image loaders etc. (no Accept). */
    fun authHeaders(): List<Pair<String, String>> = buildList {
        addAll(config.validHeaders)
        config.token?.let { add("Authorization" to "Token $it") }
    }

    // ------------------------------------------------------------------ core request

    /**
     * Executes and returns the raw response for any status (caller must close).
     * Handles 406 re-probe + single retry and GET/HEAD retry on timeout/connection-lost.
     */
    suspend fun raw(
        url: HttpUrl,
        method: String = "GET",
        body: RequestBody? = null,
        headers: Map<String, String> = emptyMap(),
        category: TransferCategory = TransferCategory.API,
        json: Boolean = true,
        client: OkHttpClient = http,
    ): Response {
        var retriedTransport = false
        var retriedVersion = false
        while (true) {
            val sentVersion = apiVersion
            val req = authorize(Request.Builder().url(url).method(method, body), url, method, sentVersion, json)
                .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
            val resp = try {
                client.newCall(req).await()
            } catch (e: IOException) {
                val err = RequestError.classify(e, isOnline())
                if (!retriedTransport && method in SAFE_METHODS &&
                    (err.kind == TransportKind.TIMEOUT || err.kind == TransportKind.CONNECTION_LOST)
                ) { retriedTransport = true; continue }
                throw err
            }
            updateVersionsFromHeaders(resp)
            transfer?.let { t -> resp.body.contentLength().takeIf { it > 0 }?.let { t.onBytes(category, it) } }
            if (resp.code == 406 && json && !retriedVersion) {
                resp.close()
                retriedVersion = true
                if (sentVersion == apiVersion) reprobe(sentVersion)
                if (apiVersion == sentVersion) throw RequestError.UnsupportedVersion()
                continue
            }
            return resp
        }
    }

    /** Request expecting [expected] status; returns body text. */
    suspend fun text(
        url: HttpUrl, method: String = "GET", body: RequestBody? = null, expected: Set<Int> = setOf(200, 201),
        resource: String? = null, headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        raw(url, method, body, headers).use { r ->
            val text = r.body.string()
            check(r, text, expected, resource)
            text
        }
    }

    suspend fun <T> get(url: HttpUrl, de: DeserializationStrategy<T>, resource: String? = null): T =
        decode(text(url, resource = resource), de, url)

    /** GET returning null on 404. */
    suspend fun <T> getOrNull(url: HttpUrl, de: DeserializationStrategy<T>): T? = withContext(Dispatchers.IO) {
        raw(url).use { r ->
            if (r.code == 404) return@withContext null
            val text = r.body.string()
            check(r, text, setOf(200), null)
            decode(text, de, url)
        }
    }

    suspend fun <T> send(url: HttpUrl, method: String, json: JsonElement?, de: DeserializationStrategy<T>, expected: Set<Int> = setOf(200, 201)): T {
        val body = (json?.toString() ?: "").toRequestBody(JSON)
        return decode(text(url, method, body, expected), de, url)
    }

    suspend fun sendNoContent(url: HttpUrl, method: String, json: JsonElement? = null, expected: Set<Int> = setOf(200, 201, 204)) {
        val body = json?.toString()?.toRequestBody(JSON) ?: if (method == "DELETE") null else "".toRequestBody(JSON)
        text(url, method, body, expected)
    }

    fun <T> decode(text: String, de: DeserializationStrategy<T>, url: HttpUrl): T = try {
        PaperlessJson.decodeFromString(de, text)
    } catch (e: Exception) {
        throw RequestError.InvalidResponse("Could not decode ${url.encodedPath}: ${e.message}", e)
    }

    private fun check(r: Response, body: String?, expected: Set<Int>, resource: String?) {
        if (r.code in expected) return
        throw when (r.code) {
            401 -> { onUnauthorized(); RequestError.Unauthorized(body) }
            403 -> RequestError.Forbidden(body, resource)
            406 -> RequestError.UnsupportedVersion()
            else -> RequestError.UnexpectedStatus(r.code, body)
        }
    }

    // ------------------------------------------------------------------ versions (spec 03 §1.3)

    private fun updateVersionsFromHeaders(r: Response) {
        val api = r.header("X-Api-Version")?.trim()?.toIntOrNull()
        val backend = Version.parse(r.header("X-Version"))
        var changed = false
        if (api != null && ApiVersions.effective(api) != apiVersion) { apiVersion = ApiVersions.effective(api); changed = true }
        if (backend != null && backend != backendVersion) { backendVersion = backend; changed = true }
        if (changed) onVersionsChanged(KnownVersions(apiVersion, backendVersion))
    }

    private suspend fun reprobe(failedVersion: Int) = probeMutex.withLock {
        if (apiVersion != failedVersion) return@withLock // someone else already re-probed
        runCatching { detectVersion() }
    }

    /** Probe via `/api/ui_settings/` headers, falling back to Accept-version descent. */
    suspend fun detectVersion(): KnownVersions = withContext(Dispatchers.IO) {
        val probe = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
        val url = api("ui_settings").build()
        val headersFound = try {
            val req = authorize(Request.Builder().url(url).header("Cache-Control", "no-cache"), url, "GET", ApiVersions.MAX).build()
            probe.newCall(req).await().use { r ->
                val api = r.header("X-Api-Version")?.trim()?.toIntOrNull()
                if (api != null) {
                    apiVersion = ApiVersions.effective(api)
                    backendVersion = Version.parse(r.header("X-Version")) ?: backendVersion
                    true
                } else false
            }
        } catch (e: IOException) {
            return@withContext KnownVersions(apiVersion, backendVersion) // unreachable: keep stored
        }
        if (!headersFound) {
            for (v in ApiVersions.MAX downTo ApiVersions.MIN) {
                val req = authorize(Request.Builder().url(url), url, "GET", v).build()
                val code = try { probe.newCall(req).await().use { it.code } } catch (e: IOException) { break }
                if (code != 406) { apiVersion = v; break }
            }
        }
        KnownVersions(apiVersion, backendVersion).also(onVersionsChanged)
    }

    companion object {
        val JSON = "application/json".toMediaType()
        val SAFE_METHODS = setOf("GET", "HEAD", "OPTIONS")
        private fun portSuffix(u: HttpUrl) = if (u.port == HttpUrl.defaultPort(u.scheme)) "" else ":${u.port}"
    }
}
