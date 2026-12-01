package dev.danzel.paperdroid.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Base URL derivation from user input (spec 02 §3.1). */
object ServerUrl {
    sealed interface Result {
        data class Ok(val url: HttpUrl) : Result
        data object Empty : Result
        data object InvalidScheme : Result
        data object EmptyHost : Result
        data object Invalid : Result
    }

    /** Splits a typed scheme off the input: returns (scheme or null, rest). */
    fun splitScheme(input: String): Pair<String?, String> {
        val m = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*)://").find(input.trim()) ?: return null to input.trim()
        return m.groupValues[1].lowercase() to input.trim().substring(m.range.last + 1)
    }

    fun derive(input: String, defaultScheme: String = "https"): Result {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return Result.Empty
        val (scheme, rest) = splitScheme(trimmed)
        val s = scheme ?: defaultScheme
        if (s != "http" && s != "https") return Result.InvalidScheme
        val hostPart = rest.substringBefore('/').substringBefore('?')
        if (hostPart.isBlank() || hostPart.startsWith(":")) return Result.EmptyHost
        val url = "$s://${rest.trimEnd('/')}".toHttpUrlOrNull() ?: return Result.Invalid
        if (url.host.isEmpty()) return Result.EmptyHost
        return Result.Ok(normalize(url))
    }

    /** Drop query/fragment and trailing slash; keep subpath. */
    fun normalize(url: HttpUrl): HttpUrl {
        val segs = url.pathSegments.filter { it.isNotEmpty() }
        return url.newBuilder().query(null).fragment(null).encodedPath("/").apply {
            segs.forEach { addPathSegment(it) }
        }.build()
    }

    /** `BASE/api/<segments>/` — always trailing slash, no duplicate slashes (spec 02 §3.2). */
    fun api(base: HttpUrl, vararg segments: String): HttpUrl.Builder = base.newBuilder().apply {
        addPathSegment("api")
        segments.flatMap { it.split('/') }.filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
        addPathSegment("")
    }

    fun web(base: HttpUrl, vararg segments: String): HttpUrl = base.newBuilder().apply {
        segments.flatMap { it.split('/') }.filter { it.isNotEmpty() }.forEach { addPathSegment(it) }
        addPathSegment("")
    }.build()

    /** Local/private addresses (spec 01 §1.2). */
    fun isLocal(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local")) return true
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 127 || p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }

    fun isLocal(url: HttpUrl) = isLocal(url.host)
}
