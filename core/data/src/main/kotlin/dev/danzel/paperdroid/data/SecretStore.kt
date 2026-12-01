package dev.danzel.paperdroid.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted key/value store (tokens, mTLS identities) backed by an AES-GCM key in the
 * Android Keystore. Values never leave the app sandbox unencrypted.
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)
    private val alias = "paperdroid-secrets"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    @Synchronized fun put(name: String, value: ByteArray?) {
        if (value == null) { prefs.edit().remove(name).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val enc = c.iv + c.doFinal(value)
        prefs.edit().putString(name, Base64.encodeToString(enc, Base64.NO_WRAP)).apply()
    }

    @Synchronized fun get(name: String): ByteArray? {
        val raw = prefs.getString(name, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(raw, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            c.doFinal(bytes, 12, bytes.size - 12)
        }.getOrNull()
    }

    fun putString(name: String, value: String?) = put(name, value?.toByteArray())
    fun getString(name: String): String? = get(name)?.decodeToString()

    fun names(prefix: String): List<String> = prefs.all.keys.filter { it.startsWith(prefix) }.map { it.removePrefix(prefix) }

    fun token(serverId: String) = getString("token:$serverId")
    /** Stored but not decryptable (e.g. keystore unavailable) is different from missing. */
    fun hasToken(serverId: String) = prefs.contains("token:$serverId")
    fun setToken(serverId: String, token: String?) = putString("token:$serverId", token)
}
