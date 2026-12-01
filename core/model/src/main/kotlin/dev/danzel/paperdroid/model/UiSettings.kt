package dev.danzel.paperdroid.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

enum class PermissionOp { VIEW, ADD, CHANGE, DELETE }

enum class PermissionResource(val wire: String) {
    DOCUMENT("document"), TAG("tag"), CORRESPONDENT("correspondent"), DOCUMENT_TYPE("documenttype"),
    STORAGE_PATH("storagepath"), SAVED_VIEW("savedview"), PAPERLESS_TASK("paperlesstask"),
    UI_SETTINGS("uisettings"), NOTE("note"), MAIL_ACCOUNT("mailaccount"), MAIL_RULE("mailrule"),
    USER("user"), GROUP("group"), SHARE_LINK("sharelink"), CUSTOM_FIELD("customfield"),
    WORKFLOW("workflow"), APP_CONFIG("applicationconfiguration"),
}

/** Global permission matrix from `/api/ui_settings/` `permissions`. */
data class UserPermissions(val granted: Set<Pair<PermissionOp, PermissionResource>>) {
    fun test(op: PermissionOp, res: PermissionResource) = (op to res) in granted

    companion object {
        val ALL = UserPermissions(PermissionOp.entries.flatMap { op -> PermissionResource.entries.map { op to it } }.toSet())

        fun parse(codes: List<String>): UserPermissions {
            val set = mutableSetOf<Pair<PermissionOp, PermissionResource>>()
            for (c in codes) {
                val i = c.indexOf('_').takeIf { it > 0 } ?: continue
                val op = PermissionOp.entries.firstOrNull { it.name.equals(c.substring(0, i), true) } ?: continue
                val res = PermissionResource.entries.firstOrNull { it.wire == c.substring(i + 1) } ?: continue
                set += op to res
            }
            return UserPermissions(set)
        }
    }
}

@Serializable
data class UiSettingsResponse(
    val user: User,
    val settings: JsonObject = JsonObject(emptyMap()),
    val permissions: List<String> = emptyList(),
) {
    val userPermissions: UserPermissions get() = UserPermissions.parse(permissions)

    val appTitle: String? get() = settings["app_title"].asStringOrNull?.takeIf { it.isNotBlank() }

    private fun section(name: String) = settings[name] as? JsonObject

    val defaultOwner: Owner
        get() {
            val p = section("permissions") ?: return Owner.Unset
            if (!p.containsKey("default_owner")) return Owner.Unset
            return Owner.of(p["default_owner"].asIntOrNull)
        }

    private fun intList(sec: String, key: String): List<Int>? =
        section(sec)?.get(key).asArrayOrNull()?.mapNotNull { it.asIntOrNull }

    val defaultPermissions: Permissions
        get() = Permissions(
            view = PermissionSet(intList("permissions", "default_view_users").orEmpty(), intList("permissions", "default_view_groups").orEmpty()),
            change = PermissionSet(intList("permissions", "default_edit_users").orEmpty(), intList("permissions", "default_edit_groups").orEmpty()),
        )

    val dashboardViewIds: List<Int>? get() = intList("saved_views", "dashboard_views_visible_ids")
    val sidebarViewIds: List<Int>? get() = intList("saved_views", "sidebar_views_visible_ids")

    companion object {
        /** Recursive merge: values from [patch] win, nested objects are merged (spec 03 §5). */
        fun merge(base: JsonObject, patch: JsonObject): JsonObject {
            val out = base.toMutableMap()
            for ((k, v) in patch) {
                val b = out[k]
                out[k] = if (b is JsonObject && v is JsonObject) merge(b, v) else v
            }
            return JsonObject(out)
        }
    }
}

/** First element of `/api/config/`. */
@Serializable
data class ServerConfiguration(val id: Int = 0, @kotlinx.serialization.SerialName("barcode_asn_prefix") val barcodeAsnPrefix: String? = null)

internal fun JsonElement?.isTrue() = (this as? JsonPrimitive)?.asBoolOrNull == true
