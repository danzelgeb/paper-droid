package dev.danzel.paperdroid.ui.common

import dev.danzel.paperdroid.data.ServerSession
import dev.danzel.paperdroid.model.Correspondent
import dev.danzel.paperdroid.model.CustomField
import dev.danzel.paperdroid.model.DocumentType
import dev.danzel.paperdroid.model.PermissionOp
import dev.danzel.paperdroid.model.PermissionResource
import dev.danzel.paperdroid.model.SavedView
import dev.danzel.paperdroid.model.ServerConfiguration
import dev.danzel.paperdroid.model.StoragePath
import dev.danzel.paperdroid.model.Tag
import dev.danzel.paperdroid.model.UiSettingsResponse
import dev.danzel.paperdroid.model.User
import dev.danzel.paperdroid.model.UserGroup
import dev.danzel.paperdroid.model.UserPermissions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** All master data of one server, for display and pickers. */
data class Lookup(
    val tags: List<Tag> = emptyList(),
    val correspondents: List<Correspondent> = emptyList(),
    val documentTypes: List<DocumentType> = emptyList(),
    val storagePaths: List<StoragePath> = emptyList(),
    val savedViews: List<SavedView> = emptyList(),
    val customFields: List<CustomField> = emptyList(),
    val users: List<User> = emptyList(),
    val groups: List<UserGroup> = emptyList(),
    val ui: UiSettingsResponse? = null,
    val config: ServerConfiguration? = null,
) {
    val tagMap = tags.associateBy { it.id }
    val correspondentMap = correspondents.associateBy { it.id }
    val documentTypeMap = documentTypes.associateBy { it.id }
    val storagePathMap = storagePaths.associateBy { it.id }
    val customFieldMap = customFields.associateBy { it.id }
    val userMap = users.associateBy { it.id }
    val groupMap = groups.associateBy { it.id }
    val permissions: UserPermissions get() = ui?.userPermissions ?: UserPermissions.ALL
    val me: User? get() = ui?.user

    fun can(op: PermissionOp, res: PermissionResource) = permissions.test(op, res)
    fun userName(id: Int?) = id?.let { userMap[it]?.username ?: "#$it" }
}

private data class Part1(val tags: List<Tag>, val c: List<Correspondent>, val dt: List<DocumentType>, val sp: List<StoragePath>, val sv: List<SavedView>)
private data class Part2(val cf: List<CustomField>, val u: List<User>, val g: List<UserGroup>, val ui: UiSettingsResponse?, val cfg: ServerConfiguration?)

fun ServerSession.lookup(): Flow<Lookup> = combine(
    combine(tags, correspondents, documentTypes, storagePaths, savedViews, ::Part1),
    combine(customFields, users, groups, uiSettings, serverConfig, ::Part2),
) { a, b -> Lookup(a.tags, a.c, a.dt, a.sp, a.sv, b.cf, b.u, b.g, b.ui, b.cfg) }
