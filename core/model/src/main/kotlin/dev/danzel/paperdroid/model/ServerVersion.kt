package dev.danzel.paperdroid.model

/** Semantic backend version, e.g. 2.14.3. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, { it.major }, { it.minor }, { it.patch })
    override fun toString() = "$major.$minor.$patch"

    companion object {
        fun parse(s: String?): Version? {
            val parts = s?.trim()?.removePrefix("v")?.split('.', '-', '+') ?: return null
            val nums = parts.take(3).map { it.toIntOrNull() ?: return@parse null }
            if (nums.isEmpty()) return null
            return Version(nums[0], nums.getOrElse(1) { 0 }, nums.getOrElse(2) { 0 })
        }
    }
}

object ApiVersions {
    const val MIN = 3
    const val MAX = 10
    fun effective(detected: Int?) = minOf(MAX, detected ?: MIN)
}

/** Feature gates (spec 03 §1.4). Unknown backend version ⇒ conservative "off". */
data class ServerFeatures(val backend: Version?, val api: Int) {
    private fun atLeast(maj: Int, min: Int, p: Int = 0) = backend != null && backend >= Version(maj, min, p)
    private val v3 get() = api >= 10 || atLeast(3, 0)

    val nextAsnEndpoint get() = atLeast(2, 0)
    val documentIdFilter get() = atLeast(2, 0)
    val taskAcknowledgeEndpoint get() = atLeast(2, 14)
    val customFieldsOnCreate get() = atLeast(2, 19)
    val dateFilterPreviousIntervals get() = atLeast(2, 20)
    val dateFilterModified get() = atLeast(2, 20)
    val savedViewNewVisibility get() = v3
    val savedViewPermissions get() = v3
    val taskListEnvelope get() = v3
    val tantivySimpleSearch get() = v3
    val hasDuplicatesFilter get() = atLeast(3, 2)
    val appConfigViewPermission get() = atLeast(3, 5)
    val oidc get() = atLeast(3, 0) || api >= 10
}
