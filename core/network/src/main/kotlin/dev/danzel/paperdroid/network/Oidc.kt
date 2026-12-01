package dev.danzel.paperdroid.network

import dev.danzel.paperdroid.model.PaperlessJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/** OIDC via django-allauth headless (spec 05 §1.6). One instance per login attempt (shared cookies). */
class OidcLogin(
    private val base: HttpUrl,
    private val headers: List<Pair<String, String>>,
    http: OkHttpClient,
) {
    data class Provider(val id: String, val name: String, val clientId: String, val configUrl: String) {
        val iconUrl: String? get() = configUrl.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}/favicon.ico" }
    }

    data class Pending(val provider: Provider, val authorizeUrl: String, val state: String, val verifier: String, val tokenEndpoint: String, val csrf: String)

    sealed interface Result {
        data class Token(val token: String) : Result
        data class MfaRequired(val sessionToken: String) : Result
        data class Error(val message: String) : Result
    }

    private val jar = MemoryCookieJar()
    private val http = http.newBuilder().cookieJar(jar).followRedirects(false).build()
    private val json = PaperlessJson

    private fun paperless(b: Request.Builder) = b.apply { headers.forEach { (k, v) -> header(k, v) } }
    private suspend fun call(r: Request): Response = try { http.newCall(r).await() } catch (e: IOException) { throw RequestError.classify(e) }

    /** Step 1: providers that support redirect + token flow and have discovery. Decode errors → none. */
    suspend fun providers(): List<Provider> = withContext(Dispatchers.IO) {
        val url = ServerUrl.web(base, "api/auth/headless/app/v1/config").toString().trimEnd('/').toHttpUrl()
        runCatching {
            call(paperless(Request.Builder().url(url)).build()).use { r ->
                if (r.code != 200) return@use emptyList()
                val root = json.parseToJsonElement(r.body.string()) as JsonObject
                val list = ((root["data"] as JsonObject)["socialaccount"] as JsonObject)["providers"] as JsonArray
                list.mapNotNull { el ->
                    val o = el as JsonObject
                    val flows = (o["flows"] as? JsonArray)?.map { it.jsonPrimitive.content }.orEmpty()
                    val cfg = o["openid_configuration_url"]?.jsonPrimitive?.content
                    if ("provider_redirect" !in flows || "provider_token" !in flows || cfg.isNullOrBlank()) return@mapNotNull null
                    Provider(o["id"]!!.jsonPrimitive.content, o["name"]?.jsonPrimitive?.content ?: "SSO", o["client_id"]?.jsonPrimitive?.content ?: return@mapNotNull null, cfg)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** Steps 2–6: CSRF, scope, discovery, PKCE → URL to open in a browser tab. */
    suspend fun start(p: Provider, redirectUri: String): Pending = withContext(Dispatchers.IO) {
        call(paperless(Request.Builder().url(ServerUrl.web(base, "accounts/login"))).build()).close()
        val csrf = jar.get(base, "csrftoken") ?: throw RequestError.InvalidResponse("Kein CSRF-Cookie erhalten")

        val redirectUrl = ServerUrl.web(base, "api/auth/headless/browser/v1/auth/provider/redirect").toString().trimEnd('/').toHttpUrl()
        val form = FormBody.Builder().add("provider", p.id).add("callback_url", base.toString()).add("process", "login").add("csrfmiddlewaretoken", csrf).build()
        val scope = call(paperless(Request.Builder().url(redirectUrl).post(form)).header("X-CSRFToken", csrf).header("Referer", base.toString()).build()).use { r ->
            r.header("Location")?.let { loc -> (loc.toHttpUrlOrNull() ?: base.resolve(loc))?.queryParameter("scope") }
        } ?: "openid profile email"

        // discovery goes to the IdP: no custom headers
        val disco = call(Request.Builder().url(p.configUrl).build()).use { r ->
            if (r.code != 200) throw RequestError.UnexpectedStatus(r.code, r.body.string())
            json.parseToJsonElement(r.body.string()) as JsonObject
        }
        val authEndpoint = disco["authorization_endpoint"]!!.jsonPrimitive.content
        val tokenEndpoint = disco["token_endpoint"]!!.jsonPrimitive.content

        val verifier = ByteArray(32).also(SecureRandom()::nextBytes).let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val state = UUID.randomUUID().toString()
        val url = authEndpoint.toHttpUrl().newBuilder()
            .addQueryParameter("client_id", p.clientId).addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("response_type", "code").addQueryParameter("scope", scope).addQueryParameter("state", state)
            .addQueryParameter("code_challenge", challenge).addQueryParameter("code_challenge_method", "S256").build()
        Pending(p, url.toString(), state, verifier, tokenEndpoint, csrf)
    }

    /** Steps 7–8: exchange code at the IdP, then get the Paperless API token. */
    suspend fun finish(pending: Pending, callback: String, redirectUri: String): Result = withContext(Dispatchers.IO) {
        val cb = callback.replaceFirst(Regex("^[a-z-]+://"), "https://cb/").toHttpUrlOrNull() ?: return@withContext Result.Error("Ungültige Rückleitung")
        cb.queryParameter("error")?.let { return@withContext Result.Error(cb.queryParameter("error_description") ?: it) }
        if (cb.queryParameter("state") != pending.state) return@withContext Result.Error("State stimmt nicht überein")
        val code = cb.queryParameter("code") ?: return@withContext Result.Error("Kein Code erhalten")

        val form = FormBody.Builder().add("grant_type", "authorization_code").add("client_id", pending.provider.clientId)
            .add("code", code).add("redirect_uri", redirectUri).add("code_verifier", pending.verifier).build()
        val idToken = call(Request.Builder().url(pending.tokenEndpoint).post(form).build()).use { r ->
            val o = runCatching { json.parseToJsonElement(r.body.string()) as JsonObject }.getOrNull()
            o?.get("id_token")?.jsonPrimitive?.content
                ?: return@withContext Result.Error(o?.get("error_description")?.jsonPrimitive?.content ?: o?.get("error")?.jsonPrimitive?.content ?: "Token-Tausch fehlgeschlagen (${r.code})")
        }

        val body = buildJsonObject {
            put("provider", pending.provider.id); put("process", "login")
            put("token", buildJsonObject { put("client_id", pending.provider.clientId); put("id_token", idToken) })
            put("csrfmiddlewaretoken", pending.csrf)
        }
        val url = ServerUrl.web(base, "api/auth/headless/app/v1/auth/provider/token").toString().trimEnd('/').toHttpUrl()
        call(paperless(Request.Builder().url(url).post(body.toString().toRequestBody(PaperlessClient.JSON)))
            .header("X-CSRFToken", pending.csrf).header("Referer", base.toString()).build()).use { r -> parseAuth(r) }
    }

    /** Step 9: TOTP after OIDC. */
    suspend fun totp(sessionToken: String, code: String): Result = withContext(Dispatchers.IO) {
        val url = ServerUrl.web(base, "api/auth/headless/app/v1/auth/2fa/authenticate").toString().trimEnd('/').toHttpUrl()
        call(paperless(Request.Builder().url(url).post(buildJsonObject { put("code", code) }.toString().toRequestBody(PaperlessClient.JSON)))
            .header("x-session-token", sessionToken).build()).use { r ->
            when (r.code) {
                400 -> { r.close(); Result.Error("Code ungültig") }
                401 -> if (r.peekBody(4096).string().contains("mfa_authenticate")) parseAuth(r) else Result.Error("Sitzung abgelaufen – bitte erneut anmelden")
                else -> parseAuth(r)
            }
        }
    }

    private fun parseAuth(r: Response): Result {
        val text = r.body.string()
        val o = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return Result.Error("Ungültige Antwort (${r.code})")
        val meta = o["meta"] as? JsonObject
        if (r.isSuccessful) return meta?.get("access_token")?.jsonPrimitive?.content?.let { Result.Token(it) } ?: Result.Error("Kein Token erhalten")
        if (r.code == 401) {
            val pending = ((o["data"] as? JsonObject)?.get("flows") as? JsonArray)?.any {
                (it as? JsonObject)?.get("id")?.jsonPrimitive?.content == "mfa_authenticate" && (it["is_pending"]?.jsonPrimitive?.content == "true")
            } == true
            val st = meta?.get("session_token")?.jsonPrimitive?.content
            if (pending && st != null) return Result.MfaRequired(st)
        }
        val err = ((o["errors"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message")?.jsonPrimitive?.content
        return Result.Error(err ?: "Anmeldung fehlgeschlagen (${r.code})")
    }

}
