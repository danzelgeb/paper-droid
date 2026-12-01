package dev.danzel.paperdroid.data

import android.content.Context
import android.security.KeyChain
import java.io.ByteArrayInputStream
import java.net.Socket
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.X509KeyManager

/**
 * mTLS client identities (spec 01 §8.6): PKCS#12 imports stored encrypted, or certificates from the
 * Android system key store, referenced as `keychain:<alias>` (access granted via KeyChain picker).
 */
class Identities(private val secrets: SecretStore, private val context: Context) {
    fun names(): List<String> = secrets.names("p12:").sorted()

    /** Validates the file/password, then stores it. Throws on bad password/format. */
    fun import(name: String, p12: ByteArray, password: String) {
        load(p12, password) // validate
        secrets.put("p12:$name", p12)
        secrets.putString("p12pw:$name", password)
    }

    fun delete(name: String) { secrets.put("p12:$name", null); secrets.put("p12pw:$name", null) }

    fun keyManager(name: String): X509KeyManager? {
        if (name.startsWith(KEYCHAIN)) return KeyChainKeyManager(context.applicationContext, name.removePrefix(KEYCHAIN))
        val bytes = secrets.get("p12:$name") ?: return null
        val pw = secrets.getString("p12pw:$name") ?: ""
        return runCatching { load(bytes, pw) }.getOrNull()
    }

    private fun load(p12: ByteArray, password: String): X509KeyManager {
        val ks = KeyStore.getInstance("PKCS12")
        ks.load(ByteArrayInputStream(p12), password.toCharArray())
        require(ks.aliases().toList().any { ks.isKeyEntry(it) }) { "No private key in file" }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, password.toCharArray())
        return kmf.keyManagers.filterIsInstance<X509KeyManager>().first()
    }

    companion object {
        const val KEYCHAIN = "keychain:"
        fun displayName(name: String) = if (name.startsWith(KEYCHAIN)) "${name.removePrefix(KEYCHAIN)} (Android)" else name
    }
}

/** Serves one KeyChain alias; KeyChain calls block, so they run lazily during the (background) TLS handshake. */
private class KeyChainKeyManager(private val ctx: Context, private val alias: String) : X509KeyManager {
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
    override fun getCertificateChain(a: String?): Array<X509Certificate>? = runCatching { KeyChain.getCertificateChain(ctx, alias) }.getOrNull()
    override fun getPrivateKey(a: String?): PrivateKey? = runCatching { KeyChain.getPrivateKey(ctx, alias) }.getOrNull()
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
}
