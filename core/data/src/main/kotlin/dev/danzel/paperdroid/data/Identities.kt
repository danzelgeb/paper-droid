package dev.danzel.paperdroid.data

import java.io.ByteArrayInputStream
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.X509KeyManager

/** mTLS client identities imported from PKCS#12 (spec 01 §8.6), stored encrypted. */
class Identities(private val secrets: SecretStore) {
    fun names(): List<String> = secrets.names("p12:").sorted()

    /** Validates the file/password, then stores it. Throws on bad password/format. */
    fun import(name: String, p12: ByteArray, password: String) {
        load(p12, password) // validate
        secrets.put("p12:$name", p12)
        secrets.putString("p12pw:$name", password)
    }

    fun delete(name: String) { secrets.put("p12:$name", null); secrets.put("p12pw:$name", null) }

    fun keyManager(name: String): X509KeyManager? {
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
}
