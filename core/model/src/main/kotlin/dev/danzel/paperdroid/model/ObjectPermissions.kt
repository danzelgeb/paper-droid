package dev.danzel.paperdroid.model

/** Client-side object permission checks (spec 03 §8). */
object ObjectPermissions {
    fun canChange(user: User, owner: Int?, permissions: Permissions?, userCanChange: Boolean? = null): Boolean {
        if (user.isSuperuser) return true
        if (owner == null || owner == user.id) return true
        if (permissions == null) return userCanChange ?: false
        if (user.id in permissions.change.users) return true
        return user.groups.any { it in permissions.change.groups }
    }

    fun canView(user: User, owner: Int?, permissions: Permissions?): Boolean {
        if (canChange(user, owner, permissions)) return true
        if (permissions == null) return true
        if (user.id in permissions.view.users) return true
        return user.groups.any { it in permissions.view.groups }
    }

    fun canDelete(user: User, owner: Int?): Boolean = user.isSuperuser || owner == null || owner == user.id
}
