package dev.danzel.paperdroid.data

import dev.danzel.paperdroid.data.db.ServerEntity
import dev.danzel.paperdroid.model.PaperlessJson
import dev.danzel.paperdroid.model.User
import dev.danzel.paperdroid.model.Version
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

enum class AuthMethod { PASSWORD, TOKEN, NONE, OIDC }

/** Offline browsing mode per server (spec 01 §8.2). */
enum class OfflineMode { RECENT, LIBRARY }

@Serializable
data class Header(val key: String, val value: String)

/** Domain view of a stored server connection (spec 01 §2). */
data class Connection(
    val id: String,
    val url: HttpUrl,
    val friendlyName: String?,
    val user: User?,
    val extraHeaders: List<Header>,
    val identityName: String?,
    val authMethod: AuthMethod,
    val needsAuth: Boolean,
    val apiVersion: Int?,
    val backendVersion: Version?,
    val defaultUploadTags: List<Int>,
    val offlineMode: OfflineMode = OfflineMode.RECENT,
    val syncOverCellular: Boolean = false,
) {
    val displayName: String get() = friendlyName ?: url.host
    val label: String get() = user?.let { "${it.username}@${url.host}" } ?: url.host

    fun toEntity() = ServerEntity(
        id = id,
        url = url.toString(),
        friendlyName = friendlyName,
        userJson = user?.let { PaperlessJson.encodeToString(User.serializer(), it) },
        extraHeadersJson = PaperlessJson.encodeToString(ListSerializer(Header.serializer()), extraHeaders),
        identityName = identityName,
        authMethod = authMethod.name,
        needsAuth = needsAuth,
        apiVersion = apiVersion,
        backendVersion = backendVersion?.toString(),
        defaultUploadTagsJson = PaperlessJson.encodeToString(ListSerializer(Int.serializer()), defaultUploadTags),
        offlineMode = offlineMode.name,
        syncOverCellular = syncOverCellular,
    )

    companion object {
        fun from(e: ServerEntity) = Connection(
            id = e.id,
            url = e.url.toHttpUrl(),
            friendlyName = e.friendlyName,
            user = e.userJson?.let { runCatching { PaperlessJson.decodeFromString(User.serializer(), it) }.getOrNull() },
            extraHeaders = runCatching { PaperlessJson.decodeFromString(ListSerializer(Header.serializer()), e.extraHeadersJson) }.getOrDefault(emptyList()),
            identityName = e.identityName,
            authMethod = runCatching { AuthMethod.valueOf(e.authMethod) }.getOrDefault(AuthMethod.TOKEN),
            needsAuth = e.needsAuth,
            apiVersion = e.apiVersion,
            backendVersion = Version.parse(e.backendVersion),
            defaultUploadTags = runCatching { PaperlessJson.decodeFromString(ListSerializer(Int.serializer()), e.defaultUploadTagsJson) }.getOrDefault(emptyList()),
            offlineMode = runCatching { OfflineMode.valueOf(e.offlineMode) }.getOrDefault(OfflineMode.RECENT),
            syncOverCellular = e.syncOverCellular,
        )
    }
}
