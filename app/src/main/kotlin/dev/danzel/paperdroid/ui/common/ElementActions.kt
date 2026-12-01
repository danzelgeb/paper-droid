package dev.danzel.paperdroid.ui.common

import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.Correspondent
import dev.danzel.paperdroid.model.DocumentType
import dev.danzel.paperdroid.model.MatchingAlgorithm
import dev.danzel.paperdroid.model.Owner
import dev.danzel.paperdroid.model.Permissions
import dev.danzel.paperdroid.model.StoragePath
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.network.Bodies
import dev.danzel.paperdroid.network.ElementKind
import kotlinx.coroutines.flow.first

enum class PickKind { CORRESPONDENT, DOCUMENT_TYPE, STORAGE_PATH }

private val palette = listOf("#a6cee3", "#1f78b4", "#b2df8a", "#33a02c", "#fb9a99", "#e31a1c", "#fdbf6f", "#ff7f00", "#cab2d6", "#6a3d9a", "#b15928")

/** Defaults for new objects from UI settings (owner + permissions). */
private suspend fun ServerSession.defaults(): Pair<Owner, Permissions?> {
    val ui = uiSettings.first()
    return (ui?.defaultOwner ?: Owner.Unset) to ui?.defaultPermissions
}

/** Quick-add (spec 01 §4.2): create from search text, write through to cache. */
suspend fun ServerSession.quickCreateTag(name: String): Tag {
    val (owner, perms) = defaults()
    val t = Tag(0, name, color = palette.random(), matchingAlgorithm = MatchingAlgorithm.AUTO.code)
    val created = api.createElement(ElementKind.TAG, Bodies.tag(t, true, owner, perms), Tag.serializer())
    cacheElement(ElementKind.TAG, Tag.serializer(), created, created.id, created.name)
    return created
}

suspend fun ServerSession.quickCreate(kind: PickKind, name: String): Int {
    val (owner, perms) = defaults()
    val auto = MatchingAlgorithm.AUTO.code
    return when (kind) {
        PickKind.CORRESPONDENT -> api.createElement(ElementKind.CORRESPONDENT, Bodies.correspondent(Correspondent(0, name, matchingAlgorithm = auto), true, owner, perms), Correspondent.serializer())
            .also { cacheElement(ElementKind.CORRESPONDENT, Correspondent.serializer(), it, it.id, it.name) }.id
        PickKind.DOCUMENT_TYPE -> api.createElement(ElementKind.DOCUMENT_TYPE, Bodies.documentType(DocumentType(0, name, matchingAlgorithm = auto), true, owner, perms), DocumentType.serializer())
            .also { cacheElement(ElementKind.DOCUMENT_TYPE, DocumentType.serializer(), it, it.id, it.name) }.id
        PickKind.STORAGE_PATH -> api.createElement(ElementKind.STORAGE_PATH, Bodies.storagePath(StoragePath(0, name, matchingAlgorithm = auto), true, owner, perms), StoragePath.serializer())
            .also { cacheElement(ElementKind.STORAGE_PATH, StoragePath.serializer(), it, it.id, it.name) }.id
    }
}
