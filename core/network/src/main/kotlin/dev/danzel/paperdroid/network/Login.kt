package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.ApiVersions
import dev.danzel.paperdroid.model.PaperlessJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Pre-login server check and password login (spec 05 §1.2–1.5). */
class LoginService(private val base: OkHttpClient) {

    sealed interface ProbeResult {
        data class Ok(val apiVersion: Int) : ProbeResult
        data object TooOld : ProbeResult
        data class Status(val code: Int, val detail: String?) : ProbeResult
        data class Transport(val error: RequestError.Transport) : ProbeResult
    }

    sealed interface TokenResult {
        data class Ok(val token: String) : TokenResult
        data object MfaRequired : TokenResult
        data class InvalidCredentials(val detail: String?) : TokenResult
        data class Failed(val code: Int, val detail: String?) : TokenResult
    }

    private fun Request.Builder.headers(h: List<Pair<String, String>>) = apply { h.forEach { (k, v) -> header(k, v) } }

    suspend fun probe(baseUrl: HttpUrl, headers: List<Pair<String, String>>, client: OkHttpClient = base): ProbeResult =
        withContext(Dispatchers.IO) {
            val c = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).cookieJar(okhttp3.CookieJar.NO_COOKIES).build()
            val url = ServerUrl.api(baseUrl, "token").build()
            for (v in ApiVersions.MAX downTo ApiVersions.MIN) {
                val req = Request.Builder().url(url).headers(headers).header("Accept", "application/json; version=$v").build()
                val r = try { c.newCall(req).await() } catch (e: IOException) { return@withContext ProbeResult.Transport(RequestError.classify(e)) }
                r.use {
                    when (it.code) {
                        405 -> return@withContext ProbeResult.Ok(v)
                        406 -> Unit
                        else -> return@withContext ProbeResult.Status(it.code, ServerMessages.extract(it.body.string()))
                    }
                }
            }
            ProbeResult.TooOld
        }

    /** POST /api/token/ without cookies; `code` only after MFA prompt. */
    suspend fun passwordLogin(
        baseUrl: HttpUrl, headers: List<Pair<String, String>>, apiVersion: Int,
        username: String, password: String, code: String?, client: OkHttpClient = base,
    ): TokenResult = withContext(Dispatchers.IO) {
        val c = client.newBuilder().cookieJar(okhttp3.CookieJar.NO_COOKIES).build()
        val body = buildJsonObject {
            put("username", username); put("password", password)
            if (!code.isNullOrBlank()) put("code", code)
        }.toString().toRequestBody(PaperlessClient.JSON)
        val req = Request.Builder().url(ServerUrl.api(baseUrl, "token").build()).headers(headers)
            .header("Accept", "application/json; version=$apiVersion").post(body).build()
        val r = try { c.newCall(req).await() } catch (e: IOException) { throw RequestError.classify(e) }
        r.use {
            val text = it.body.string()
            when (it.code) {
                200 -> {
                    val token = runCatching { (PaperlessJson.parseToJsonElement(text) as JsonObject)["token"]!!.jsonPrimitive.content }.getOrNull()
                        ?: throw RequestError.InvalidResponse("No token in response")
                    TokenResult.Ok(token)
                }
                400 -> if (text.contains("MFA code is required", ignoreCase = true)) TokenResult.MfaRequired
                else TokenResult.InvalidCredentials(ServerMessages.extract(text))
                else -> TokenResult.Failed(it.code, ServerMessages.extract(text))
            }
        }
    }
}
