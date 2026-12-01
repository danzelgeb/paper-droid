package dev.danzel.paperdroid.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class PermissionSet(val users: List<Int> = emptyList(), val groups: List<Int> = emptyList())

@Serializable
data class Permissions(val view: PermissionSet = PermissionSet(), val change: PermissionSet = PermissionSet())

/** Client-side owner: [Unset] means "don't send, let the server pick its default". */
sealed interface Owner {
    data object Unset : Owner
    data object None : Owner
    data class User(val id: Int) : Owner

    companion object {
        fun of(id: Int?): Owner = if (id == null) None else User(id)
    }
}

enum class MatchingAlgorithm(val code: Int) {
    NONE(0), ANY(1), ALL(2), LITERAL(3), REGEX(4), FUZZY(5), AUTO(6);

    companion object {
        fun of(code: Int?): MatchingAlgorithm = entries.firstOrNull { it.code == code } ?: NONE
    }
}

@Serializable
data class ListResponse<T>(
    val count: Int = 0,
    val next: String? = null,
    val previous: String? = null,
    val results: List<T> = emptyList(),
)

@Serializable
data class User(
    val id: Int,
    val username: String = "",
    @SerialName("is_superuser") val isSuperuser: Boolean = false,
    val groups: List<Int> = emptyList(),
)

@Serializable
data class UserGroup(val id: Int, val name: String = "")
